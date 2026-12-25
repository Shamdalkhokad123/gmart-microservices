package com.gmart.service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.util.HtmlUtils;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.UnsupportedEncodingException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executor;

/**
 * Emails password reset links. The link works like a password until it is used or expires,
 * so neither the link nor its token may ever be logged.
 */
@Service
public class PasswordResetMailer {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetMailer.class);

    private static final ClassPathResource LOGO = new ClassPathResource("mail/gmart-icon.png");

    private final String template = loadTemplate();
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
        String link = siteUrl + resetPath;
        try {
            MimeMessage mail = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mail, true, "UTF-8");
            helper.setFrom(from, "GMart");
            helper.setTo(email);
            helper.setSubject("Reset your GMart password");
            helper.setText(plainText(username, link, validMinutes), html(username, link, validMinutes));
            helper.addInline("logo", LOGO, "image/png"); // after setText, or some mail apps don't show it
            mailSender.send(mail);
            log.info("Password reset email sent for user '{}'", username);
        } catch (MessagingException | UnsupportedEncodingException | RuntimeException e) {
            log.error("Password reset email FAILED for user '{}': {}", username, e.getMessage());
        }
    }

    /** Shown by apps that don't display HTML; also keeps spam filters happy. */
    private static String plainText(String username, String link, long validMinutes) {
        return """
                Hi %s,

                We received a request to reset the password for your GMart account.
                Open this link to choose a new password:

                %s

                The link works once and expires in %d minutes.
                If you didn't ask for this, ignore this email. Your password stays the same.

                GMart
                """.formatted(username, link, validMinutes);
    }

    private String html(String username, String link, long validMinutes) {
        // The username is chosen by the customer: escape it, and insert it last so it can't contain a placeholder
        return template
                .replace("{{link}}", HtmlUtils.htmlEscape(link))
                .replace("{{minutes}}", String.valueOf(validMinutes))
                .replace("{{support}}", HtmlUtils.htmlEscape(from))
                .replace("{{username}}", HtmlUtils.htmlEscape(username));
    }

    private static String loadTemplate() {
        try {
            return new ClassPathResource("mail/password-reset.html").getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
