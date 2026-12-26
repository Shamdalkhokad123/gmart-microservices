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

    /** Best effort: in the user's bell, and as an alert on their phone or computer if they turned that on. */
    public void notify(String recipientUsername, String type, String title, String message, String link) {
        notify(recipientUsername, type, title, message, link, true);
    }

    /** Best effort: only in the user's bell, for news that isn't worth an alert. */
    public void notifyQuietly(String recipientUsername, String type, String title, String message, String link) {
        notify(recipientUsername, type, title, message, link, false);
    }

    private void notify(String recipientUsername, String type, String title, String message, String link, boolean alert) {
        if (recipientUsername == null || recipientUsername.isBlank()) return;
        java.util.Map<String, Object> body = message(type, title, message, link);
        body.put("recipientUsername", recipientUsername);
        body.put("alert", alert);
        send("/internal/notifications", body, "Notification for user '" + recipientUsername + "'");
    }

    /** Best effort: bell and alert for the store's owner and staff. */
    public void notifyStore(Integer storeId, String title, String message) {
        if (storeId == null) return;
        java.util.Map<String, Object> body = message("ORDER", title, message, "/store/orders");
        body.put("storeId", storeId);
        send("/internal/notifications/store", body, "Notification for store " + storeId);
    }

    private static java.util.Map<String, Object> message(String type, String title, String message, String link) {
        java.util.Map<String, Object> body = new java.util.HashMap<>();
        body.put("type", type);
        body.put("title", title);
        body.put("message", message);
        body.put("link", link);
        return body;
    }

    /** Best-effort email to the customer. */
    public void email(OrderEmail email) {
        send("/internal/order-emails", email, "Email " + email.event() + " for order " + email.orderId());
    }

    /** Never fails the caller. Inside a transaction it waits for the commit, so nobody hears about an order that failed. */
    private void send(String path, Object body, String what) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    post(path, body, what);
                }
            });
        } else {
            post(path, body, what);
        }
    }

    private void post(String path, Object body, String what) {
        try {
            http.post(path, body, new ParameterizedTypeReference<Object>() {});
        } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger(UserClient.class).warn("{} failed: {}", what, e.getMessage());
        }
    }
}
