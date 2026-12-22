package com.gmart.service;

import com.gmart.config.CacheConfig;
import com.gmart.dto.PageResponse;
import com.gmart.entity.CatalogStore;
import com.gmart.entity.Product;
import com.gmart.repository.CatalogStoreRepository;
import com.gmart.repository.ProductRepository;
import com.gmart.security.CurrentUser;
import com.gmart.web.BusinessException;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Products per store. Customers only see products of active (approved, not suspended) stores.
 * Store owners and staff manage their own store's products; the super admin can manage any.
 */
@Service
public class ProductService {

    private final ProductRepository products;
    private final CatalogStoreRepository stores;
    private final ProductTranslationService translator;

    public ProductService(ProductRepository products, CatalogStoreRepository stores,
                          ProductTranslationService translator) {
        this.products = products;
        this.stores = stores;
        this.translator = translator;
    }

    // ---------------- customers ----------------

    /** Visible products, optionally of one store / one category. Cached (search isn't). */
    @Cacheable(cacheNames = CacheConfig.PRODUCTS,
            key = "'s' + (#storeId == null ? 'all' : #storeId) + ':' + (#category == null ? 'all' : #category.toLowerCase())")
    public List<Product> visible(Integer storeId, String category) {
        return withStoreNames(products.findVisible(storeId, blankToNull(category), null));
    }

    public List<Product> search(Integer storeId, String query) {
        return withStoreNames(products.findVisible(storeId, null, blankToNull(query)));
    }

    public PageResponse<Product> visiblePaged(Integer storeId, String category, String query,
                                              boolean inStock, String sortKey, int page, int size) {
        int safePage = PageResponse.clampPage(page);
        int safeSize = PageResponse.clampSize(size);
        Sort sort = switch (sortKey == null ? "" : sortKey.trim().toLowerCase()) {
            case "price_asc" -> Sort.by(Sort.Order.asc("price"), Sort.Order.asc("productId"));
            case "price_desc" -> Sort.by(Sort.Order.desc("price"), Sort.Order.asc("productId"));
            case "name_asc" -> Sort.by(Sort.Order.asc("productName"), Sort.Order.asc("productId"));
            default -> Sort.by(Sort.Order.asc("productId"));
        };
        Page<Product> result = products.findVisiblePaged(
                storeId, blankToNull(category), inStock, blankToNull(query), PageRequest.of(safePage, safeSize, sort));
        return PageResponse.of(withStoreNames(result.getContent()), result.getNumber(), result.getSize(), result.getTotalElements());
    }

    public PageResponse<Product> managePaged(CurrentUser me, Integer storeId, String query,
                                             boolean lowStockOnly, int page, int size) {
        Integer store = me.isSuperAdmin() ? storeId : me.requireStore();
        if (store == null) {
            throw new BusinessException("Choose a store");
        }
        me.requireManage(store);
        int safePage = PageResponse.clampPage(page);
        int safeSize = PageResponse.clampSize(size);
        Page<Product> result = products.findManagePaged(
                store, lowStockOnly, blankToNull(query), PageRequest.of(safePage, safeSize, Sort.by(Sort.Order.asc("productId"))));
        return PageResponse.of(withStoreNames(result.getContent()), result.getNumber(), result.getSize(), result.getTotalElements());
    }

    @Cacheable(CacheConfig.PRODUCT_BY_ID)
    public Product visibleProduct(Integer id) {
        Product p = products.findVisibleById(id).orElseThrow(() -> new BusinessException("Product not found", 404));
        return withStoreNames(List.of(p)).get(0);
    }

    // ---------------- store console ----------------

    /** Owner/staff: their store's products (including hidden ones). Super admin: any store. */
    public List<Product> manageList(CurrentUser me, Integer storeId) {
        Integer store = me.isSuperAdmin() ? storeId : me.requireStore();
        if (store == null) {
            throw new BusinessException("Choose a store");
        }
        me.requireManage(store);
        return withStoreNames(products.findByStoreIdOrderByProductIdAsc(store));
    }

