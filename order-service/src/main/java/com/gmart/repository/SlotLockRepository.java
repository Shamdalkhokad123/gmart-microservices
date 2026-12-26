package com.gmart.repository;

import com.gmart.entity.SlotLock;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface SlotLockRepository extends JpaRepository<SlotLock, Integer> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from SlotLock l where l.storeId = :store")
    Optional<SlotLock> lock(@Param("store") Integer storeId);
}
