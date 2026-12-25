package com.gmart.repository;

import com.gmart.entity.CatalogStore;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CatalogStoreRepository extends JpaRepository<CatalogStore, Integer> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from CatalogStore s where s.id = :id")
    Optional<CatalogStore> lockById(@Param("id") Integer id);
}
