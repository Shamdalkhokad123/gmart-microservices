package com.gmart.repository;

import com.gmart.entity.PaymentTransaction;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Date;
import java.util.List;
import java.util.Optional;

@Repository
public interface PaymentTransactionRepository extends JpaRepository<PaymentTransaction, Long> {

    Optional<PaymentTransaction> findByRazorpayOrderId(String razorpayOrderId);

    long countByStatus(PaymentTransaction.Status status);

    Optional<PaymentTransaction> findFirstByRazorpayPaymentId(String razorpayPaymentId);

    /** Payments still waiting, old enough that the browser/webhook should have finished them. */
    List<PaymentTransaction> findTop100ByStatusAndCreatedAtBeforeOrderByCreatedAtAsc(PaymentTransaction.Status status, Date before);

    List<PaymentTransaction> findTop100ByStatusOrderByCreatedAtAsc(PaymentTransaction.Status status);

    List<PaymentTransaction> findTop200ByOrderByCreatedAtDesc();

    List<PaymentTransaction> findTop200ByStatusOrderByCreatedAtDesc(PaymentTransaction.Status status);

    @Query("""
            select p from PaymentTransaction p
            where (:status is null or p.status = :status)
              and (:q is null or lower(p.username) like lower(concat('%', :q, '%'))
                              or lower(p.razorpayOrderId) like lower(concat('%', :q, '%'))
                              or lower(coalesce(p.razorpayPaymentId, '')) like lower(concat('%', :q, '%'))
                              or lower(coalesce(p.failureReason, '')) like lower(concat('%', :q, '%'))
                              or cast(coalesce(p.orderId, 0) as string) like concat('%', :q, '%'))
            order by p.createdAt desc, p.id desc""")
    Page<PaymentTransaction> searchPaged(@Param("status") PaymentTransaction.Status status,
                                         @Param("q") String q,
                                         Pageable pageable);

    /** Row lock so the browser callback and the webhook can't both create the order. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PaymentTransaction p where p.razorpayOrderId = :id")
    Optional<PaymentTransaction> lockByRazorpayOrderId(@Param("id") String razorpayOrderId);

    @Query("""
            select p.status, count(p), coalesce(sum(p.amountPaise), 0)
            from PaymentTransaction p
            where (:storeId is null or p.storeId = :storeId)
              and (:fromDate is null or p.createdAt >= :fromDate)
              and (:toDate is null or p.createdAt < :toDate)
            group by p.status""")
    List<Object[]> aggregateByStatus(@Param("storeId") Integer storeId,
                                     @Param("fromDate") Date fromDate,
                                     @Param("toDate") Date toDate);
}
