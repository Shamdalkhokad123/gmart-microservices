package com.gmart.entity;

import jakarta.persistence.*;

import java.util.Date;

@Entity
@Table(name = "assistant_pending_actions")
public class AssistantPendingAction {

    public enum Status { PENDING, EXECUTED, CANCELLED, FAILED, EXPIRED }
    public enum Tone { PRIMARY, WARNING, DANGER }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "action_token", nullable = false, unique = true, length = 64)
    private String actionToken;

    @Column(nullable = false)
    private String username;

    @Column(nullable = false, length = 40)
    private String role;

    @Column(name = "store_id")
    private Integer storeId;

    @Column(name = "conversation_id")
    private Long conversationId;

    @Column(name = "action_type", nullable = false, length = 40)
    private String actionType;

    @Column(nullable = false, length = 160)
    private String title;

    @Column(nullable = false, length = 500)
    private String summary;

    @Column(name = "target_label", length = 160)
    private String targetLabel;

    @Column(name = "payload_json", nullable = false, columnDefinition = "TEXT")
    private String payloadJson;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Tone tone = Tone.WARNING;

    @Column(name = "result_message", length = 500)
    private String resultMessage;

    @Temporal(TemporalType.TIMESTAMP)
    @Column(name = "expires_at", nullable = false)
    private Date expiresAt;

    @Temporal(TemporalType.TIMESTAMP)
    @Column(name = "created_at", nullable = false)
    private Date createdAt;

    @Temporal(TemporalType.TIMESTAMP)
    @Column(name = "executed_at")
    private Date executedAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) createdAt = new Date();
    }

    public Long getId() { return id; }
    public String getActionToken() { return actionToken; }
    public void setActionToken(String actionToken) { this.actionToken = actionToken; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public Integer getStoreId() { return storeId; }
    public void setStoreId(Integer storeId) { this.storeId = storeId; }
    public Long getConversationId() { return conversationId; }
    public void setConversationId(Long conversationId) { this.conversationId = conversationId; }
    public String getActionType() { return actionType; }
    public void setActionType(String actionType) { this.actionType = actionType; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
    public String getTargetLabel() { return targetLabel; }
    public void setTargetLabel(String targetLabel) { this.targetLabel = targetLabel; }
    public String getPayloadJson() { return payloadJson; }
    public void setPayloadJson(String payloadJson) { this.payloadJson = payloadJson; }
    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }
    public Tone getTone() { return tone; }
    public void setTone(Tone tone) { this.tone = tone; }
    public String getResultMessage() { return resultMessage; }
    public void setResultMessage(String resultMessage) { this.resultMessage = resultMessage; }
    public Date getExpiresAt() { return expiresAt; }
    public void setExpiresAt(Date expiresAt) { this.expiresAt = expiresAt; }
    public Date getCreatedAt() { return createdAt; }
    public Date getExecutedAt() { return executedAt; }
    public void setExecutedAt(Date executedAt) { this.executedAt = executedAt; }
}
