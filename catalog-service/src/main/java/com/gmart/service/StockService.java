package com.gmart.service;

import com.gmart.config.CacheConfig;
import com.gmart.web.BusinessException;
import com.gmart.dto.StockLine;
import com.gmart.entity.Product;
import com.gmart.entity.ProcessedStockRelease;
import com.gmart.repository.ProcessedStockReleaseRepository;
import com.gmart.repository.ProductRepository;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Stock changes requested by order-service at checkout and cancellation. */
@Service
public class StockService {

    private final ProductRepository productRepository;
    private final ProcessedStockReleaseRepository processedReleases;
    private final com.gmart.repository.CatalogStoreRepository stores;
    private final CacheManager cacheManager;

    public StockService(ProductRepository productRepository, ProcessedStockReleaseRepository processedReleases,
                        com.gmart.repository.CatalogStoreRepository stores, CacheManager cacheManager) {
        this.productRepository = productRepository;
        this.processedReleases = processedReleases;
        this.stores = stores;
        this.cacheManager = cacheManager;
    }

    /**
     * All-or-nothing: either every line is reserved or nothing changes.
     * Returns the products at their current price, which is what the customer is charged.
     *
     * <p>Cache strategy: evict only the touched {@code productId} entries from {@code productById}.
     * Only clear list caches ({@code products}, {@code productsByCategory}) when an item crosses
     * the in-stock / out-of-stock boundary so normal checkouts never trigger Redis cache stampedes.</p>
     */
    @Transactional
    public List<Product> reserve(List<StockLine> lines) {
        List<Product> result = new ArrayList<>();
        Set<Integer> touchedIds = new HashSet<>();
        boolean availabilityChanged = false;
        // Lock rows in a fixed order so two concurrent checkouts cannot deadlock
        for (StockLine line : sorted(lines)) {
            Product product = productRepository.lockById(line.productId())
                    .orElseThrow(() -> new BusinessException(name(line) + " is no longer available", 409));
            if (product.getStoreId() == null || !stores.findById(product.getStoreId()).map(s -> s.isActive()).orElse(false)) {
                throw new BusinessException(product.getProductName() + "'s store isn't taking orders right now", 409);
            }
            int stock = product.getStock() == null ? Integer.MAX_VALUE : product.getStock();
            if (stock < line.quantity()) {
                throw new BusinessException(stock <= 0
                        ? product.getProductName() + " just went out of stock"
                        : "Only " + stock + " of " + product.getProductName() + " left", 409);
            }
            if (product.getStock() != null) {
                int next = stock - line.quantity();
                if (next == 0) {
                    availabilityChanged = true;
                }
                product.setStock(next);
            }
            touchedIds.add(product.getProductId());
            result.add(product);
        }
        evictAfterStockChange(touchedIds, availabilityChanged);
        return result;
    }

    /**
     * Puts stock back (cancelled order, or a checkout that failed after reserving).
     * Idempotent per {@code releaseId}: the caller retries until it gets an answer, and a
     * release that was already applied is not applied again. Returns false for a repeat.
     */
    @Transactional
    public boolean release(String releaseId, List<StockLine> lines) {
        if (releaseId == null || releaseId.isBlank()) {
            throw new BusinessException("releaseId is required");
        }
        if (processedReleases.existsById(releaseId)) {
            return false;
        }
        // Inserting first takes the primary-key lock, so two concurrent retries can't both apply
        processedReleases.saveAndFlush(new ProcessedStockRelease(releaseId));
        Set<Integer> touchedIds = new HashSet<>();
        boolean[] availabilityChanged = {false};
        for (StockLine line : sorted(lines)) {
            productRepository.lockById(line.productId()).ifPresent(p -> {
                if (p.getStock() != null) {
                    if (p.getStock() == 0 && line.quantity() > 0) {
                        availabilityChanged[0] = true;
                    }
                    p.setStock(p.getStock() + line.quantity());
                }
                touchedIds.add(p.getProductId());
            });
        }
        evictAfterStockChange(touchedIds, availabilityChanged[0]);
        return true;
    }

    /** The store found none left on the shelf, whatever the recorded stock says. */
    @Transactional
    public void soldOut(Integer productId) {
        productRepository.lockById(productId).ifPresent(p -> {
            boolean wasAvailable = p.getStock() == null || p.getStock() > 0;
            p.setStock(0);
            evictAfterStockChange(Set.of(productId), wasAvailable);
        });
    }

    private void evictAfterStockChange(Set<Integer> productIds, boolean availabilityChanged) {
        Cache byId = cacheManager.getCache(CacheConfig.PRODUCT_BY_ID);
        if (byId != null) {
            productIds.forEach(byId::evict);
        }
        if (availabilityChanged) {
            Cache listCache = cacheManager.getCache(CacheConfig.PRODUCTS);
            if (listCache != null) listCache.clear();
            Cache catCache = cacheManager.getCache(CacheConfig.PRODUCTS_BY_CATEGORY);
            if (catCache != null) catCache.clear();
        }
    }

    private static List<StockLine> sorted(List<StockLine> lines) {
        return lines.stream().sorted(Comparator.comparing(StockLine::productId)).toList();
    }

    private static String name(StockLine line) {
        return line.productName() != null ? line.productName() : "Product " + line.productId();
    }
}
