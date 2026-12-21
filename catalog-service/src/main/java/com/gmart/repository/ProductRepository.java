package com.gmart.repository;

import com.gmart.entity.Product;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ProductRepository extends JpaRepository<Product, Integer> {

    /**
     * What customers can see: products of active stores, optionally one store, one category
     * and/or a search text (name or description).
     */
    @Query("""
            select p from Product p
            where p.storeId in (select s.id from CatalogStore s where s.active = true)
              and (:storeId is null or p.storeId = :storeId)
              and (:category is null or lower(p.productCategory) = lower(:category))
              and (:q is null or lower(p.productName) like lower(concat('%', :q, '%'))
                              or lower(p.productDesc) like lower(concat('%', :q, '%'))
                              or lower(p.nameHi) like lower(concat('%', :q, '%'))
                              or lower(p.nameMr) like lower(concat('%', :q, '%'))
                              or lower(p.nameKn) like lower(concat('%', :q, '%')))
            order by p.productId""")
    List<Product> findVisible(@Param("storeId") Integer storeId, @Param("category") String category, @Param("q") String q);

    @Query("""
            select p from Product p
            where p.storeId in (select s.id from CatalogStore s where s.active = true)
              and (:storeId is null or p.storeId = :storeId)
              and (:category is null or lower(p.productCategory) = lower(:category))
              and (:inStock = false or (p.stock is not null and p.stock > 0))
              and (:q is null or lower(p.productName) like lower(concat('%', :q, '%'))
                              or lower(p.productDesc) like lower(concat('%', :q, '%'))
                              or lower(p.nameHi) like lower(concat('%', :q, '%'))
                              or lower(p.nameMr) like lower(concat('%', :q, '%'))
                              or lower(p.nameKn) like lower(concat('%', :q, '%')))""")
    Page<Product> findVisiblePaged(@Param("storeId") Integer storeId,
                                   @Param("category") String category,
                                   @Param("inStock") boolean inStock,
                                   @Param("q") String q,
                                   Pageable pageable);

    @Query("""
            select p from Product p
            where p.storeId = :storeId
              and (:lowStockOnly = false or p.stock is null or p.stock <= 5)
              and (:q is null or lower(p.productName) like lower(concat('%', :q, '%'))
                              or lower(p.productCategory) like lower(concat('%', :q, '%'))
                              or lower(p.nameHi) like lower(concat('%', :q, '%'))
                              or lower(p.nameMr) like lower(concat('%', :q, '%'))
                              or lower(p.nameKn) like lower(concat('%', :q, '%')))""")
    Page<Product> findManagePaged(@Param("storeId") Integer storeId,
                                  @Param("lowStockOnly") boolean lowStockOnly,
                                  @Param("q") String q,
                                  Pageable pageable);

    @Query("select p from Product p where p.productId = :id and p.storeId in (select s.id from CatalogStore s where s.active = true)")
    Optional<Product> findVisibleById(@Param("id") Integer id);

    /** Store console: everything a store sells, visible or not. */
    List<Product> findByStoreIdOrderByProductIdAsc(Integer storeId);

    /** Row lock for stock changes. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Product p where p.productId = :id")
    Optional<Product> lockById(@Param("id") Integer id);

    // ---------------- SQL aggregations (replaces findAll in analytics) ----------------

    @Query("select count(p) from Product p where (:storeId is null or p.storeId = :storeId)")
    long countScoped(@Param("storeId") Integer storeId);

    @Query("select count(p) from Product p where (:storeId is null or p.storeId = :storeId) and (p.stock is null or p.stock <= 0)")
    long countOutOfStock(@Param("storeId") Integer storeId);

    @Query("select count(p) from Product p where (:storeId is null or p.storeId = :storeId) and p.stock is not null and p.stock > 0 and p.stock <= :threshold")
    long countLowStock(@Param("storeId") Integer storeId, @Param("threshold") int threshold);

    @Query("select p from Product p where (:storeId is null or p.storeId = :storeId) and (p.stock is null or p.stock <= 0) order by p.productId asc")
    List<Product> findOutOfStockTop(@Param("storeId") Integer storeId, Pageable pageable);

    @Query("select p from Product p where (:storeId is null or p.storeId = :storeId) and p.stock is not null and p.stock > 0 and p.stock <= :threshold order by p.stock asc, p.productId asc")
    List<Product> findLowStockTop(@Param("storeId") Integer storeId, @Param("threshold") int threshold, Pageable pageable);

    @Query("""
            select coalesce(p.productCategory, 'Uncategorised'), count(p)
            from Product p
            where (:storeId is null or p.storeId = :storeId)
            group by coalesce(p.productCategory, 'Uncategorised')
            order by count(p) desc""")
    List<Object[]> countByCategory(@Param("storeId") Integer storeId);
}
