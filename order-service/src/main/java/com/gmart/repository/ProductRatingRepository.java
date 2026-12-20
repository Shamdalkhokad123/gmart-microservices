package com.gmart.repository;

import com.gmart.entity.ProductRating;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ProductRatingRepository extends JpaRepository<ProductRating, Long> {
    List<ProductRating> findByOrderId(Integer orderId);
    List<ProductRating> findByProductIdOrderByCreatedAtDesc(Integer productId);
    List<ProductRating> findTop100ByOrderByCreatedAtDesc();
    List<ProductRating> findTop100ByStoreIdOrderByCreatedAtDesc(Integer storeId);
}
