package com.gmart.repository;

import com.gmart.entity.ItemChange;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ItemChangeRepository extends JpaRepository<ItemChange, Long> {

    List<ItemChange> findByOrderIdOrderByIdAsc(Integer orderId);

    Optional<ItemChange> findByRequestId(String requestId);
}
