package com.gmart.repository;

import com.gmart.entity.Store;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface StoreRepository extends JpaRepository<Store, Integer> {

    List<Store> findByStatusOrderByNameAsc(Store.Status status);

    List<Store> findByStatusOrderByCreatedAtDesc(Store.Status status);

    List<Store> findAllByOrderByCreatedAtDesc();

    List<Store> findByOwnerUsernameOrderByCreatedAtDesc(String ownerUsername);

    boolean existsByOwnerUsernameAndStatusIn(String ownerUsername, Collection<Store.Status> statuses);

    @Query("""
            select s from Store s
            where (:status is null or s.status = :status)
              and (:q is null or lower(s.name) like lower(concat('%', :q, '%'))
                              or lower(coalesce(s.ownerUsername, '')) like lower(concat('%', :q, '%'))
                              or lower(coalesce(s.city, '')) like lower(concat('%', :q, '%'))
                              or lower(coalesce(s.pincode, '')) like lower(concat('%', :q, '%'))
                              or lower(coalesce(s.legalName, '')) like lower(concat('%', :q, '%')))
            order by s.createdAt desc, s.id desc""")
    Page<Store> searchPaged(@Param("status") Store.Status status, @Param("q") String q, Pageable pageable);
}
