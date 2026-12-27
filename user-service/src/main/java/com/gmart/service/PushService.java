package com.gmart.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gmart.entity.PushSubscription;
import com.gmart.repository.PushSubscriptionRepository;
import com.gmart.web.BusinessException;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Alerts on phones and computers, also while GMart is closed (Web Push). Free: messages go through the push service
 * of the browser maker, encrypted. Best effort: the bell always has the same message.
 */
@Service
public class PushService {

    private static final Logger log = LoggerFactory.getLogger(PushService.class);
    /**
     * Push services of Chrome/Edge/Samsung, Firefox, Edge on Windows and Safari. The browser tells us the address,
     * so without this list anyone could make our server call any address.
     */
    private static final Pattern PUSH_SERVICE = Pattern.compile(
            "https://(fcm\\.googleapis\\.com|([a-z0-9-]+\\.)*push\\.services\\.mozilla\\.com|([a-z0-9-]+\\.)+notify\\.windows\\.com|([a-z0-9-]+\\.)*push\\.apple\\.com)/.+");
    /** An alert that couldn't be delivered for this long is old news. */
    private static final int KEEP_SECONDS = 4 * 3600;
    private static final int MAX_DEVICES = 10;
    private static final int MAX_WAITING = 5000;
    private static final long[] RETRY_SECONDS = {10, 60};

    private final PushSubscriptionRepository subscriptions;
    private final UserLanguage language;
    private final ObjectMapper json;
    private final String publicKey;
    private final String privateKey;
    private final String subject;
    private final String testOrigin;
    private final boolean configured;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(); // follows no redirects
    private final ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(4, r -> {
        Thread t = new Thread(r, "push");
        t.setDaemon(true);
        return t;
    });

    public PushService(PushSubscriptionRepository subscriptions, UserLanguage language, ObjectMapper json,
                       @Value("${gmart.push.public-key:}") String publicKey,
                       @Value("${gmart.push.private-key:}") String privateKey,
                       @Value("${gmart.site-url:}") String siteUrl,
                       @Value("${gmart.push.test-origin:}") String testOrigin) {
        this.subscriptions = subscriptions;
        this.language = language;
        this.json = json;
        this.publicKey = publicKey.trim();
        this.privateKey = privateKey.trim();
        this.testOrigin = testOrigin.trim();
        // Push services may use this to reach the site's owner
        this.subject = siteUrl.trim().startsWith("https://") ? siteUrl.trim().replaceAll("[\"\\\\]", "") : "mailto:push@example.com";
        boolean given = !this.publicKey.isEmpty() && !this.privateKey.isEmpty();
        this.configured = given && WebPushCrypto.isPair(this.publicKey, this.privateKey);
        executor.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        if (given && !configured) {
            log.error("Phone alerts are OFF: VAPID_PUBLIC_KEY and VAPID_PRIVATE_KEY don't belong together");
        } else if (!configured) {
            log.warn("Phone alerts are OFF: set VAPID_PUBLIC_KEY and VAPID_PRIVATE_KEY to turn them on");
        }
    }

    /** What browsers need to subscribe; null while alerts are off. */
    public String publicKey() {
        return configured ? publicKey : null;
    }

    /** Turns alerts on for this browser, and takes it over from anyone who used it before. */
    public void subscribe(String username, String endpoint, String p256dh, String auth, boolean confirm) {
        if (!configured) throw new BusinessException("Alerts are not available", 409);
        if (!allowed(endpoint) || !usable(p256dh, auth)) throw new BusinessException("This browser's alerts are not supported", 400);
        PushSubscription s;
        try {
            s = save(username, endpoint, p256dh, auth);
        } catch (DataIntegrityViolationException e) {
            s = save(username, endpoint, p256dh, auth); // two tabs at once: it exists now
        }
        List<PushSubscription> mine = subscriptions.findByUsernameOrderByIdDesc(username);
        if (mine.size() > MAX_DEVICES) subscriptions.deleteAll(mine.subList(MAX_DEVICES, mine.size()));
        if (confirm) enqueue(s, message(language.of(username), "Alerts are on", "You'll hear from GMart here, even when the site is closed.", null));
    }

    private PushSubscription save(String username, String endpoint, String p256dh, String auth) {
        String hash = PasswordResetService.sha256(endpoint);
        PushSubscription s = subscriptions.findByEndpointHash(hash).orElseGet(PushSubscription::new);
        s.setUsername(username);
        s.setEndpoint(endpoint);
        s.setEndpointHash(hash);
        s.setP256dh(p256dh);
        s.setAuthSecret(auth);
        return subscriptions.save(s);
    }

