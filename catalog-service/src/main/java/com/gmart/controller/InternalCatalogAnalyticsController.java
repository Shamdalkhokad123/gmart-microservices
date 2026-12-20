package com.gmart.controller;

import com.gmart.dto.ApiResponse;
import com.gmart.entity.Product;
import com.gmart.repository.CategoryRepository;
import com.gmart.repository.ProductRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;
import java.util.stream.Collectors;

/** Service-to-service read-only catalog analytics API (X-Internal-Token) used by assistant-service. */
@RestController
@RequestMapping("/internal/analytics")
public class InternalCatalogAnalyticsController {

    private static final int LOW_STOCK_THRESHOLD = 5;

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;

    public InternalCatalogAnalyticsController(ProductRepository productRepository, CategoryRepository categoryRepository) {
        this.productRepository = productRepository;
        this.categoryRepository = categoryRepository;
    }

    @GetMapping("/catalog")
    public ResponseEntity<ApiResponse<Map<String, Object>>> catalogAnalytics(
            @RequestParam(required = false) Integer storeId) {
        List<Product> products = storeId != null
                ? productRepository.findByStoreIdOrderByProductIdAsc(storeId)
                : productRepository.findAll();

        List<Product> outOfStock = products.stream()
                .filter(p -> p.getStock() == null || p.getStock() <= 0)
                .toList();
        List<Product> lowStock = products.stream()
                .filter(p -> p.getStock() != null && p.getStock() > 0 && p.getStock() <= LOW_STOCK_THRESHOLD)
                .sorted(Comparator.comparingInt(Product::getStock))
                .toList();

        Map<String, Long> byCategory = products.stream()
                .collect(Collectors.groupingBy(
                        p -> p.getProductCategory() == null ? "Uncategorised" : p.getProductCategory(),
                        TreeMap::new, Collectors.counting()));

        List<Map<String, Object>> categoryCounts = byCategory.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .map(e -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("category", e.getKey());
                    m.put("productCount", e.getValue());
                    return m;
                }).toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalProducts", products.size());
        result.put("categoryCount", categoryRepository.count());
        result.put("outOfStockCount", outOfStock.size());
        result.put("lowStockCount", lowStock.size());
        result.put("lowStockProducts", lowStock.stream().limit(15).map(InternalCatalogAnalyticsController::summary).toList());
        result.put("outOfStockProducts", outOfStock.stream().limit(15).map(InternalCatalogAnalyticsController::summary).toList());
        result.put("categoryCounts", categoryCounts);

        return ResponseEntity.ok(ApiResponse.success("Catalog analytics", result));
    }

    private static Map<String, Object> summary(Product p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("productId", p.getProductId());
        m.put("productName", p.getProductName());
        m.put("category", p.getProductCategory());
        m.put("price", p.getPrice());
        m.put("stock", p.getStock() == null ? 0 : p.getStock());
        m.put("storeId", p.getStoreId());
        return m;
    }
}
