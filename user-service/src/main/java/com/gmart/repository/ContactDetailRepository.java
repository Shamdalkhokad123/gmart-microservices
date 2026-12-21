package com.gmart.repository;

import com.gmart.entity.ContactDetail;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ContactDetailRepository extends JpaRepository<ContactDetail, Integer> {
    List<ContactDetail> findAllByOrderByCreatedAtDesc();

    @Query("""
            select c from ContactDetail c
            where (:q is null or lower(coalesce(c.custName, '')) like lower(concat('%', :q, '%'))
                            or lower(coalesce(c.custEmail, '')) like lower(concat('%', :q, '%'))
                            or lower(coalesce(c.custMessage, '')) like lower(concat('%', :q, '%')))
            order by c.createdAt desc, c.custId desc""")
    Page<ContactDetail> searchPaged(@Param("q") String q, Pageable pageable);
}