    public void unsubscribe(String username, String endpoint) {
        if (endpoint != null) subscriptions.deleteByUsernameAndEndpointHash(username, PasswordResetService.sha256(endpoint));
    }

    public void forget(String username) {
        subscriptions.deleteByUsername(username);
    }

    /** Alerts all of the user's devices, in the user's language; inside a transaction, only once it has committed. */
    public void send(String username, String title, String text, String link) {
        if (!configured) return;
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    sendNow(username, title, text, link);
                }
            });
        } else {
            sendNow(username, title, text, link);
        }
    }

    private void sendNow(String username, String title, String text, String link) {
        run(0, () -> {
            List<PushSubscription> devices = subscriptions.findByUsernameOrderByIdDesc(username);
            if (devices.isEmpty()) return;
            byte[] message = message(language.of(username), title, text, link);
            devices.forEach(s -> enqueue(s, message));
        });
    }

    private void enqueue(PushSubscription s, byte[] message) {
        run(0, () -> deliver(s, message, 0));
    }

    private void run(long delaySeconds, Runnable task) {
        if (executor.getQueue().size() >= MAX_WAITING) {
            log.warn("Too many alerts waiting: one was dropped");
            return;
        }
        try {
            executor.schedule(() -> {
                try {
                    task.run();
                } catch (RuntimeException e) {
                    log.warn("An alert failed: {}", e.toString());
                }
            }, delaySeconds, TimeUnit.SECONDS);
        } catch (RejectedExecutionException e) {
            log.warn("Shutting down: an alert was dropped");
        }
    }

    private void deliver(PushSubscription s, byte[] message, int attempt) {
        int status;
        URI uri = URI.create(s.getEndpoint());
        try {
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10))
                    .header("Authorization", WebPushCrypto.authorization(uri.getScheme() + "://" + uri.getAuthority(), subject,
                            publicKey, privateKey, Instant.now().plus(Duration.ofHours(12))))
                    .header("Content-Encoding", "aes128gcm")
                    .header("Content-Type", "application/octet-stream")
                    .header("TTL", String.valueOf(KEEP_SECONDS))
                    .header("Urgency", "high") // wakes a sleeping phone
                    .POST(HttpRequest.BodyPublishers.ofByteArray(WebPushCrypto.encrypt(message, s.getP256dh(), s.getAuthSecret())))
                    .build();
            status = http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
        } catch (IOException e) {
            status = 0;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        } catch (GeneralSecurityException e) {
            log.warn("An alert for user '{}' could not be encrypted: {}", s.getUsername(), e.toString());
            return;
        }
        if (status >= 200 && status < 300) return;
        if (status == 404 || status == 410) {
            subscriptions.deleteByEndpointHash(s.getEndpointHash()); // turned off in the browser
        } else if ((status == 0 || status == 429 || status >= 500) && attempt < RETRY_SECONDS.length) {
            run(RETRY_SECONDS[attempt], () -> deliver(s, message, attempt + 1));
        } else {
            log.warn("Alert for user '{}' not accepted by {}: {}", s.getUsername(), uri.getHost(), status == 0 ? "no connection" : status);
        }
    }

    private byte[] message(String lang, String title, String text, String link) {
        Map<String, String> m = new HashMap<>();
        m.put("title", Phrases.translate(lang, title));
        m.put("body", Phrases.translate(lang, text));
        m.put("link", link == null ? "/" : link);
        try {
            return json.writeValueAsString(m).getBytes(StandardCharsets.UTF_8);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private boolean allowed(String endpoint) {
        if (endpoint == null || endpoint.length() > 1000) return false;
        if (!testOrigin.isEmpty() && endpoint.startsWith(testOrigin + "/")) return true;
        try {
            URI uri = URI.create(endpoint);
            return PUSH_SERVICE.matcher(endpoint).matches() && uri.getUserInfo() == null && uri.getPort() == -1;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean usable(String p256dh, String auth) {
        if (p256dh == null || auth == null || p256dh.length() > 120 || auth.length() > 40) return false;
        try {
            WebPushCrypto.encrypt(new byte[1], p256dh, auth);
            return true;
        } catch (GeneralSecurityException | RuntimeException e) {
            return false;
        }
    }

    @PreDestroy
    void stop() {
        executor.shutdown();
    }
}
