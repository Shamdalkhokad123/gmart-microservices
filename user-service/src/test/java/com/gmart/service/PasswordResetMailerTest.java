package com.gmart.service;

import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(OutputCaptureExtension.class)
public class PasswordResetMailerTest {

    private static final String PATH = "/reset-password#token=secret-token";
    private final JavaMailSender sender = Mockito.mock(JavaMailSender.class);

    private PasswordResetMailer mailer(String host, String from, String siteUrl) {
        return new PasswordResetMailer(new Mailer(sender, Runnable::run, host, from, siteUrl));
    }

    @BeforeEach
    void newMessage() {
        when(sender.createMimeMessage()).thenReturn(new MimeMessage((Session) null));
    }

    private MimeMessage sentMail() throws Exception {
        ArgumentCaptor<MimeMessage> mail = ArgumentCaptor.forClass(MimeMessage.class);
        verify(sender).send(mail.capture());
        mail.getValue().saveChanges();
        return mail.getValue();
    }

    /** Content of the first part of that type, searched through nested multiparts. */
    public static String part(Part p, String type) throws Exception {
        if (p.isMimeType(type)) return String.valueOf(p.getContent());
        if (p.getContent() instanceof Multipart m) {
            for (int i = 0; i < m.getCount(); i++) {
                String found = part(m.getBodyPart(i), type);
                if (found != null) return found;
            }
        }
        return null;
    }

    @Test
    void usernameCannotInjectHtml() throws Exception {
        mailer("smtp.test", "no-reply@gmart.test", "https://gmart.test")
                .sendAfterCommit("en", "<img src=x>{{link}}", "alice@test.com", PATH, 15);
        assertThat(part(sentMail(), "text/html")).contains("&lt;img src=x&gt;{{link}}").doesNotContain("<img src=x>");
    }

    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void emailsAnAbsoluteLinkAndNeverLogsTheToken(CapturedOutput output) throws Exception {
        mailer("smtp.test", "no-reply@gmart.test", "https://gmart.test/").sendAfterCommit("en", "alice", "alice@test.com", PATH, 15);

        MimeMessage mail = sentMail();
        assertThat(mail.getAllRecipients()[0].toString()).isEqualTo("alice@test.com");
        assertThat(mail.getFrom()[0].toString()).isEqualTo("GMart <no-reply@gmart.test>");
        String link = "https://gmart.test" + PATH;
        assertThat(part(mail, "text/plain")).contains(link).contains("15 minutes");
        assertThat(part(mail, "text/html")).contains("href=\"" + link + "\"").contains("15 minutes").contains("cid:logo")
                .doesNotContain("{{");
        assertThat(part(mail, "image/png")).isNotNull();
        assertThat(output.getAll()).contains("sent for user 'alice'").doesNotContain("secret-token");
    }

    @ParameterizedTest
    @CsvSource({"hi,अपना GMart पासवर्ड बदलें", "mr,तुमचा GMart पासवर्ड बदला", "kn,ನಿಮ್ಮ GMart ಪಾಸ್‌ವರ್ಡ್ ಬದಲಿಸಿ"})
    void inTheUsersLanguage(String lang, String subject) throws Exception {
        mailer("smtp.test", "no-reply@gmart.test", "https://gmart.test").sendAfterCommit(lang, "<b>asha", "alice@test.com", PATH, 15);
        MimeMessage mail = sentMail();
        assertThat(mail.getSubject()).isEqualTo(subject);
        assertThat(OrderMailerTest.english(part(mail, "text/html"), "asha")).isEmpty();
        assertThat(OrderMailerTest.english(part(mail, "text/plain"), "b", "asha", "reset", "password", "token", "secret")).isEmpty();
        assertThat(part(mail, "text/html")).contains("lang=\"" + lang + "\"", "&lt;b&gt;asha", ">15 ", "https://gmart.test" + PATH);
    }

    @Test
    void mailServerFailureIsLoggedWithoutTheTokenAndNotThrown(CapturedOutput output) {
        doThrow(new MailSendException("connection refused")).when(sender).send(any(MimeMessage.class));

        mailer("smtp.test", "no-reply@gmart.test", "https://gmart.test").sendAfterCommit("en", "alice", "alice@test.com", PATH, 15);

        assertThat(output.getAll()).contains("FAILED for user 'alice'").doesNotContain("secret-token");
    }

    @Test
    void waitsForTheCommit() {
        TransactionSynchronizationManager.initSynchronization();
        mailer("smtp.test", "no-reply@gmart.test", "https://gmart.test").sendAfterCommit("en", "alice", "alice@test.com", PATH, 15);
        verify(sender, never()).send(any(MimeMessage.class));

        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        verify(sender).send(any(MimeMessage.class));
    }

    @Test
    void needsHostSenderAndSiteUrl() {
        assertThat(mailer("smtp.test", "a@b.test", "https://gmart.test").isConfigured()).isTrue();
        assertThat(mailer("", "a@b.test", "https://gmart.test").isConfigured()).isFalse();
        assertThat(mailer("smtp.test", "", "https://gmart.test").isConfigured()).isFalse();
        assertThat(mailer("smtp.test", "a@b.test", "").isConfigured()).isFalse();
    }
}
