package com.gmart.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gmart.entity.PushSubscription;
import com.gmart.entity.User;
import com.gmart.entity.UserNotification;
import com.gmart.repository.PushSubscriptionRepository;
import com.gmart.repository.UserNotificationRepository;
import com.gmart.repository.UserRepository;
import com.gmart.security.Roles;
import com.gmart.web.BusinessException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.Signature;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class PushServiceTest {

    // Example of RFC 8291, section 5
    private static final String BROWSER_KEY = "BCVxsr7N_eNgVRqvHtD0zTZsEc6-VV-JvLexhqUzORcxaOzi6-AYWXvTBHm4bjyPjs7Vd8pZGH6SRpkNtoIAiw4";
    private static final String AUTH = "BTBZMqHH6r4Tts7J_aSIgg";
    private static final String PUBLIC = "BP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A8";
    private static final String PRIVATE = "yfWPiYE-n46HLnH0KqZOF1fJJU3MYrct3AELtAQ-oRw";

    private final PushSubscriptionRepository repo = mock(PushSubscriptionRepository.class);
    private final UserLanguage language = mock(UserLanguage.class);
    private final BlockingQueue<String> requests = new LinkedBlockingQueue<>();
    private final BlockingQueue<byte[]> bodies = new LinkedBlockingQueue<>();
    private volatile int answer = 201;
    private HttpServer server;
    private String origin;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", x -> {
            bodies.add(x.getRequestBody().readAllBytes());
            requests.add(x.getRequestURI() + " " + x.getRequestHeaders().getFirst("Authorization"));
            x.sendResponseHeaders(answer, -1);
            x.close();
        });
        server.start();
        origin = "http://127.0.0.1:" + server.getAddress().getPort();
        when(language.of(anyString())).thenReturn("en");
        when(repo.save(any())).thenAnswer(i -> i.getArgument(0));
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private PushService service() {
        return new PushService(repo, language, new ObjectMapper(), PUBLIC, PRIVATE, "https://shop.example", origin);
    }

    @Test
    void encryptsLikeTheExampleInTheStandard() throws Exception {
        byte[] out = WebPushCrypto.encrypt("When I grow up, I want to be a watermelon".getBytes(StandardCharsets.UTF_8),
                BROWSER_KEY, AUTH, new KeyPair(WebPushCrypto.publicKey(PUBLIC), WebPushCrypto.privateKey(PRIVATE)),
                WebPushCrypto.decode("DGv6ra1nlYgDCS1FRnbzlw"));
        assertEquals("DGv6ra1nlYgDCS1FRnbzlwAAEABBBP4z9KsN6nGRTbVYI_c7VJSPQTBtkgcy27mlmlMoZIIgDll6e3vCYLocInmYWAmS6TlzAC8wEqKK6PBru3jl7A_yl95bQpu6cVPTpK4Mqgkf1CXztLVBSt2Ks3oZwbuwXPXLWyouBWLVWGNWQexSgSxsj_Qulcy4a-fN",
                WebPushCrypto.encode(out));
    }

    @Test
    void signsRequestsWithOurKey() throws Exception {
        String header = WebPushCrypto.authorization("https://fcm.googleapis.com", "https://shop.example", PUBLIC, PRIVATE, Instant.ofEpochSecond(1_800_000_000));
        assertTrue(header.endsWith(", k=" + PUBLIC));
        String[] jwt = header.substring("vapid t=".length(), header.indexOf(',')).split("\\.");
        assertEquals("{\"aud\":\"https://fcm.googleapis.com\",\"exp\":1800000000,\"sub\":\"https://shop.example\"}",
                new String(WebPushCrypto.decode(jwt[1]), StandardCharsets.UTF_8));
        Signature s = Signature.getInstance("SHA256withECDSAinP1363Format");
        s.initVerify(WebPushCrypto.publicKey(PUBLIC));
        s.update((jwt[0] + "." + jwt[1]).getBytes(StandardCharsets.US_ASCII));
        assertTrue(s.verify(WebPushCrypto.decode(jwt[2])));
    }

    @Test
    void onlyKnownPushServicesAndRealKeysAreAccepted() {
        PushService push = service();
        for (String bad : new String[]{"http://fcm.googleapis.com/x", "https://user-service:8081/api/internal/users", "https://fcm.googleapis.com.evil.com/x",
                "https://evil.com/https://fcm.googleapis.com/x", "https://fcm.googleapis.com@evil.com/x", "https://fcm.googleapis.com:8081/x", "https://evilnotify.windows.com/x", null}) {
            assertEquals(400, assertThrows(BusinessException.class, () -> push.subscribe("asha", bad, BROWSER_KEY, AUTH, false), bad).getStatus());
        }
        assertThrows(BusinessException.class, () -> push.subscribe("asha", "https://fcm.googleapis.com/fcm/send/a", "abc", AUTH, false));
        assertThrows(BusinessException.class, () -> push.subscribe("asha", "https://fcm.googleapis.com/fcm/send/a", BROWSER_KEY, "!", false));
        verify(repo, never()).save(any());
        for (String good : new String[]{"https://fcm.googleapis.com/fcm/send/a", "https://updates.push.services.mozilla.com/wpush/v2/a",
                "https://wns2-pn1p.notify.windows.com/w/?token=a", "https://web.push.apple.com/a"}) {
            push.subscribe("asha", good, BROWSER_KEY, AUTH, false);
        }
        verify(repo, times(4)).save(any());
    }

    @Test
    void aBrowserBelongsToWhoeverUsesItNow() {
        PushSubscription old = new PushSubscription();
        old.setUsername("ravi");
        when(repo.findByEndpointHash(anyString())).thenReturn(Optional.of(old));
        service().subscribe("asha", "https://fcm.googleapis.com/fcm/send/a", BROWSER_KEY, AUTH, false);
        assertEquals("asha", old.getUsername());
    }

    @Test
    void sendsToEveryDeviceAndForgetsDeadOnes() throws Exception {
        PushSubscription a = device("/one"), b = device("/two");
        when(repo.findByUsernameOrderByIdDesc("asha")).thenReturn(List.of(a, b));
        PushService push = service();
        push.send("asha", "Order #5 delivered", "Enjoy ₹", "/orders/5");
        String first = requests.poll(5, TimeUnit.SECONDS), second = requests.poll(5, TimeUnit.SECONDS);
        assertNotNull(second);
        assertTrue(first.contains(" vapid t="));
        assertNotEquals(first.substring(0, 4), second.substring(0, 4));

        answer = 410;
        when(repo.findByUsernameOrderByIdDesc("asha")).thenReturn(List.of(a));
        push.send("asha", "x", "y", null);
        verify(repo, timeout(5000)).deleteByEndpointHash("h/one");
    }

    @Test
    void alertsAreInTheUsersLanguage() throws Exception {
        List<PushSubscription> phone = List.of(device("/one"));
        when(repo.findByUsernameOrderByIdDesc(anyString())).thenReturn(phone);
        when(language.of("asha")).thenReturn("hi");
        PushService push = service();
        push.send("asha", "Order #5 delivered", "Enjoy your order! You can rate your experience anytime.", "/orders/5");
        assertEquals("{title=ऑर्डर #5 डिलीवर हो गया, body=ऑर्डर का आनंद लें! आप कभी भी रेटिंग दे सकते हैं।, link=/orders/5}", received());
        push.send("ravi", "Order #5 delivered", "Milk", "/orders/5");
        assertEquals("{title=Order #5 delivered, body=Milk, link=/orders/5}", received());
        push.subscribe("asha", origin + "/new", BROWSER_KEY, AUTH, true);
        assertTrue(received().startsWith("{title=अलर्ट चालू हैं, "));
    }

    /** What the browser shows: decrypts the next alert like RFC 8291 says. */
    private String received() throws Exception {
        byte[] b = bodies.poll(5, TimeUnit.SECONDS);
        assertNotNull(b);
        byte[] salt = Arrays.copyOfRange(b, 0, 16), sender = Arrays.copyOfRange(b, 21, 86);
        KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
        agreement.init(WebPushCrypto.privateKey("q1dXpw3UpT5VOmu_cf_v6ih07Aems3njxI-JWgLcM94"));
        agreement.doPhase(WebPushCrypto.publicKey(WebPushCrypto.encode(sender)), true);
        ByteArrayOutputStream info = new ByteArrayOutputStream();
        info.write("WebPush: info\0".getBytes(StandardCharsets.US_ASCII));
        info.write(WebPushCrypto.decode(BROWSER_KEY));
        info.write(sender);
        info.write(1);
        byte[] prk = hmac(salt, hmac(hmac(WebPushCrypto.decode(AUTH), agreement.generateSecret()), info.toByteArray()));
        Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
        aes.init(Cipher.DECRYPT_MODE, new SecretKeySpec(hmac(prk, "Content-Encoding: aes128gcm\0\1".getBytes(StandardCharsets.US_ASCII)), 0, 16, "AES"),
                new GCMParameterSpec(128, hmac(prk, "Content-Encoding: nonce\0\1".getBytes(StandardCharsets.US_ASCII)), 0, 12));
        byte[] plain = aes.doFinal(b, 86, b.length - 86);
        return new TreeMap<>(new ObjectMapper().readValue(plain, 0, plain.length - 1, TreeMap.class)).descendingMap().toString()
                .replaceAll("^\\{title=(.*), link=(.*), body=(.*)}$", "{title=$1, body=$3, link=$2}");
    }

    private static byte[] hmac(byte[] key, byte[] data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    @Test
    void offWithoutMatchingKeys() {
        assertNull(new PushService(repo, language, new ObjectMapper(), "", "", "", "").publicKey());
        assertNull(new PushService(repo, language, new ObjectMapper(), BROWSER_KEY, PRIVATE, "", "").publicKey());
        PushService off = new PushService(repo, language, new ObjectMapper(), "", "", "", "");
        off.send("asha", "x", "y", null);
        assertEquals(409, assertThrows(BusinessException.class, () -> off.subscribe("asha", "https://fcm.googleapis.com/a", BROWSER_KEY, AUTH, false)).getStatus());
        verifyNoInteractions(repo);
    }

    @Test
    void aStoreAlertReachesOwnerAndStaffOnly() {
        UserNotificationRepository bell = mock(UserNotificationRepository.class);
        when(bell.save(any())).thenAnswer(i -> i.<UserNotification>getArgument(0));
        UserRepository users = mock(UserRepository.class);
        PushService push = mock(PushService.class);
        User gone = person("gone", Roles.STAFF);
        gone.setDeleted(true);
        when(users.findByStoreIdOrderByRoleDescUsernameAsc(1)).thenReturn(List.of(person("owner", Roles.STORE_OWNER),
                person("staff", Roles.STAFF), person("rider", Roles.RIDER), gone));
        NotificationService svc = new NotificationService(bell, users, push);
        assertEquals(2, svc.createForStore(1, "ORDER", "New order #5", "Milk x2", "/store/orders"));
        verify(push).send(eq("owner"), eq("New order #5"), any(), eq("/store/orders"));
        verify(push).send(eq("staff"), any(), any(), any());
        svc.create("asha", "ORDER", "Order #5 packed", "", null, false);
        verifyNoMoreInteractions(push);
    }

    private static User person(String username, String role) {
        return new User(1L, username, username, 9845000000L, username + "@x.in", "x", "BLR", role);
    }

    private PushSubscription device(String path) {
        PushSubscription s = new PushSubscription();
        s.setUsername("asha");
        s.setEndpoint(origin + path);
        s.setEndpointHash("h" + path);
        s.setP256dh(BROWSER_KEY);
        s.setAuthSecret(AUTH);
        return s;
    }
}
