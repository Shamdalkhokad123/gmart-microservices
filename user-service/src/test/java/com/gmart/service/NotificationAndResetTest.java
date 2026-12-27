package com.gmart.service;

import com.gmart.entity.PasswordResetToken;
import com.gmart.entity.User;
import com.gmart.entity.UserNotification;
import com.gmart.repository.PasswordResetTokenRepository;
import com.gmart.repository.UserNotificationRepository;
import com.gmart.repository.UserRepository;
import com.gmart.security.Roles;
import com.gmart.web.BusinessException;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

class NotificationAndResetTest {

    @Test
    void passwordResetHashesTokenEnforcesPolicyAndPreventsReplay() {
        UserRepository users = Mockito.mock(UserRepository.class);
        PasswordResetTokenRepository tokens = Mockito.mock(PasswordResetTokenRepository.class);
        NotificationService notifs = Mockito.mock(NotificationService.class);
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
        PasswordResetService svc = new PasswordResetService(users, tokens, encoder, notifs, Mockito.mock(PasswordResetMailer.class), Mockito.mock(UserLanguage.class), true);

        User u = new User(1L, "alice", "Alice", 9876543210L, "alice@test.com", encoder.encode("oldpass123"), "BLR", Roles.CUSTOMER);
        when(users.findByEmail("alice@test.com")).thenReturn(Optional.of(u));
        when(users.findByUsername("alice")).thenReturn(Optional.of(u));
        when(tokens.findByUsernameAndUsedFalse("alice")).thenReturn(List.of());

        final PasswordResetToken[] stored = new PasswordResetToken[1];
        when(tokens.save(any(PasswordResetToken.class))).thenAnswer(inv -> {
            stored[0] = inv.getArgument(0);
            return stored[0];
        });

        var req = svc.requestReset("alice@test.com");
        assertNotNull(req.debugResetLink());
        String rawToken = req.debugResetLink().substring(req.debugResetLink().indexOf("token=") + 6);
        assertNotEquals(rawToken, stored[0].getTokenHash());
        assertEquals(PasswordResetService.sha256(rawToken), stored[0].getTokenHash());

        when(tokens.findByTokenHash(PasswordResetService.sha256(rawToken))).thenReturn(Optional.of(stored[0]));

        // Too short -> 400
        assertEquals(400, assertThrows(BusinessException.class, () -> svc.resetPassword(rawToken, "short")).getStatus());

        // Valid -> updates password & marks used
        svc.resetPassword(rawToken, "newpass1234");
        assertTrue(stored[0].isUsed());
        assertTrue(encoder.matches("newpass1234", u.getPassWord()));

        // Replay -> 400
        assertEquals(400, assertThrows(BusinessException.class, () -> svc.resetPassword(rawToken, "another1234")).getStatus());
    }

    @Test
    void unknownIdentifierReturnsGenericSuccessWithoutToken() {
        UserRepository users = Mockito.mock(UserRepository.class);
        PasswordResetTokenRepository tokens = Mockito.mock(PasswordResetTokenRepository.class);
        NotificationService notifs = Mockito.mock(NotificationService.class);
        PasswordResetService svc = new PasswordResetService(users, tokens, new BCryptPasswordEncoder(), notifs, Mockito.mock(PasswordResetMailer.class), Mockito.mock(UserLanguage.class), true);

        var res = svc.requestReset("nobody@test.com");
        assertNull(res.debugResetLink());
        assertTrue(res.message().contains("If an account matches"));
    }

    @Test
    void withoutMailEveryIdentifierGetsTheSameUnavailableAnswer() {
        UserRepository users = Mockito.mock(UserRepository.class);
        PasswordResetTokenRepository tokens = Mockito.mock(PasswordResetTokenRepository.class);
        PasswordResetService svc = new PasswordResetService(users, tokens, new BCryptPasswordEncoder(),
                Mockito.mock(NotificationService.class), Mockito.mock(PasswordResetMailer.class), Mockito.mock(UserLanguage.class), false);

        assertEquals(503, assertThrows(BusinessException.class, () -> svc.requestReset("alice")).getStatus());
        Mockito.verifyNoInteractions(users, tokens);
    }

    @Test
    void notificationBlocksOtherUsers() {
        UserNotificationRepository repo = Mockito.mock(UserNotificationRepository.class);
        NotificationService svc = new NotificationService(repo, Mockito.mock(UserRepository.class), Mockito.mock(PushService.class));

        UserNotification n = new UserNotification();
        n.setId(5L);
        n.setRecipientUsername("alice");
        n.setTitle("Order delivered");
        when(repo.findById(5L)).thenReturn(Optional.of(n));

        assertEquals(403, assertThrows(BusinessException.class, () -> svc.markRead("bob", 5L)).getStatus());
        assertEquals(403, assertThrows(BusinessException.class, () -> svc.delete("bob", 5L)).getStatus());
    }
}
