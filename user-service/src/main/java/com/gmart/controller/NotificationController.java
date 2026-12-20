package com.gmart.controller;

import com.gmart.dto.ApiResponse;
import com.gmart.entity.UserNotification;
import com.gmart.service.NotificationService;
import com.gmart.web.BusinessException;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
public class NotificationController {

    public record InternalCreateRequest(String recipientUsername, String type, String title, String message, String link) {}

    private final NotificationService notifications;

    public NotificationController(NotificationService notifications) {
        this.notifications = notifications;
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

    /** Service-to-service only (protected by InternalApiFilter + X-Internal-Token). */
    @PostMapping("/internal/notifications")
    public ResponseEntity<ApiResponse<UserNotification>> internalCreate(@RequestBody InternalCreateRequest req) {
        return ResponseEntity.ok(ApiResponse.success("Created",
                notifications.create(req.recipientUsername(), req.type(), req.title(), req.message(), req.link())));
    }
}
