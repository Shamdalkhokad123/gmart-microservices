package com.gmart.repository;

import com.gmart.entity.SlotHold;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Date;
import java.util.List;

@Repository
public interface SlotHoldRepository extends JpaRepository<SlotHold, String> {

    List<SlotHold> findByStoreIdAndExpiresAtAfter(Integer storeId, Date now);
}
