package com.gmart.repository;

import com.gmart.entity.AssistantConversation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AssistantConversationRepository extends JpaRepository<AssistantConversation, Long> {
    List<AssistantConversation> findTop30ByUsernameOrderByUpdatedAtDesc(String username);
    Optional<AssistantConversation> findByIdAndUsername(Long id, String username);
}
