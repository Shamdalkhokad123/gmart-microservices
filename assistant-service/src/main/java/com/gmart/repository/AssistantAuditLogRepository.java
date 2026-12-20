package com.gmart.repository;

import com.gmart.entity.AssistantAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AssistantAuditLogRepository extends JpaRepository<AssistantAuditLog, Long> {
}
