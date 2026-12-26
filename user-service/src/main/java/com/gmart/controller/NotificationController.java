package com.gmart.controller;

import com.gmart.dto.ApiResponse;
import com.gmart.entity.UserNotification;
import com.gmart.service.NotificationService;
import com.gmart.service.PushService;
import com.gmart.web.BusinessException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
public class NotificationController {

    public record InternalCreateRequest(String recipientUsername, String type, String title, String message, String link, boolean alert) {}

    public record InternalStoreRequest(Integer storeId, String type, String title, String message, String link) {}

    /** A browser's push subscription. {@code confirm}: send a first alert, so the user sees that it works. */
    public record PushRequest(String endpoint, String p256dh, String auth, boolean confirm) {}

    private final NotificationService notifications;
    private final PushService push;

    public NotificationController(NotificationService notifications, PushService push) {
        this.notifications = notifications;
        this.push = push;
    }

    @GetMapping("/notifications/my")
    public ResponseEntity<ApiResponse<NotificationService.FeedResponse>> my(Authentication auth) {
        return ResponseEntity.ok(ApiResponse.success("Notifications", notifications.myFeed(auth.getName())));
    }

    @PostMapping("/notifications/{id}/read")
    public ResponseEntity<ApiResponse<UserNotification>> markRead(Authentication auth, @PathVariable Long id) {
        try {
            return ResponseEntity.ok(ApiResponse.success("Marked read", notifications.markRead(auth.getName(), id)));
        } catch (BusinessException e) {
            return ResponseEntity.status(e.getStatus()).body(ApiResponse.error(e.getMessage()));
        }
    }

    @PostMapping("/notifications/read-all")
    public ResponseEntity<ApiResponse<Map<String, Integer>>> markAllRead(Authentication auth) {
        int count = notifications.markAllRead(auth.getName());
        return ResponseEntity.ok(ApiResponse.success("All caught up", Map.of("marked", count)));
    }

    @DeleteMapping("/notifications/{id}")
    public ResponseEntity<ApiResponse<Void>> delete(Authentication auth, @PathVariable Long id) {
        try {
            notifications.delete(auth.getName(), id);
            return ResponseEntity.ok(ApiResponse.success("Notification removed"));
        } catch (BusinessException e) {
            return ResponseEntity.status(e.getStatus()).body(ApiResponse.error(e.getMessage()));
        }
    }

    /** The key browsers need to subscribe; no key while alerts are off. */
    @GetMapping("/notifications/push/key")
    public ResponseEntity<ApiResponse<String>> pushKey() {
        return ResponseEntity.ok(ApiResponse.success("Alerts", push.publicKey()));
    }

    @PostMapping("/notifications/push")
    public ResponseEntity<ApiResponse<Void>> pushOn(Authentication auth, @RequestBody PushRequest req) {
        try {
            push.subscribe(auth.getName(), req.endpoint(), req.p256dh(), req.auth(), req.confirm());
            return ResponseEntity.ok(ApiResponse.success("Alerts are on"));
        } catch (BusinessException e) {
            return ResponseEntity.status(e.getStatus()).body(ApiResponse.error(e.getMessage()));
        }
    }

    @PostMapping("/notifications/push/off")
    public ResponseEntity<ApiResponse<Void>> pushOff(Authentication auth, @RequestBody PushRequest req) {
        push.unsubscribe(auth.getName(), req.endpoint());
        return ResponseEntity.ok(ApiResponse.success("Alerts are off"));
    }

    /** Service-to-service only (protected by InternalApiFilter + X-Internal-Token). */
    @PostMapping("/internal/notifications")
    public ResponseEntity<ApiResponse<UserNotification>> internalCreate(@RequestBody InternalCreateRequest req) {
        return ResponseEntity.ok(ApiResponse.success("Created",
                notifications.create(req.recipientUsername(), req.type(), req.title(), req.message(), req.link(), req.alert())));
    }

    /** Service-to-service only: tells everyone who works on a store's orders. */
    @PostMapping("/internal/notifications/store")
    public ResponseEntity<ApiResponse<Integer>> internalCreateForStore(@RequestBody InternalStoreRequest req) {
        return ResponseEntity.ok(ApiResponse.success("Created",
                notifications.createForStore(req.storeId(), req.type(), req.title(), req.message(), req.link())));
    }
}
