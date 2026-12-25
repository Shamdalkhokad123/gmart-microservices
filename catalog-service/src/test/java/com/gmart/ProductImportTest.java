package com.gmart;

import com.gmart.entity.CatalogStore;
import com.gmart.entity.Category;
import com.gmart.entity.Product;
import com.gmart.repository.CatalogStoreRepository;
import com.gmart.repository.CategoryRepository;
import com.gmart.repository.ProductRepository;
import com.gmart.security.JwtTokenProvider;
import com.gmart.security.Roles;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Adding products from a CSV file (h2, no Docker). */
@SpringBootTest(properties = "gmart.seed.demo-data=false")
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class ProductImportTest {

    private static final int STORE = 31;
    private static final String HEAD = "Name,Category,Price,MRP,Pack size,Stock,Description,Image\n";

    @Autowired MockMvc mvc;
    @Autowired JwtTokenProvider jwt;
    @Autowired ProductRepository products;
    @Autowired CatalogStoreRepository stores;
    @Autowired CategoryRepository categories;

    @BeforeEach
    void setUp() {
        stores.save(new CatalogStore(STORE, "Import store", true));
        stores.save(new CatalogStore(32, "Other store", true));
        if (categories.findByCategoryName("Fruits & Vegetables").isEmpty()) {
            categories.save(new Category("Fruits & Vegetables", "", null));
        }
        products.deleteAll(products.findByStoreIdOrderByProductIdAsc(STORE));
    }

    private ResultActions send(byte[] csv, boolean confirm, String role, Integer store) throws Exception {
        return mvc.perform(multipart("/products/import").file(new MockMultipartFile("file", "p.csv", "text/csv", csv))
                .param("confirm", String.valueOf(confirm)).param("storeId", "32")
                .header("Authorization", "Bearer " + jwt.generateToken("someone", role, store)));
    }

    private ResultActions send(String csv, boolean confirm) throws Exception {
        return send(csv.getBytes(StandardCharsets.UTF_8), confirm, Roles.STAFF, STORE);
    }

    private List<Product> saved() {
        return products.findByStoreIdOrderByProductIdAsc(STORE);
    }

    @Test
    void checksFirstThenAddsToOwnStoreAndCustomersSeeThem() throws Exception {
        mvc.perform(get("/products?storeId=" + STORE)).andExpect(jsonPath("$.data.length()").value(0)); // now cached
        String csv = "\uFEFF" + HEAD
                + "\"Tomato, hybrid\",fruits and vegetables,\"\u20B91,200.50\",1300,1 kg,20,\"Fresh \"\"red\"\"\ntomatoes\",https://img.example/t.jpg\r\n"
                + ",,,,,,,\r\n"
                + "Onion,Fruits & Vegetables,30,,,0,,\r\n";
        send(csv, false).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.newCount").value(2)).andExpect(jsonPath("$.data.errorCount").value(0))
                .andExpect(jsonPath("$.data.added").value(0)).andExpect(jsonPath("$.data.rows[1].row").value(4));
        assertThat(saved()).isEmpty();

        send(csv, true).andExpect(status().isOk()).andExpect(jsonPath("$.data.added").value(2));
        Product tomato = saved().get(0);
        assertThat(tomato.getProductName()).isEqualTo("Tomato, hybrid");
        assertThat(tomato.getProductCategory()).isEqualTo("Fruits & Vegetables");
        assertThat(tomato.getPrice()).isEqualByComparingTo("1200.50");
        assertThat(tomato.getProductDesc()).isEqualTo("Fresh \"red\" tomatoes");
        assertThat(saved().get(1).getMrp()).isNull();
        assertThat(saved().get(1).getImageUrl()).isNull();
        mvc.perform(get("/products?storeId=" + STORE)).andExpect(jsonPath("$.data.length()").value(2));

        // The same file again adds nothing
        send(csv, true).andExpect(jsonPath("$.data.added").value(0)).andExpect(jsonPath("$.data.existingCount").value(2));
        assertThat(saved()).hasSize(2);
    }

    @Test
    void anyMistakeMeansNothingIsAdded() throws Exception {
        String csv = HEAD + "Good,Fruits & Vegetables,10,,,5,,\nBad,Toys,abc,,,,,\ngood,Fruits & Vegetables,12,,,5,,\n";
        send(csv, false).andExpect(jsonPath("$.data.errorCount").value(2))
                .andExpect(jsonPath("$.data.rows[1].problems.length()").value(3))
                .andExpect(jsonPath("$.data.rows[2].problems[0]").value("Same name and pack size as row 2"));
        send(csv, true).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("Correct the 2 rows")));
        assertThat(saved()).isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '~', value = {
            "\"1,50\"|10|isn't an amount",
            "1.999|10|isn't an amount",
            "1e5|10|isn't an amount",
            "-5|10|isn't an amount",
            "0|10|must be more than",
            "9999999|10|is too high",
            "10|2.5|whole number",
            "10|-1|whole number",
            "10|99999999999|whole number"})
    void refusesUnclearNumbers(String price, String stock, String problem) throws Exception {
        send("name,category,price,stock\nX,Fruits & Vegetables," + price + "," + stock + "\n", false)
                .andExpect(jsonPath("$.data.rows[0].problems.length()").value(1))
                .andExpect(jsonPath("$.data.rows[0].problems[0]").value(containsString(problem)));
    }

    @Test
    void otherRowMistakes() throws Exception {
        send(HEAD + "A,Fruits & Vegetables,10,5,,1,,\nB,Fruits & Vegetables,10,,,1,,http://x.in/a.jpg\n"
                + "C,Fruits & Vegetables,10,,,1,,javascript:alert(1)\nExample product (delete this row),Fruits & Vegetables,10,,,1,,\n"
                + "D,Fruits & Vegetables,1,200,,1,,,oops\n" + "E".repeat(256) + ",Fruits & Vegetables,10,,,1,,\n", false)
                .andExpect(jsonPath("$.data.rows[0].problems[0]").value(containsString("MRP can't be lower")))
                .andExpect(jsonPath("$.data.rows[1].problems[0]").value(containsString("https://")))
                .andExpect(jsonPath("$.data.rows[2].problems[0]").value(containsString("https://")))
                .andExpect(jsonPath("$.data.rows[3].problems[0]").value(containsString("example row")))
                .andExpect(jsonPath("$.data.rows[4].problems[0]").value(containsString("more values than headings")))
                .andExpect(jsonPath("$.data.rows[5].problems[0]").value(containsString("too long")));
    }

    @Test
    void readsOtherExcelFormats() throws Exception {
        String semicolons = "name;category;price;stock;Shelf\nCaf\u00e9 beans;Fruits & Vegetables;10;5;A1\n";
        send(semicolons.getBytes(Charset.forName("windows-1252")), false, Roles.STORE_OWNER, STORE)
                .andExpect(jsonPath("$.data.rows[0].name").value("Caf\u00e9 beans"))
                .andExpect(jsonPath("$.data.ignoredColumns[0]").value("Shelf"));
        String tabs = "\uFEFF" + "name\tcategory\tprice\tstock\n\u0938\u0947\u092c\tFruits & Vegetables\t10\t5\n";
        send(tabs.getBytes(StandardCharsets.UTF_16LE), false, Roles.STORE_OWNER, STORE)
                .andExpect(jsonPath("$.data.rows[0].name").value("\u0938\u0947\u092c"));
    }

    @Test
    void explainsFilesItCannotUse() throws Exception {
        String[][] cases = {
                {"PK\u0003\u0004zip", "This is an Excel file"},
                {"", "empty"},
                {"\n\n", "empty"},
                {HEAD, "no products"},
                {"name,price\nA,1\n", "Missing: category, stock"},
                {"name,name,category,price,stock\n", "more than one"},
                {"name,category,price,stock\n\"A,b,1,1\n", "Row 2 has a quote"},
                {"name,category,price,stock\n" + "A,b,1,1\n".repeat(1001), "at most 1000"},
                {"x".repeat(1024 * 1024 + 1), "too large"}};
        for (String[] c : cases) {
            send(c[0], false).andExpect(status().is4xxClientError()).andExpect(jsonPath("$.message").value(containsString(c[1])));
        }
    }

    @Test
    void onlyTheStoresTeamAndOnlyTheirStore() throws Exception {
        byte[] csv = (HEAD + "Kiwi,Fruits & Vegetables,10,,,5,,\n").getBytes(StandardCharsets.UTF_8);
        send(csv, true, Roles.CUSTOMER, null).andExpect(status().isForbidden());
        send(csv, true, Roles.RIDER, STORE).andExpect(status().isForbidden());
        // storeId=32 is sent along, but the owner's own store is used
        send(csv, true, Roles.STORE_OWNER, STORE).andExpect(status().isOk());
        assertThat(saved()).hasSize(1);
        assertThat(products.findByStoreIdOrderByProductIdAsc(32)).isEmpty();
    }
}
