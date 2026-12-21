package com.gmart.repository;

import com.gmart.entity.OrderRating;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface OrderRatingRepository extends JpaRepository<OrderRating, Long> {
    Optional<OrderRating> findByOrderId(Integer orderId);
    boolean existsByOrderId(Integer orderId);
    List<OrderRating> findByStoreIdOrderByCreatedAtDesc(Integer storeId);
    List<OrderRating> findByRiderUsernameOrderByCreatedAtDesc(String riderUsername);
    List<OrderRating> findTop100ByOrderByCreatedAtDesc();
    List<OrderRating> findTop100ByStoreIdOrderByCreatedAtDesc(Integer storeId);

    @Query("select r.storeId, max(r.storeName), avg(r.storeRating), count(r) from OrderRating r where r.storeId is not null and (:storeId is null or r.storeId = :storeId) group by r.storeId")
    List<Object[]> summarizeByStore(@Param("storeId") Integer storeId);

    @Query("select r.riderUsername, avg(r.deliveryRating), count(r) from OrderRating r where r.riderUsername is not null and r.riderUsername <> '' and r.deliveryRating is not null and (:storeId is null or r.storeId = :storeId) group by r.riderUsername")
    List<Object[]> summarizeByRider(@Param("storeId") Integer storeId);

    @Query("select avg(r.storeRating), avg(r.deliveryRating), count(r) from OrderRating r where (:storeId is null or r.storeId = :storeId)")
    List<Object[]> overallAverages(@Param("storeId") Integer storeId);
}
