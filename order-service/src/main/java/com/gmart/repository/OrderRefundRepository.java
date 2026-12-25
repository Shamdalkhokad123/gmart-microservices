package com.gmart.repository;

import com.gmart.entity.OrderRefund;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Date;
import java.util.List;
import java.util.Optional;

@Repository
public interface OrderRefundRepository extends JpaRepository<OrderRefund, Long> {

    List<OrderRefund> findByOrderIdOrderByIdAsc(Integer orderId);

    Optional<OrderRefund> findByRequestId(String requestId);

    List<OrderRefund> findTop50ByNextAttemptAtBeforeOrderByIdAsc(Date now);

    @org.springframework.data.jpa.repository.Query("select r.orderId from OrderRefund r where r.id = :id")
    Integer findOrderId(@org.springframework.data.repository.query.Param("id") Long id);

    long countByNextAttemptAtNotNull();
}
