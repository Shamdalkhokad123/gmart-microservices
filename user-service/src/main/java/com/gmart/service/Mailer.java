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
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Sends GMart's emails in the background, in the shared design (mail/layout.html), with a plain text version.
 * Subjects and bodies are never logged: a password reset email contains a secret link.
 */
@Service
public class Mailer {

    /**
     * @param lang       language of the texts, for the frame around the card
     * @param label      what to call this email in the logs, e.g. "Password reset email"
     * @param preview    line shown next to the subject in the inbox
     * @param template   file in resources/mail with the content of the card
     */
    public record Mail(String lang, String label, String username, String to, String subject, String preview,
                       String template, Map<String, String> values, String plainText) {
    }

    private static final Logger log = LoggerFactory.getLogger(Mailer.class);
    private static final ClassPathResource LOGO = new ClassPathResource("mail/gmart-icon.png");
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{(\\w+)}}");

    private final Map<String, String> templates = new ConcurrentHashMap<>();
    private final JavaMailSender mailSender;
    private final Executor executor;
    private final String from;
    private final String siteUrl;
    private final boolean configured;

    public Mailer(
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
            log.warn("Emails are OFF: set SMTP_HOST, MAIL_FROM and SITE_URL to turn them on");
        }
    }

    public boolean isConfigured() {
        return configured;
    }

    /** Absolute link to a page of the site. */
    public String link(String path) {
        return siteUrl + path;
    }

    /** Queues the email; inside a transaction, only once it has committed. */
    public void sendAfterCommit(Mail mail) {
        if (!configured) return;
        if (mail.to() == null || mail.to().isBlank()) {
            log.warn("No {} for user '{}': the account has no email address", mail.label(), mail.username());
            return;
        }
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    enqueue(mail);
                }
            });
        } else {
            enqueue(mail);
        }
    }

    private void enqueue(Mail mail) {
        try {
            executor.execute(() -> send(mail));
        } catch (RuntimeException e) {
            log.error("{} for user '{}' could not be queued: {}", mail.label(), mail.username(), e.getMessage());
        }
    }

    private void send(Mail mail) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(from, "GMart");
            helper.setTo(mail.to());
            helper.setSubject(mail.subject());
            helper.setText(mail.plainText(), html(mail));
            helper.addInline("logo", LOGO, "image/png"); // after setText, or some mail apps don't show it
            mailSender.send(message);
            log.info("{} sent for user '{}'", mail.label(), mail.username());
        } catch (MessagingException | UnsupportedEncodingException | RuntimeException e) {
            log.error("{} FAILED for user '{}': {}", mail.label(), mail.username(), e.getMessage());
        }
    }

    private String html(Mail mail) {
        Map<String, String> outer = new HashMap<>();
        outer.put("subject", mail.subject());
        outer.put("preview", mail.preview());
        outer.put("lang", mail.lang());
        String support = escape(from);
        outer.put("helpHtml", Phrases.fill(mail.lang(), "Need help? Write to {a}",
                "<a href=\"mailto:" + support + "\" style=\"color:#0b8048;\">" + support + "</a>"));
        outer.put("bodyHtml", fill(template(mail.template()), mail.values()));
        return fill(template("layout.html"), outer);
    }

    /**
     * Fills in {{name}} placeholders in one pass, so a value can't smuggle in another placeholder. Values are
     * HTML-escaped, except names ending in "Html": those are ready-made HTML and must escape their own parts.
     */
    static String fill(String template, Map<String, String> values) {
        Matcher m = PLACEHOLDER.matcher(template);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String name = m.group(1);
            String value = values.get(name);
            if (value == null) {
                throw new IllegalStateException("Email template value missing: " + name);
            }
            m.appendReplacement(out, Matcher.quoteReplacement(name.endsWith("Html") ? value : escape(value)));
        }
        return m.appendTail(out).toString();
    }

    static String escape(String value) {
        return HtmlUtils.htmlEscape(value, "UTF-8");
    }

    private String template(String name) {
        return templates.computeIfAbsent(name, n -> {
            try {
                return new ClassPathResource("mail/" + n).getContentAsString(StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }
}
