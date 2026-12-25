package com.gmart.service;

import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * Emails password reset links. The link works like a password until it is used or expires,
 * so neither the link nor its token may ever be logged.
 */
@Service
public class PasswordResetMailer {

    private final Mailer mailer;

    public PasswordResetMailer(Mailer mailer) {
        this.mailer = mailer;
    }

    public boolean isConfigured() {
        return mailer.isConfigured();
    }

    /** Sends in the background once the current transaction has committed (the token must exist first). */
    public void sendAfterCommit(String username, String email, String resetPath, long validMinutes) {
        String link = mailer.link(resetPath);
        String minutes = String.valueOf(validMinutes);
        mailer.sendAfterCommit(new Mailer.Mail("Password reset email", username, email,
                "Reset your GMart password",
                "Choose a new password. This link expires in " + minutes + " minutes.",
                "password-reset.html",
                Map.of("username", username, "link", link, "minutes", minutes),
                """
                Hi %s,

                We received a request to reset the password for your GMart account.
                Open this link to choose a new password:

                %s

                The link works once and expires in %s minutes.
                If you didn't ask for this, ignore this email. Your password stays the same.

                GMart
                """.formatted(username, link, minutes)));
    }
}