    @Transactional
    @CacheEvict(cacheNames = {CacheConfig.PRODUCTS, CacheConfig.PRODUCT_BY_ID, CacheConfig.PRODUCTS_BY_CATEGORY}, allEntries = true)
    public Product create(CurrentUser me, Product product) {
        // owners and staff always create in their own store; the super admin names the store
        Integer store = me.isSuperAdmin() ? product.getStoreId() : me.requireStore();
        if (store == null || !stores.existsById(store)) {
            throw new BusinessException("Choose an existing store for this product");
        }
        me.requireManage(store);
        validate(product);
        product.setProductId(null);
        product.setStoreId(store);
        Product saved = products.save(product);
        if (needsTranslation(saved)) {
            translator.scheduleAfterCommit(saved.getProductId(), saved.getProductName(), false);
        }
        return saved;
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(cacheNames = CacheConfig.PRODUCT_BY_ID, key = "#id"),
            @CacheEvict(cacheNames = {CacheConfig.PRODUCTS, CacheConfig.PRODUCTS_BY_CATEGORY}, allEntries = true)
    })
    public Product update(CurrentUser me, Integer id, Product updated) {
        Product existing = products.findById(id).orElseThrow(() -> new BusinessException("Product not found", 404));
        me.requireManage(existing.getStoreId());
        validate(updated);
        String oldName = existing.getProductName() == null ? "" : existing.getProductName().trim();
        String newName = updated.getProductName().trim();
        boolean renamed = !oldName.equalsIgnoreCase(newName);
        existing.setProductName(updated.getProductName());
        existing.setNameHi(blankToNull(updated.getNameHi()));
        existing.setNameMr(blankToNull(updated.getNameMr()));
        existing.setNameKn(blankToNull(updated.getNameKn()));
        existing.setProductDesc(updated.getProductDesc());
        existing.setProductCategory(updated.getProductCategory());
        existing.setPrice(updated.getPrice());
        existing.setMrp(updated.getMrp());
        existing.setUnit(updated.getUnit());
        existing.setStock(updated.getStock());
        if (updated.getImageUrl() != null && !updated.getImageUrl().isBlank()) {
            existing.setImageUrl(updated.getImageUrl());
        }
        Product saved = products.save(existing);
        if (renamed || needsTranslation(saved)) {
            translator.scheduleAfterCommit(saved.getProductId(), saved.getProductName(), renamed);
        }
        return saved;
    }

    @Transactional
    @Caching(evict = {
            @CacheEvict(cacheNames = CacheConfig.PRODUCT_BY_ID, key = "#id"),
            @CacheEvict(cacheNames = {CacheConfig.PRODUCTS, CacheConfig.PRODUCTS_BY_CATEGORY}, allEntries = true)
    })
    public void delete(CurrentUser me, Integer id) {
        Product existing = products.findById(id).orElseThrow(() -> new BusinessException("Product not found", 404));
        me.requireManage(existing.getStoreId());
        products.delete(existing);
    }

    // ---------------- store-service sync ----------------

    @Transactional
    @CacheEvict(cacheNames = {CacheConfig.PRODUCTS, CacheConfig.PRODUCT_BY_ID, CacheConfig.PRODUCTS_BY_CATEGORY}, allEntries = true)
    public void syncStore(Integer id, String name, boolean active) {
        CatalogStore s = stores.findById(id).orElseGet(() -> new CatalogStore(id, name, active));
        s.setName(name);
        s.setActive(active);
        stores.save(s);
    }

    // ---------------- helpers ----------------

    public List<Product> withStoreNames(List<Product> list) {
        if (list == null || list.isEmpty()) return list;
        java.util.Set<Integer> storeIds = list.stream()
                .map(Product::getStoreId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
        if (storeIds.isEmpty()) return list;
        Map<Integer, String> names = stores.findAllById(storeIds).stream()
                .collect(Collectors.toMap(CatalogStore::getId, CatalogStore::getName, (a, b) -> a));
        list.forEach(p -> p.setStoreName(names.get(p.getStoreId())));
        return list;
    }

    private static void validate(Product p) {
        if (p.getProductName() == null || p.getProductName().isBlank() || p.getProductCategory() == null || p.getProductCategory().isBlank()) {
            throw new BusinessException("Product name and category are required");
        }
        if (p.getPrice() == null || p.getPrice().signum() <= 0) {
            throw new BusinessException("Price must be more than ₹0");
        }
        if (p.getMrp() != null && p.getMrp().compareTo(p.getPrice()) < 0) {
            throw new BusinessException("MRP can't be lower than the selling price");
        }
        if (p.getStock() != null && p.getStock() < 0) {
            throw new BusinessException("Stock can't be negative");
        }
        if (p.getPrice().compareTo(new BigDecimal("1000000")) >= 0) {
            throw new BusinessException("Price is too high");
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() || "all".equalsIgnoreCase(s.trim()) ? null : s.trim();
    }

    private static boolean needsTranslation(Product p) {
        return p.getNameHi() == null || p.getNameHi().isBlank()
                || p.getNameMr() == null || p.getNameMr().isBlank()
                || p.getNameKn() == null || p.getNameKn().isBlank();
    }
}
