package com.gmart.service;

import com.gmart.entity.PasswordResetToken;
import com.gmart.entity.User;
import com.gmart.repository.PasswordResetTokenRepository;
import com.gmart.repository.UserRepository;
import com.gmart.security.Roles;
import com.gmart.web.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Date;
import java.util.HexFormat;
import java.util.Optional;

@Service
public class PasswordResetService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);
    private static final long TTL_MS = 15L * 60_000L; // 15 minutes
    private static final SecureRandom RANDOM = new SecureRandom();

    public record RequestResult(String message, String debugResetLink) {}

    private final UserRepository users;
    private final PasswordResetTokenRepository tokens;
    private final PasswordEncoder passwordEncoder;
    private final NotificationService notifications;
    private final boolean exposeResetLink;

    public PasswordResetService(
            UserRepository users,
            PasswordResetTokenRepository tokens,
            PasswordEncoder passwordEncoder,
            NotificationService notifications,
            @Value("${gmart.auth.expose-reset-link:false}") boolean exposeResetLink) {
        this.users = users;
        this.tokens = tokens;
        this.passwordEncoder = passwordEncoder;
        this.notifications = notifications;
        this.exposeResetLink = exposeResetLink;
    }

    /**
     * Always returns a generic success message so callers cannot probe whether an account exists.
     * Raw tokens are NEVER stored in the DB — only their SHA-256 hash.
     */
    @Transactional
    public RequestResult requestReset(String identifier) {
        String genericMsg = "If an account matches that email or username, a password reset link has been generated (valid for 15 minutes).";
        if (identifier == null || identifier.isBlank()) {
            throw new BusinessException("Please enter your email or username", 400);
        }
        String key = identifier.trim();
        Optional<User> opt = users.findByEmail(key);
        if (opt.isEmpty()) opt = users.findByUsername(key);
        if (opt.isEmpty()) {
            return new RequestResult(genericMsg, null);
        }

        User user = opt.get();
        // Invalidate previous unused tokens for this user
        for (PasswordResetToken old : tokens.findByUsernameAndUsedFalse(user.getUsername())) {
            old.setUsed(true);
            tokens.save(old);
        }

        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);

        PasswordResetToken prt = new PasswordResetToken();
        prt.setUsername(user.getUsername());
        prt.setEmail(user.getEmail());
        prt.setTokenHash(sha256(rawToken));
        prt.setCreatedAt(new Date());
        prt.setExpiresAt(new Date(System.currentTimeMillis() + TTL_MS));
        prt.setUsed(false);
        tokens.save(prt);

        String link = "/reset-password?token=" + rawToken;
        // Logged for local/Docker testing until SMTP/SES email provider is connected
        log.warn("[PASSWORD_RESET] user='{}' email='{}' resetPath='{}' (expires in 15 min)", user.getUsername(), user.getEmail(), link);

        return new RequestResult(genericMsg, exposeResetLink ? link : null);
    }

    @Transactional
    public void resetPassword(String rawToken, String newPassword) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new BusinessException("Reset token is missing or invalid", 400);
        }
        String hash = sha256(rawToken.trim());
        PasswordResetToken prt = tokens.findByTokenHash(hash)
                .orElseThrow(() -> new BusinessException("Invalid or expired password reset link", 400));

        if (prt.isUsed() || prt.getExpiresAt().before(new Date())) {
            throw new BusinessException("This password reset link has expired or was already used", 400);
        }

        User user = users.findByUsername(prt.getUsername())
                .orElseThrow(() -> new BusinessException("Account not found", 404));

        int min = Roles.ELEVATED.contains(user.getRole()) ? AuthService.ELEVATED_PASSWORD_MIN : AuthService.PASSWORD_MIN;
        if (newPassword == null || newPassword.length() < min) {
            throw new BusinessException("New password must be at least " + min + " characters", 400);
        }

        user.setPassWord(passwordEncoder.encode(newPassword));
        users.save(user);

        prt.setUsed(true);
        tokens.save(prt);

        notifications.create(user.getUsername(), "ACCOUNT",
                "Password changed",
                "Your GMart password was reset successfully. If this wasn't you, contact support immediately.",
                "/account/password");
    }

    public static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
