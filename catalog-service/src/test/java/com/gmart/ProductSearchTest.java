package com.gmart;

import com.gmart.entity.CatalogStore;
import com.gmart.entity.Product;
import com.gmart.repository.CatalogStoreRepository;
import com.gmart.repository.ProductRepository;
import com.gmart.security.JwtTokenProvider;
import com.gmart.security.Roles;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cache.CacheManager;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Search that forgives spelling mistakes, through the API (h2, no Docker). */
@SpringBootTest(properties = "gmart.seed.demo-data=false")
@AutoConfigureMockMvc
@ActiveProfiles("h2")
class ProductSearchTest {

    @Autowired MockMvc mvc;
    @Autowired JwtTokenProvider jwt;
    @Autowired ProductRepository products;
    @Autowired CatalogStoreRepository stores;
    @Autowired CacheManager caches;

    @BeforeEach
    void setUp() {
        products.deleteAll();
        stores.save(new CatalogStore(21, "Open", true));
        stores.save(new CatalogStore(22, "Second", true));
        stores.save(new CatalogStore(23, "Suspended", false));
        save("Hybrid Tomato", 21, "40", 10);
        save("Cherry Tomato", 21, "90", 0);
        save("Desi Tomato", 22, "30", 3);
        save("Secret Tomato", 23, "10", 5);
        save("Milk", 21, "60", 0);
        save("Silk Tofu", 21, "80", 9);
        caches.getCacheNames().forEach(n -> caches.getCache(n).clear());
    }

    private void save(String name, int store, String price, int stock) {
        Product p = new Product(null, name, "", "Food", new BigDecimal(price), null);
        p.setStoreId(store);
        p.setStock(stock);
        products.save(p);
    }

    @Test
    void misspeltSearchGivesTheClosestVisibleProducts() throws Exception {
        mvc.perform(get("/products").param("search", "tomatoe")).andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Closest products"))
                .andExpect(jsonPath("$.data[*].productName", contains("Hybrid Tomato", "Cherry Tomato", "Desi Tomato")))
                .andExpect(jsonPath("$.data[0].storeName").value("Open"));
        mvc.perform(get("/products").param("search", "tomatoe").param("storeId", "22"))
                .andExpect(jsonPath("$.data[*].productName", contains("Desi Tomato")));
        mvc.perform(get("/products").param("search", "tomatoe").param("storeId", "23")).andExpect(jsonPath("$.data", hasSize(0)));
    }

    @Test
    void correctSearchIsUnchanged() throws Exception {
        mvc.perform(get("/products").param("search", "cherry")).andExpect(jsonPath("$.message").value("Products retrieved"))
                .andExpect(jsonPath("$.data[*].productName", contains("Cherry Tomato")));
        mvc.perform(get("/products").param("search", "xylophone")).andExpect(jsonPath("$.message").value("Products retrieved"))
                .andExpect(jsonPath("$.data", hasSize(0)));
    }

    @Test
    void pagesFilterAndSortTheClosestProducts() throws Exception {
        mvc.perform(get("/products/paged").param("search", "tomatoe").param("sort", "price_asc").param("size", "2"))
                .andExpect(jsonPath("$.message").value("Closest products"))
                .andExpect(jsonPath("$.data.totalElements").value(3)).andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.content[*].productName", contains("Desi Tomato", "Hybrid Tomato")));
        mvc.perform(get("/products/paged").param("search", "tomatoe").param("sort", "price_asc").param("size", "2").param("page", "1"))
                .andExpect(jsonPath("$.data.content[*].productName", contains("Cherry Tomato")));
        mvc.perform(get("/products/paged").param("search", "tomatoe").param("inStock", "true").param("storeId", "21"))
                .andExpect(jsonPath("$.data.content[*].productName", contains("Hybrid Tomato")));
        mvc.perform(get("/products/paged").param("search", "tomatoe").param("page", "50"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content", hasSize(0)));
    }

    @Test
    void localWordsFindTheProductAndItsNamesakes() throws Exception {
        save("Aloo Bhujia", 21, "20", 9);
        save("Fresh Potato", 21, "35", 9);
        Product junk = new Product(null, "Steel Plate", "A standard plate", "Home", new BigDecimal("99"), null);
        junk.setStoreId(21);
        products.save(junk);
        save("Brown Eggs", 21, "70", 0);
        caches.getCacheNames().forEach(n -> caches.getCache(n).clear());
        mvc.perform(get("/products").param("search", "aloo")).andExpect(jsonPath("$.message").value("Products retrieved"))
                .andExpect(jsonPath("$.data[*].productName", contains("Fresh Potato", "Aloo Bhujia")));
        mvc.perform(get("/products").param("search", "anda")).andExpect(jsonPath("$.data[*].productName", contains("Brown Eggs")));
        mvc.perform(get("/products/paged").param("search", "anda").param("inStock", "true"))
                .andExpect(jsonPath("$.data.content", hasSize(0)));
        mvc.perform(get("/products/paged").param("search", "aloo").param("sort", "price_asc"))
                .andExpect(jsonPath("$.data.content[*].productName", contains("Aloo Bhujia", "Fresh Potato")));
        String owner = "Bearer " + jwt.generateToken("owner21", Roles.STORE_OWNER, 21);
        mvc.perform(get("/products/manage/paged").param("search", "doodh").header("Authorization", owner))
                .andExpect(jsonPath("$.data.content[*].productName", contains("Milk")));
    }

    @Test
    void soldOutProductIsNotSwappedForSomethingElse() throws Exception {
        mvc.perform(get("/products/paged").param("search", "milk").param("inStock", "true"))
                .andExpect(jsonPath("$.message").value("Products retrieved")).andExpect(jsonPath("$.data.content", hasSize(0)));
    }

    @Test
    void storeConsoleFindsItsOwnProductsOnly() throws Exception {
        String owner = "Bearer " + jwt.generateToken("owner22", Roles.STORE_OWNER, 22);
        mvc.perform(get("/products/manage/paged").param("search", "tomatoe").header("Authorization", owner))
                .andExpect(jsonPath("$.data.content[*].productName", contains("Desi Tomato")));
        mvc.perform(get("/products/manage/paged").param("search", "tomatoe").param("lowStockOnly", "true").header("Authorization", owner))
                .andExpect(jsonPath("$.data.content", hasSize(1)));
        mvc.perform(get("/products/manage/paged").param("search", "tomatoe")).andExpect(status().is4xxClientError());
    }
}
