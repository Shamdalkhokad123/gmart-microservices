package com.gmart.repository;

import com.gmart.entity.PushSubscription;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

public interface PushSubscriptionRepository extends JpaRepository<PushSubscription, Long> {
    Optional<PushSubscription> findByEndpointHash(String endpointHash);
    List<PushSubscription> findByUsernameOrderByIdDesc(String username);

    @Transactional
    void deleteByUsername(String username);

    @Transactional
    void deleteByUsernameAndEndpointHash(String username, String endpointHash);

    @Transactional
    void deleteByEndpointHash(String endpointHash);
}
