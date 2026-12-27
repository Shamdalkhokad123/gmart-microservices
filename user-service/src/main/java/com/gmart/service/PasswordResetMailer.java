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
    public void sendAfterCommit(String lang, String username, String email, String resetPath, long validMinutes) {
        String link = mailer.link(resetPath);
        String minutes = Phrases.fill(lang, "{n} minutes", validMinutes);
        String intro = "Hi {a}, we received a request to reset the password for your GMart account. Choose a new one here:";
        String expiry = "Works once and expires in {a}.";
        String notYou = Phrases.fill(lang, "Didn't ask for this?");
        String ignore = Phrases.fill(lang, "You can ignore this email and your password stays the same. Never share this link with anyone.");
        mailer.sendAfterCommit(new Mailer.Mail(lang, "Password reset email", username, email,
                Phrases.fill(lang, "Reset your GMart password"),
                Phrases.fill(lang, "Choose a new password. This link expires in {n} minutes.", validMinutes),
                "password-reset.html",
                Map.of("headline", Phrases.fill(lang, "Reset your password"),
                        "introHtml", Phrases.fill(lang, intro, "<strong style=\"color:#0f172a;\">" + Mailer.escape(username) + "</strong>"),
                        "button", Phrases.fill(lang, "Choose a new password"),
                        "expiryHtml", Phrases.fill(lang, expiry, "<strong style=\"color:#334155;\">" + minutes + "</strong>"),
                        "notYou", notYou,
                        "ignore", ignore,
                        "copyLink", Phrases.fill(lang, "Button not working? Copy this link into your browser:"),
                        "link", link),
                String.join("\n\n", Phrases.fill(lang, intro, username), link,
                        Phrases.fill(lang, expiry, minutes) + "\n" + notYou + " " + ignore, "GMart\n")));
    }
}
