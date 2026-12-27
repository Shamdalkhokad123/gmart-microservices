package com.gmart.service;

import com.gmart.dto.PageResponse;
import com.gmart.entity.Product;
import com.gmart.security.CurrentUser;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/**
 * Product search that forgives spelling mistakes. The normal search always goes first and its
 * results are never changed; only when it finds nothing are the closest products shown instead.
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
        List<Product> exact = products.search(storeId, query);
        if (!exact.isEmpty()) return new Found<>(exact, false);
        List<Product> closest = SpellingMatcher.closest(products.visible(storeId, null), query);
        return new Found<>(closest, !closest.isEmpty());
    }

    public Found<PageResponse<Product>> visiblePaged(Integer storeId, String category, String query,
                                                     boolean inStock, String sortKey, int page, int size) {
        PageResponse<Product> exact = products.visiblePaged(storeId, category, query, inStock, sortKey, page, size);
        if (exact.getTotalElements() > 0 || noText(query)) return new Found<>(exact, false);
        // the filters come after the matching: when the milk is sold out, "milk" must not turn into something else
        String wanted = noText(category) ? null : category.trim();
        return page(SpellingMatcher.closest(products.visible(storeId, null), query),
                p -> (wanted == null || wanted.equalsIgnoreCase(p.getProductCategory()))
                        && (!inStock || (p.getStock() != null && p.getStock() > 0)),
                order(sortKey), page, size);
    }

    public Found<PageResponse<Product>> managePaged(CurrentUser me, Integer storeId, String query,
                                                    boolean lowStockOnly, int page, int size) {
        PageResponse<Product> exact = products.managePaged(me, storeId, query, lowStockOnly, page, size);
        if (exact.getTotalElements() > 0 || noText(query)) return new Found<>(exact, false);
        return page(SpellingMatcher.closest(products.manageList(me, storeId), query),
                p -> !lowStockOnly || p.getStock() == null || p.getStock() <= LOW_STOCK,
                order(null), page, size);
    }

    private static Found<PageResponse<Product>> page(List<Product> closest, Predicate<Product> filter,
                                                     Comparator<Product> order, int page, int size) {
        int safePage = PageResponse.clampPage(page);
        int safeSize = PageResponse.clampSize(size);
        List<Product> all = closest.stream().filter(filter).sorted(order).toList();
        List<Product> content = all.stream().skip((long) safePage * safeSize).limit(safeSize).toList();
        return new Found<>(PageResponse.of(content, safePage, safeSize, all.size()), !all.isEmpty());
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
