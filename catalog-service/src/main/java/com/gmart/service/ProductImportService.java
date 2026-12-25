package com.gmart.service;

import com.gmart.config.CacheConfig;
import com.gmart.entity.Category;
import com.gmart.entity.Product;
import com.gmart.repository.CatalogStoreRepository;
import com.gmart.repository.CategoryRepository;
import com.gmart.repository.ProductRepository;
import com.gmart.security.CurrentUser;
import com.gmart.web.BusinessException;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Adds many products to a store from a CSV file. {@link #check} reports what would happen, row by row;
 * {@link #add} then saves every new product, or none if any row has a mistake.
 */
@Service
public class ProductImportService {

    public static final int MAX_BYTES = 1024 * 1024;
    public static final int MAX_ROWS = 1000;
    private static final BigDecimal MAX_PRICE = new BigDecimal("1000000");

    /** NEW: will be added. EXISTS: the store already sells it, so it is left as it is. */
    public enum Status { NEW, EXISTS, ERROR }

    /** {@code row} is the row number in the spreadsheet. Price and stock are null when they can't be read. */
    public record Row(int row, Status status, String name, String category, BigDecimal price, BigDecimal mrp,
                      String unit, Integer stock, List<String> problems) {
    }

    public record Result(int added, int newCount, int existingCount, int errorCount, List<String> ignoredColumns, List<Row> rows) {
    }

    private record Parsed(Result result, List<Product> products) {
    }

    /** Column headings people may use, written in lower case letters only. */
    private static final Map<String, String> COLUMNS = Map.ofEntries(
            Map.entry("name", "name"), Map.entry("productname", "name"), Map.entry("product", "name"),
            Map.entry("category", "category"), Map.entry("productcategory", "category"),
            Map.entry("price", "price"), Map.entry("sellingprice", "price"),
            Map.entry("mrp", "mrp"),
            Map.entry("unit", "unit"), Map.entry("packsize", "unit"), Map.entry("pack", "unit"),
            Map.entry("stock", "stock"), Map.entry("quantity", "stock"), Map.entry("qty", "stock"),
            Map.entry("description", "description"), Map.entry("desc", "description"),
            Map.entry("image", "image"), Map.entry("imageurl", "image"));

    private final ProductRepository products;
    private final CatalogStoreRepository stores;
    private final CategoryRepository categories;
    private final ProductTranslationService translator;

    public ProductImportService(ProductRepository products, CatalogStoreRepository stores,
                                CategoryRepository categories, ProductTranslationService translator) {
        this.products = products;
        this.stores = stores;
        this.categories = categories;
        this.translator = translator;
    }

    @Transactional(readOnly = true)
    public Result check(CurrentUser me, Integer storeId, byte[] file) {
        Integer store = store(me, storeId);
        if (!stores.existsById(store)) {
            throw new BusinessException("Choose an existing store");
        }
        return parse(store, file).result();
    }

    @Transactional
    @CacheEvict(cacheNames = {CacheConfig.PRODUCTS, CacheConfig.PRODUCT_BY_ID, CacheConfig.PRODUCTS_BY_CATEGORY}, allEntries = true)
    public Result add(CurrentUser me, Integer storeId, byte[] file) {
        Integer store = store(me, storeId);
        // One upload per store at a time, so sending the same file twice can't add everything twice
        stores.lockById(store).orElseThrow(() -> new BusinessException("Choose an existing store"));
        Parsed parsed = parse(store, file);
        Result r = parsed.result();
        if (r.errorCount() > 0) {
            throw new BusinessException("Nothing was added. Correct the " + r.errorCount()
                    + (r.errorCount() == 1 ? " row with a mistake" : " rows with mistakes") + " and upload the file again.");
        }
        List<Product> saved = products.saveAll(parsed.products());
        translator.scheduleAllAfterCommit(saved);
        return new Result(saved.size(), r.newCount(), r.existingCount(), 0, r.ignoredColumns(), r.rows());
    }

    private static Integer store(CurrentUser me, Integer storeId) {
        Integer store = me.isSuperAdmin() ? storeId : me.requireStore();
        if (store == null) {
            throw new BusinessException("Choose a store");
        }
        me.requireManage(store);
        return store;
    }

    private Parsed parse(Integer store, byte[] file) {
        if (file == null || file.length == 0) {
            throw new BusinessException("The file is empty");
        }
        if (file.length > MAX_BYTES) {
            throw new BusinessException("The file is too large (max 1 MB)", 413);
        }
        List<List<String>> sheet = CsvReader.read(file);
        int header = 0;
        while (header < sheet.size() && isBlank(sheet.get(header))) header++;
        if (header == sheet.size()) {
            throw new BusinessException("The file is empty");
        }
        List<String> ignored = new ArrayList<>();
        Map<String, Integer> columns = columns(sheet.get(header), ignored);
        long filled = sheet.stream().skip(header + 1L).filter(r -> !isBlank(r)).count();
        if (filled == 0) {
            throw new BusinessException("The file has no products under the headings");
        }
        if (filled > MAX_ROWS) {
            throw new BusinessException("The file has " + filled + " products. Upload at most " + MAX_ROWS + " at a time.");
        }

        Map<String, String> categoryNames = categories.findAll().stream().map(Category::getCategoryName)
                .collect(Collectors.toMap(ProductImportService::categoryKey, c -> c, (a, b) -> a));
        Set<String> existing = products.findByStoreIdOrderByProductIdAsc(store).stream()
                .map(p -> key(p.getProductName(), p.getUnit())).collect(Collectors.toCollection(HashSet::new));
        Map<String, Integer> seen = new HashMap<>();
        List<Row> rows = new ArrayList<>();
        List<Product> toAdd = new ArrayList<>();
        int width = sheet.get(header).size();
        for (int i = header + 1; i < sheet.size(); i++) {
            List<String> cells = sheet.get(i);
            if (isBlank(cells)) continue;
            int number = i + 1;
            List<String> problems = new ArrayList<>();
            Product p = product(cells, columns, categoryNames, problems);
            if (cells.stream().skip(width).anyMatch(c -> !c.isEmpty())) {
                problems.add("There are more values than headings. Put values that contain a comma in quotes");
            }
            Status status = Status.NEW;
            if (p.getProductName() != null) {
                String key = key(p.getProductName(), p.getUnit());
                Integer earlier = seen.putIfAbsent(key, number);
                if (earlier != null) {
                    problems.add("Same name and pack size as row " + earlier);
                } else if (existing.contains(key)) {
                    status = Status.EXISTS;
                }
            }
            if (!problems.isEmpty()) {
                status = Status.ERROR;
            }
            if (status == Status.NEW) {
                p.setStoreId(store);
                toAdd.add(p);
            }
            rows.add(new Row(number, status, p.getProductName(), p.getProductCategory(), p.getPrice(), p.getMrp(),
                    p.getUnit(), p.getStock(), problems));
        }
        return new Parsed(new Result(0, count(rows, Status.NEW), count(rows, Status.EXISTS), count(rows, Status.ERROR),
                ignored, rows), toAdd);
    }

    private static Map<String, Integer> columns(List<String> header, List<String> ignored) {
        Map<String, Integer> found = new LinkedHashMap<>();
        for (int i = 0; i < header.size(); i++) {
            String title = header.get(i);
            if (title.isEmpty()) continue;
            String column = COLUMNS.get(title.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", ""));
            if (column == null) {
                ignored.add(title);
            } else if (found.putIfAbsent(column, i) != null) {
                throw new BusinessException("There is more than one \"" + column + "\" column");
            }
        }
        List<String> missing = List.of("name", "category", "price", "stock").stream().filter(c -> !found.containsKey(c)).toList();
        if (!missing.isEmpty()) {
            throw new BusinessException("The first row must have the column headings. Missing: " + String.join(", ", missing));
        }
        return found;
    }

    private static Product product(List<String> cells, Map<String, Integer> columns, Map<String, String> categoryNames,
                                   List<String> problems) {
        Product p = new Product();
        p.setProductName(text(cells, columns, "name", 255, problems));
        if (p.getProductName() == null) {
            problems.add("Name is missing");
        } else if (p.getProductName().toLowerCase(Locale.ROOT).startsWith("example product")) {
            problems.add("Delete this example row");
        }
        String category = text(cells, columns, "category", 255, problems);
        p.setProductCategory(category == null ? null : categoryNames.getOrDefault(categoryKey(category), category));
        if (category == null) {
            problems.add("Category is missing");
        } else if (!categoryNames.containsKey(categoryKey(category))) {
            problems.add("There is no category \"" + category + "\"");
        }
        p.setPrice(money(cells, columns, "price", "Price", problems));
        if (p.getPrice() == null && cell(cells, columns, "price").isEmpty()) {
            problems.add("Price is missing");
        }
        p.setMrp(money(cells, columns, "mrp", "MRP", problems));
        if (p.getPrice() != null && p.getMrp() != null && p.getMrp().compareTo(p.getPrice()) < 0) {
            problems.add("MRP can't be lower than the price");
        }
        p.setUnit(text(cells, columns, "unit", 255, problems));
        p.setStock(stock(cell(cells, columns, "stock"), problems));
        p.setProductDesc(text(cells, columns, "description", 1000, problems));
        p.setImageUrl(text(cells, columns, "image", 255, problems));
        if (p.getImageUrl() != null && !p.getImageUrl().matches("(https://[^\\s/]+|/api/products/images)/\\S+")) {
            problems.add("Image must be a link that starts with https://");
        }
        return p;
    }

    private static String cell(List<String> cells, Map<String, Integer> columns, String column) {
        Integer i = columns.get(column);
        return i == null || i >= cells.size() ? "" : cells.get(i);
    }

    private static String text(List<String> cells, Map<String, Integer> columns, String column, int max, List<String> problems) {
        String s = cell(cells, columns, column).replaceAll("[\\s\\p{Cntrl}\\u00A0]+", " ").trim();
        if (s.length() > max) {
            problems.add(Character.toUpperCase(column.charAt(0)) + column.substring(1) + " is too long (max " + max + " characters)");
        }
        return s.isEmpty() ? null : s;
    }

    /** Accepts "1200", "1,200.50", "1,20,000" and a leading rupee sign or "Rs"; never guesses what "1,50" means. */
    private static BigDecimal money(List<String> cells, Map<String, Integer> columns, String column, String label, List<String> problems) {
        String raw = cell(cells, columns, column);
        if (raw.isEmpty()) return null;
        String s = raw.replaceFirst("(?i)^(\u20B9|rs\\.?|inr)", "").replaceAll("[\\s\\u00A0]", "");
        if (!s.matches("([0-9]{1,9}|[0-9]{1,3}(,[0-9]{2,3})*,[0-9]{3})(\\.[0-9]{1,2})?")) {
            problems.add(label + " \"" + shorten(raw) + "\" isn't an amount like 49 or 49.50");
            return null;
        }
        BigDecimal amount = new BigDecimal(s.replace(",", ""));
        if (amount.signum() <= 0) {
            problems.add(label + " must be more than \u20B90");
        } else if (amount.compareTo(MAX_PRICE) >= 0) {
            problems.add(label + " is too high");
        }
        return amount;
    }

    private static Integer stock(String raw, List<String> problems) {
        if (raw.isEmpty()) {
            problems.add("Stock is missing");
            return null;
        }
        if (!raw.matches("[0-9]{1,6}(\\.0+)?")) {
            problems.add("Stock \"" + shorten(raw) + "\" must be a whole number, 0 or more");
            return null;
        }
        return new BigDecimal(raw).intValue();
    }

    private static String shorten(String s) {
        return s.length() > 40 ? s.substring(0, 40) + "\u2026" : s;
    }

    private static boolean isBlank(List<String> cells) {
        return cells.stream().allMatch(String::isEmpty);
    }

    private static String key(String name, String unit) {
        return squash(name) + "\n" + squash(unit).replace(" ", "");
    }

    /** "Fruits and vegetables" is the same category as "Fruits & Vegetables". */
    private static String categoryKey(String name) {
        return squash(name).replace(" and ", " & ");
    }

    private static String squash(String s) {
        return s == null ? "" : s.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static int count(List<Row> rows, Status status) {
        return (int) rows.stream().filter(r -> r.status() == status).count();
    }
}
