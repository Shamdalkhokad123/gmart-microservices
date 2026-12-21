package com.gmart.repository;

import com.gmart.entity.OrderComplaint;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface OrderComplaintRepository extends JpaRepository<OrderComplaint, Long> {
    List<OrderComplaint> findByUsernameOrderByCreatedAtDesc(String username);
    List<OrderComplaint> findByOrderIdOrderByCreatedAtDesc(Integer orderId);
    List<OrderComplaint> findAllByOrderByCreatedAtDesc();
    List<OrderComplaint> findByStatusOrderByCreatedAtDesc(OrderComplaint.Status status);
    List<OrderComplaint> findByStoreIdOrderByCreatedAtDesc(Integer storeId);
    List<OrderComplaint> findByStoreIdAndStatusOrderByCreatedAtDesc(Integer storeId, OrderComplaint.Status status);

    @Query("""
            select c from OrderComplaint c
            where (:storeId is null or c.storeId = :storeId)
              and (:status is null or c.status = :status)
              and (:q is null or cast(c.orderId as string) like concat('%', :q, '%')
                              or lower(coalesce(c.username, '')) like lower(concat('%', :q, '%'))
                              or lower(coalesce(c.subject, '')) like lower(concat('%', :q, '%'))
                              or lower(coalesce(c.description, '')) like lower(concat('%', :q, '%'))
                              or lower(coalesce(c.storeName, '')) like lower(concat('%', :q, '%')))
            order by c.createdAt desc, c.id desc""")
    Page<OrderComplaint> searchPaged(@Param("storeId") Integer storeId,
                                     @Param("status") OrderComplaint.Status status,
                                     @Param("q") String q,
                                     Pageable pageable);

    @Query("select c.status, count(c) from OrderComplaint c where (:storeId is null or c.storeId = :storeId) group by c.status")
    List<Object[]> countByStatus(@Param("storeId") Integer storeId);

    @Query("select c.category, count(c) from OrderComplaint c where (:storeId is null or c.storeId = :storeId) group by c.category")
    List<Object[]> countByCategory(@Param("storeId") Integer storeId);
}
