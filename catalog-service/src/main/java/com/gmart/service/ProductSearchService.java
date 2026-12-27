package com.gmart.service;

import com.gmart.dto.PageResponse;
import com.gmart.entity.Product;
import com.gmart.security.CurrentUser;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Product search that forgives spelling mistakes. The normal search goes first and its results are
 * not changed; only when it finds nothing are the closest products shown instead.
 *
 * <p>The exception is a Hindi, Marathi or Kannada word in English letters: "pyaz" shows the onions,
 * then whatever has "pyaz" in its own name. A product that only has those letters somewhere in its
 * description ("anda" in "standard") is left out.
 */
@Service
public class ProductSearchService {

    /** @param closest true when nothing matched as typed and these are the nearest products */
    public record Found<T>(T result, boolean closest) {
    }

    private static final int LOW_STOCK = 5;

    private final ProductService products;

    public ProductSearchService(ProductService products) {
        this.products = products;
    }

    public Found<List<Product>> search(Integer storeId, String query) {
        List<Product> meant = meant(products.visible(storeId, null), query);
        if (!meant.isEmpty()) return new Found<>(meant, false);
        List<Product> exact = products.search(storeId, query);
        if (!exact.isEmpty()) return new Found<>(exact, false);
        List<Product> closest = SpellingMatcher.closest(products.visible(storeId, null), query);
        return new Found<>(closest, !closest.isEmpty());
    }

    public Found<PageResponse<Product>> visiblePaged(Integer storeId, String category, String query,
                                                     boolean inStock, String sortKey, int page, int size) {
        // the filters come after the matching: when the milk is sold out, "milk" must not turn into something else
        String wanted = noText(category) ? null : category.trim();
        Predicate<Product> filter = p -> (wanted == null || wanted.equalsIgnoreCase(p.getProductCategory()))
                && (!inStock || (p.getStock() != null && p.getStock() > 0));
        List<Product> meant = noText(query) ? List.of() : meant(products.visible(storeId, null), query);
        if (!meant.isEmpty()) return new Found<>(page(meant, filter, order(sortKey), page, size), false);

        PageResponse<Product> exact = products.visiblePaged(storeId, category, query, inStock, sortKey, page, size);
        if (exact.getTotalElements() > 0 || noText(query)) return new Found<>(exact, false);
        return closest(page(SpellingMatcher.closest(products.visible(storeId, null), query), filter, order(sortKey), page, size));
    }

    public Found<PageResponse<Product>> managePaged(CurrentUser me, Integer storeId, String query,
                                                    boolean lowStockOnly, int page, int size) {
        PageResponse<Product> exact = products.managePaged(me, storeId, query, lowStockOnly, page, size);
        if (noText(query)) return new Found<>(exact, false);
        Predicate<Product> filter = p -> !lowStockOnly || p.getStock() == null || p.getStock() <= LOW_STOCK;
        List<Product> own = products.manageList(me, storeId);
        List<Product> meant = meant(own, query);
        if (!meant.isEmpty()) return new Found<>(page(meant, filter, order(null), page, size), false);
        if (exact.getTotalElements() > 0) return new Found<>(exact, false);
        return closest(page(SpellingMatcher.closest(own, query), filter, order(null), page, size));
    }

    /** Products a local word stands for, then those with the typed text in their own name ("aloo bhujia"). */
    private static List<Product> meant(List<Product> all, String query) {
        List<Product> translated = SpellingMatcher.translated(all, query);
        if (translated.isEmpty()) return translated;
        String typed = query.trim().toLowerCase(Locale.ROOT);
        Set<Product> result = new LinkedHashSet<>(translated);
        all.stream().filter(p -> p.getProductName().toLowerCase(Locale.ROOT).contains(typed)).forEach(result::add);
        return List.copyOf(result);
    }

    private static Found<PageResponse<Product>> closest(PageResponse<Product> page) {
        return new Found<>(page, page.getTotalElements() > 0);
    }

    private static PageResponse<Product> page(List<Product> closest, Predicate<Product> filter,
                                                     Comparator<Product> order, int page, int size) {
        int safePage = PageResponse.clampPage(page);
        int safeSize = PageResponse.clampSize(size);
        List<Product> all = closest.stream().filter(filter).sorted(order).toList();
        List<Product> content = all.stream().skip((long) safePage * safeSize).limit(safeSize).toList();
        return PageResponse.of(content, safePage, safeSize, all.size());
    }

    private static Comparator<Product> order(String sortKey) {
        Comparator<Product> byId = Comparator.comparing(Product::getProductId);
        return switch (sortKey == null ? "" : sortKey.trim().toLowerCase()) {
            case "price_asc" -> Comparator.comparing(Product::getPrice).thenComparing(byId);
            case "price_desc" -> Comparator.comparing(Product::getPrice).reversed().thenComparing(byId);
            case "name_asc" -> Comparator.comparing(Product::getProductName, String.CASE_INSENSITIVE_ORDER).thenComparing(byId);
            default -> byId;
        };
    }

    /** Same rule as ProductService: "all" means no filter. */
    private static boolean noText(String s) {
        return s == null || s.isBlank() || "all".equalsIgnoreCase(s.trim());
    }
}
