package com.gmart.repository;

import com.gmart.entity.ProductRating;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ProductRatingRepository extends JpaRepository<ProductRating, Long> {
    List<ProductRating> findByOrderId(Integer orderId);
    List<ProductRating> findByProductIdOrderByCreatedAtDesc(Integer productId);
    List<ProductRating> findTop100ByOrderByCreatedAtDesc();
    List<ProductRating> findTop100ByStoreIdOrderByCreatedAtDesc(Integer storeId);

    @Query("select r.productId, max(r.productName), avg(r.rating), count(r) from ProductRating r where (:storeId is null or r.storeId = :storeId) group by r.productId")
    List<Object[]> summarizeByProduct(@Param("storeId") Integer storeId);

    @Query("select count(r) from ProductRating r where (:storeId is null or r.storeId = :storeId)")
    long countScoped(@Param("storeId") Integer storeId);
}
