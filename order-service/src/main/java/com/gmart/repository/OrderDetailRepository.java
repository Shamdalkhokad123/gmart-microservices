package com.gmart.repository;

import com.gmart.entity.OrderDetail;
import com.gmart.entity.OrderStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface OrderDetailRepository extends JpaRepository<OrderDetail, Integer> {
    /**
     * Locks the order row until the transaction ends. Call it first in every change to a running order, so
     * e.g. "Delivered" from the rider and "Cancel and refund" from the store can't both go through.
     */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from OrderDetail o where o.orderId = :id")
    java.util.Optional<OrderDetail> lockForUpdate(@Param("id") Integer id);

    List<OrderDetail> findByUsernameOrderByOrderDateDesc(String username);
    List<OrderDetail> findAllByOrderByOrderDateDesc();

    List<OrderDetail> findByStoreIdOrderByOrderDateDesc(Integer storeId);

    List<OrderDetail> findByRiderUsernameOrderByOrderDateDesc(String riderUsername);

    /** A rider's finished deliveries, latest first. */
    @Query("""
            select o from OrderDetail o
            where o.riderUsername = :rider and o.status in (com.gmart.entity.OrderStatus.DELIVERED, com.gmart.entity.OrderStatus.CANCELLED)
            order by coalesce(o.deliveredAt, o.cancelledAt, o.orderDate) desc, o.orderId desc""")
    Page<OrderDetail> riderHistory(@Param("rider") String rider, Pageable pageable);

    @Query("""
            select o from OrderDetail o
            where o.riderUsername = :rider and o.status = com.gmart.entity.OrderStatus.DELIVERED and o.deliveredAt >= :since""")
    List<OrderDetail> riderDeliveredSince(@Param("rider") String rider, @Param("since") java.util.Date since);

    /** Rows of [slot start, number of orders] for a store's slots from {@code from} on. */
    @Query("""
            select o.deliverySlotStart, count(o) from OrderDetail o
            where o.storeId = :store and o.deliverySlotStart >= :from and o.status <> com.gmart.entity.OrderStatus.CANCELLED
            group by o.deliverySlotStart""")
    List<Object[]> countPerSlot(@Param("store") Integer storeId, @Param("from") java.util.Date from);

    List<OrderDetail> findByStatusIn(java.util.Collection<com.gmart.entity.OrderStatus> statuses);

    java.util.Optional<OrderDetail> findByRazorpayOrderId(String razorpayOrderId);

    long countByUsernameAndStatusNot(String username, com.gmart.entity.OrderStatus status);

    Page<OrderDetail> findByUsernameOrderByOrderDateDesc(String username, Pageable pageable);

    @Query("""
            select o from OrderDetail o
            where (:storeId is null or o.storeId = :storeId)
              and (:status is null or o.status = :status)
              and (:payment is null
                   or (:payment = 'online' and o.trans = 'razorpay' and (o.paymentStatus is null or o.paymentStatus <> 'REFUNDED'))
                   or (:payment = 'cod' and o.trans = 'cod')
                   or (:payment = 'refunded' and o.paymentStatus = 'REFUNDED'))
              and (:q is null or cast(o.orderId as string) like concat('%', :q, '%')
                              or lower(coalesce(o.username, '')) like lower(concat('%', :q, '%'))
                              or lower(coalesce(o.storeName, '')) like lower(concat('%', :q, '%'))
                              or lower(coalesce(o.shippingAddr, '')) like lower(concat('%', :q, '%'))
                              or lower(coalesce(o.itemsSummary, '')) like lower(concat('%', :q, '%'))
                              or lower(coalesce(o.razorpayPaymentId, '')) like lower(concat('%', :q, '%')))
            order by o.orderDate desc, o.orderId desc""")
    Page<OrderDetail> searchPaged(@Param("storeId") Integer storeId,
                                  @Param("status") OrderStatus status,
                                  @Param("payment") String payment,
                                  @Param("q") String q,
                                  Pageable pageable);

    @Query("""
            select o from OrderDetail o
            where (:storeId is null or o.storeId = :storeId)
              and (:username is null or o.username = :username)
              and (:riderUsername is null or o.riderUsername = :riderUsername)
              and (:fromDate is null or o.orderDate >= :fromDate)
              and (:toDate is null or o.orderDate < :toDate)
            order by o.orderDate desc, o.orderId desc""")
    List<OrderDetail> findScopedBetween(@Param("storeId") Integer storeId,
                                        @Param("username") String username,
                                        @Param("riderUsername") String riderUsername,
                                        @Param("fromDate") java.util.Date fromDate,
                                        @Param("toDate") java.util.Date toDate);
}
