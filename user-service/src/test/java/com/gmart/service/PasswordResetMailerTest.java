package com.gmart.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(OutputCaptureExtension.class)
class PasswordResetMailerTest {

    private static final String PATH = "/reset-password#token=secret-token";
    private final JavaMailSender sender = Mockito.mock(JavaMailSender.class);

    private PasswordResetMailer mailer(String host, String from, String siteUrl) {
        return new PasswordResetMailer(sender, Runnable::run, host, from, siteUrl);
    }

    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void emailsAnAbsoluteLinkAndNeverLogsTheToken(CapturedOutput output) {
        mailer("smtp.test", "no-reply@gmart.test", "https://gmart.test/").sendAfterCommit("alice", "alice@test.com", PATH, 15);

        ArgumentCaptor<SimpleMailMessage> mail = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(sender).send(mail.capture());
        assertThat(mail.getValue().getTo()).containsExactly("alice@test.com");
        assertThat(mail.getValue().getFrom()).isEqualTo("no-reply@gmart.test");
        assertThat(mail.getValue().getText()).contains("https://gmart.test" + PATH).contains("15 minutes");
        assertThat(output.getAll()).contains("sent for user 'alice'").doesNotContain("secret-token");
    }

    @Test
    void mailServerFailureIsLoggedWithoutTheTokenAndNotThrown(CapturedOutput output) {
        doThrow(new MailSendException("connection refused")).when(sender).send(any(SimpleMailMessage.class));

        mailer("smtp.test", "no-reply@gmart.test", "https://gmart.test").sendAfterCommit("alice", "alice@test.com", PATH, 15);

        assertThat(output.getAll()).contains("FAILED for user 'alice'").doesNotContain("secret-token");
    }

    @Test
    void waitsForTheCommit() {
        TransactionSynchronizationManager.initSynchronization();
        mailer("smtp.test", "no-reply@gmart.test", "https://gmart.test").sendAfterCommit("alice", "alice@test.com", PATH, 15);
        verify(sender, never()).send(any(SimpleMailMessage.class));

        TransactionSynchronizationManager.getSynchronizations().forEach(TransactionSynchronization::afterCommit);
        verify(sender).send(any(SimpleMailMessage.class));
    }

    @Test
    void needsHostSenderAndSiteUrl() {
        assertThat(mailer("smtp.test", "a@b.test", "https://gmart.test").isConfigured()).isTrue();
        assertThat(mailer("", "a@b.test", "https://gmart.test").isConfigured()).isFalse();
        assertThat(mailer("smtp.test", "", "https://gmart.test").isConfigured()).isFalse();
        assertThat(mailer("smtp.test", "a@b.test", "").isConfigured()).isFalse();
    }
}
