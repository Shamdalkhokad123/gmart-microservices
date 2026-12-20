package com.gmart.repository;

import com.gmart.entity.OrderRating;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface OrderRatingRepository extends JpaRepository<OrderRating, Long> {
    Optional<OrderRating> findByOrderId(Integer orderId);
    boolean existsByOrderId(Integer orderId);
    List<OrderRating> findByStoreIdOrderByCreatedAtDesc(Integer storeId);
    List<OrderRating> findByRiderUsernameOrderByCreatedAtDesc(String riderUsername);
    List<OrderRating> findTop100ByOrderByCreatedAtDesc();
    List<OrderRating> findTop100ByStoreIdOrderByCreatedAtDesc(Integer storeId);
}
