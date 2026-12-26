package com.gmart.service;

import com.gmart.entity.UserNotification;
import com.gmart.entity.User;
import com.gmart.repository.UserNotificationRepository;
import com.gmart.repository.UserRepository;
import com.gmart.security.Roles;
import com.gmart.web.BusinessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.List;

@Service
public class NotificationService {

    public record FeedResponse(long unreadCount, List<UserNotification> items) {}

    private final UserNotificationRepository notifications;
    private final UserRepository users;
    private final PushService push;

    public NotificationService(UserNotificationRepository notifications, UserRepository users, PushService push) {
        this.notifications = notifications;
        this.users = users;
        this.push = push;
    }

    public FeedResponse myFeed(String username) {
        long unread = notifications.countByRecipientUsernameAndReadFalse(username);
        List<UserNotification> items = notifications.findTop30ByRecipientUsernameOrderByCreatedAtDesc(username);
        return new FeedResponse(unread, items);
    }

    /** In the bell and, with {@code alert}, on the user's phone or computer too (if they turned that on). */
    @Transactional
    public UserNotification create(String recipientUsername, String type, String title, String message, String link, boolean alert) {
        UserNotification n = create(recipientUsername, type, title, message, link);
        if (alert) push.send(n.getRecipientUsername(), n.getTitle(), n.getMessage(), n.getLink());
        return n;
    }

    /** Tells a store's owner and staff (not its riders). Returns how many people that is. */
    @Transactional
    public int createForStore(Integer storeId, String type, String title, String message, String link) {
        if (storeId == null) {
            throw new BusinessException("Store is required", 400);
        }
        List<User> team = users.findByStoreIdOrderByRoleDescUsernameAsc(storeId).stream()
                .filter(u -> !u.isDeleted() && (Roles.STORE_OWNER.equals(u.getRole()) || Roles.STAFF.equals(u.getRole()))).toList();
        team.forEach(u -> create(u.getUsername(), type, title, message, link, true));
        return team.size();
    }

    @Transactional
    public UserNotification create(String recipientUsername, String type, String title, String message, String link) {
        if (recipientUsername == null || recipientUsername.isBlank()) {
            throw new BusinessException("Recipient username is required", 400);
        }
        UserNotification n = new UserNotification();
        n.setRecipientUsername(recipientUsername.trim());
        n.setType(trimTo(type == null || type.isBlank() ? "SYSTEM" : type.toUpperCase(), 40));
        n.setTitle(trimTo(title == null ? "Notification" : title, 160));
        n.setMessage(trimTo(message == null ? "" : message, 600));
        n.setLink(safeLink(link));
        n.setRead(false);
        n.setCreatedAt(new Date());
        return notifications.save(n);
    }

    @Transactional
    public UserNotification markRead(String username, Long id) {
        UserNotification n = notifications.findById(id)
                .orElseThrow(() -> new BusinessException("Notification not found", 404));
        if (!username.equals(n.getRecipientUsername())) {
            throw new BusinessException("Not allowed", 403);
        }
        n.setRead(true);
        return notifications.save(n);
    }

    @Transactional
    public int markAllRead(String username) {
        List<UserNotification> unread = notifications.findByRecipientUsernameAndReadFalse(username);
        for (UserNotification n : unread) {
            n.setRead(true);
        }
        if (!unread.isEmpty()) {
            notifications.saveAll(unread);
        }
        return unread.size();
    }

    @Transactional
    public void delete(String username, Long id) {
        UserNotification n = notifications.findById(id)
                .orElseThrow(() -> new BusinessException("Notification not found", 404));
        if (!username.equals(n.getRecipientUsername())) {
            throw new BusinessException("Not allowed", 403);
        }
        notifications.delete(n);
    }

    private String trimTo(String s, int max) {
        String t = s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private String safeLink(String link) {
        if (link == null || link.isBlank()) return null;
        String t = link.trim();
        // Only allow internal relative routes
        if (t.startsWith("/") && !t.startsWith("//")) {
            return t.length() > 255 ? t.substring(0, 255) : t;
        }
        return null;
    }
}
