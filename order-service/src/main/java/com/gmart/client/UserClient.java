package com.gmart.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** user-service internal API: who a rider is (name, phone, role, store). */
@Component
public class UserClient {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record UserInfo(String username, String fullName, String mobileNo, String role, Integer storeId) {
    }

    private final InternalClient http;

    public UserClient(@Value("${gmart.services.user-url}") String baseUrl,
                      @Value("${gmart.internal.token}") String token,
                      ObjectMapper objectMapper) {
        this.http = new InternalClient("User service", baseUrl, token, objectMapper);
    }

    public UserInfo get(String username) {
        return http.get("/internal/users/{username}", new ParameterizedTypeReference<UserInfo>() {}, username);
    }

    /** Best-effort in-app notification push (never fails the caller transaction). */
    public void notify(String recipientUsername, String type, String title, String message, String link) {
        if (recipientUsername == null || recipientUsername.isBlank()) return;
        try {
            java.util.Map<String, String> body = new java.util.HashMap<>();
            body.put("recipientUsername", recipientUsername);
            body.put("type", type);
            body.put("title", title);
            body.put("message", message);
            if (link != null) body.put("link", link);
            http.post("/internal/notifications", body, new ParameterizedTypeReference<Object>() {});
        } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger(UserClient.class)
                    .warn("Notification push failed for user '{}': {}", recipientUsername, e.getMessage());
        }
    }

    /** Best-effort email to the customer. Inside a transaction it waits for the commit, so a failed order is never emailed. */
    public void email(OrderEmail email) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    postEmail(email);
                }
            });
        } else {
            postEmail(email);
        }
    }

    private void postEmail(OrderEmail email) {
        try {
            http.post("/internal/order-emails", email, new ParameterizedTypeReference<Object>() {});
        } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger(UserClient.class)
                    .warn("Email {} for order {} failed: {}", email.event(), email.orderId(), e.getMessage());
        }
    }
}
