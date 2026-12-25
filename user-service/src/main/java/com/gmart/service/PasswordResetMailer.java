package com.gmart.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.Executor;

/**
 * Emails password reset links. The link works like a password until it is used or expires,
 * so neither the link nor its token may ever be logged.
 */
@Service
public class PasswordResetMailer {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetMailer.class);

    private final JavaMailSender mailSender;
    private final Executor executor;
    private final String from;
    private final String siteUrl;
    private final boolean configured;

    public PasswordResetMailer(
            JavaMailSender mailSender,
            @Qualifier("mailExecutor") Executor executor,
            @Value("${spring.mail.host:}") String host,
            @Value("${gmart.mail.from:}") String from,
            @Value("${gmart.site-url:}") String siteUrl) {
        this.mailSender = mailSender;
        this.executor = executor;
        this.from = from.trim();
        // Always from configuration, never from request headers: a forged Host header
        // could otherwise point the emailed link at someone else's site.
        this.siteUrl = siteUrl.trim().replaceAll("/+$", "");
        this.configured = !host.isBlank() && !this.from.isEmpty() && !this.siteUrl.isEmpty();
        if (!configured) {
            log.warn("Password reset emails are OFF: set SMTP_HOST, MAIL_FROM and SITE_URL to turn them on");
        }
    }

    public boolean isConfigured() {
        return configured;
    }

    /** Sends in the background once the current transaction has committed (the token must exist first). */
    public void sendAfterCommit(String username, String email, String resetPath, long validMinutes) {
        if (!configured) return;
        if (email == null || email.isBlank()) {
            log.warn("No password reset email for user '{}': the account has no email address", username);
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    enqueue(username, email, resetPath, validMinutes);
                }
            });
        } else {
            enqueue(username, email, resetPath, validMinutes);
        }
    }

    private void enqueue(String username, String email, String resetPath, long validMinutes) {
        try {
            executor.execute(() -> send(username, email, resetPath, validMinutes));
        } catch (RuntimeException e) {
            log.error("Could not queue the password reset email for user '{}': {}", username, e.getMessage());
        }
    }

    private void send(String username, String email, String resetPath, long validMinutes) {
        SimpleMailMessage mail = new SimpleMailMessage();
        mail.setFrom(from);
        mail.setTo(email);
        mail.setSubject("Reset your GMart password");
        mail.setText("""
                Hello,

                We received a request to reset the password of your GMart account "%s".
                Open this link to choose a new password:

                %s

                The link works once and expires in %d minutes.
                If you didn't ask for this, ignore this email. Your password stays the same.

                GMart
                """.formatted(username, siteUrl + resetPath, validMinutes));
        try {
            mailSender.send(mail);
            log.info("Password reset email sent for user '{}'", username);
        } catch (RuntimeException e) {
            log.error("Password reset email FAILED for user '{}': {}", username, e.getMessage());
        }
    }
}
