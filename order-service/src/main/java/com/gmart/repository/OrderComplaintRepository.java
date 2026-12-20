package com.gmart.repository;

import com.gmart.entity.OrderComplaint;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OrderComplaintRepository extends JpaRepository<OrderComplaint, Long> {
    List<OrderComplaint> findByUsernameOrderByCreatedAtDesc(String username);
    List<OrderComplaint> findByOrderIdOrderByCreatedAtDesc(Integer orderId);
    List<OrderComplaint> findAllByOrderByCreatedAtDesc();
    List<OrderComplaint> findByStatusOrderByCreatedAtDesc(OrderComplaint.Status status);
    List<OrderComplaint> findByStoreIdOrderByCreatedAtDesc(Integer storeId);
    List<OrderComplaint> findByStoreIdAndStatusOrderByCreatedAtDesc(Integer storeId, OrderComplaint.Status status);
}
