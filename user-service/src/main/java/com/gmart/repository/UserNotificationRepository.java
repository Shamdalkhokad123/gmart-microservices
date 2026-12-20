package com.gmart.repository;

import com.gmart.entity.UserNotification;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface UserNotificationRepository extends JpaRepository<UserNotification, Long> {
    List<UserNotification> findTop30ByRecipientUsernameOrderByCreatedAtDesc(String recipientUsername);
    List<UserNotification> findByRecipientUsernameAndReadFalse(String recipientUsername);
    long countByRecipientUsernameAndReadFalse(String recipientUsername);
}
