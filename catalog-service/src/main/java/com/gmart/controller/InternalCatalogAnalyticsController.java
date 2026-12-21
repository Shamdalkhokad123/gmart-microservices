package com.gmart.controller;

import com.gmart.dto.ApiResponse;
import com.gmart.entity.Product;
import com.gmart.repository.CategoryRepository;
import com.gmart.repository.ProductRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.*;

/** Service-to-service read-only catalog analytics API (X-Internal-Token) using SQL aggregations. */
@RestController
@RequestMapping("/internal/analytics")
public class InternalCatalogAnalyticsController {

    private static final int LOW_STOCK_THRESHOLD = 5;
    private static final PageRequest TOP_15 = PageRequest.of(0, 15);

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;

    public InternalCatalogAnalyticsController(ProductRepository productRepository, CategoryRepository categoryRepository) {
        this.productRepository = productRepository;
        this.categoryRepository = categoryRepository;
    }

    @GetMapping("/catalog")
    public ResponseEntity<ApiResponse<Map<String, Object>>> catalogAnalytics(
            @RequestParam(required = false) Integer storeId) {
        long totalProducts = productRepository.countScoped(storeId);
        long outOfStockCount = productRepository.countOutOfStock(storeId);
        long lowStockCount = productRepository.countLowStock(storeId, LOW_STOCK_THRESHOLD);

        List<Product> lowStock = productRepository.findLowStockTop(storeId, LOW_STOCK_THRESHOLD, TOP_15);
        List<Product> outOfStock = productRepository.findOutOfStockTop(storeId, TOP_15);

        List<Map<String, Object>> categoryCounts = productRepository.countByCategory(storeId).stream()
                .map(row -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("category", String.valueOf(row[0]));
                    m.put("productCount", ((Number) row[1]).longValue());
                    return m;
                }).toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalProducts", totalProducts);
        result.put("categoryCount", categoryRepository.count());
        result.put("outOfStockCount", outOfStockCount);
        result.put("lowStockCount", lowStockCount);
        result.put("lowStockProducts", lowStock.stream().map(InternalCatalogAnalyticsController::summary).toList());
        result.put("outOfStockProducts", outOfStock.stream().map(InternalCatalogAnalyticsController::summary).toList());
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
