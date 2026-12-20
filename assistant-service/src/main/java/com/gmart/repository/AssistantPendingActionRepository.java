package com.gmart.repository;

import com.gmart.entity.AssistantPendingAction;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface AssistantPendingActionRepository extends JpaRepository<AssistantPendingAction, Long> {
    Optional<AssistantPendingAction> findByActionTokenAndUsername(String actionToken, String username);
}
