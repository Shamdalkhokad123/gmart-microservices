package com.gmart.service;

import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPrivateKeySpec;
import java.security.spec.ECPublicKeySpec;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;

/**
 * The two parts of the Web Push standard: encrypting a message so only the browser can read it (RFC 8291), and
 * signing requests so its push service knows they come from us (VAPID, RFC 8292). Keys are P-256, in base64url.
 */
final class WebPushCrypto {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int RECORD_SIZE = 4096;

    private WebPushCrypto() {
    }

    /** @param browserKey the subscription's "p256dh"; @param authSecret its "auth" */
    static byte[] encrypt(byte[] message, String browserKey, String authSecret) throws GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        return encrypt(message, browserKey, authSecret, generator.generateKeyPair(), salt);
    }

    static byte[] encrypt(byte[] message, String browserKey, String authSecret, KeyPair ours, byte[] salt)
            throws GeneralSecurityException {
        byte[] theirs = decode(browserKey);
        byte[] auth = decode(authSecret);
        if (auth.length != 16) throw new GeneralSecurityException("Bad auth secret");
        KeyAgreement agreement = KeyAgreement.getInstance("ECDH");
        agreement.init(ours.getPrivate());
        agreement.doPhase(publicKey(browserKey), true);
        byte[] ourPublic = raw((ECPublicKey) ours.getPublic());

        byte[] input = hkdf(auth, agreement.generateSecret(),
                join("WebPush: info\0".getBytes(StandardCharsets.US_ASCII), theirs, ourPublic), 32);
        byte[] key = hkdf(salt, input, "Content-Encoding: aes128gcm\0".getBytes(StandardCharsets.US_ASCII), 16);
        byte[] nonce = hkdf(salt, input, "Content-Encoding: nonce\0".getBytes(StandardCharsets.US_ASCII), 12);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        byte[] encrypted = cipher.doFinal(join(message, new byte[]{2})); // 2 = last record
        return ByteBuffer.allocate(16 + 4 + 1 + ourPublic.length + encrypted.length)
                .put(salt).putInt(RECORD_SIZE).put((byte) ourPublic.length).put(ourPublic).put(encrypted).array();
    }

    /** Value of the Authorization header for a push service, e.g. https://fcm.googleapis.com. */
    static String authorization(String audience, String subject, String publicKey, String privateKey, Instant expires)
            throws GeneralSecurityException {
        String unsigned = encode("{\"typ\":\"JWT\",\"alg\":\"ES256\"}".getBytes(StandardCharsets.UTF_8)) + "."
                + encode(("{\"aud\":\"" + audience + "\",\"exp\":" + expires.getEpochSecond() + ",\"sub\":\"" + subject + "\"}")
                .getBytes(StandardCharsets.UTF_8));
        Signature signature = Signature.getInstance("SHA256withECDSAinP1363Format");
        signature.initSign(privateKey(privateKey));
        signature.update(unsigned.getBytes(StandardCharsets.US_ASCII));
        return "vapid t=" + unsigned + "." + encode(signature.sign()) + ", k=" + publicKey;
    }

    static boolean isPair(String publicKey, String privateKey) {
        try {
            byte[] sample = {1, 2, 3};
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initSign(privateKey(privateKey));
            s.update(sample);
            byte[] signed = s.sign();
            s.initVerify(publicKey(publicKey));
            s.update(sample);
            return s.verify(signed);
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            return false;
        }
    }

    static ECPublicKey publicKey(String base64) throws GeneralSecurityException {
        byte[] b = decode(base64);
        if (b.length != 65 || b[0] != 4) throw new GeneralSecurityException("Bad public key");
        ECPoint point = new ECPoint(new BigInteger(1, Arrays.copyOfRange(b, 1, 33)), new BigInteger(1, Arrays.copyOfRange(b, 33, 65)));
        return (ECPublicKey) KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(point, curve()));
    }

    static ECPrivateKey privateKey(String base64) throws GeneralSecurityException {
        return (ECPrivateKey) KeyFactory.getInstance("EC").generatePrivate(new ECPrivateKeySpec(new BigInteger(1, decode(base64)), curve()));
    }

    private static ECParameterSpec curve() throws GeneralSecurityException {
        AlgorithmParameters p = AlgorithmParameters.getInstance("EC");
        p.init(new ECGenParameterSpec("secp256r1"));
        return p.getParameterSpec(ECParameterSpec.class);
    }

    private static byte[] raw(ECPublicKey key) {
        byte[] out = new byte[65];
        out[0] = 4;
        copy(key.getW().getAffineX(), out, 33);
        copy(key.getW().getAffineY(), out, 65);
        return out;
    }

    /** Right-aligned in the 32 bytes before {@code end}. */
    private static void copy(BigInteger n, byte[] out, int end) {
        byte[] b = n.toByteArray();
        int len = Math.min(b.length, 32);
        System.arraycopy(b, b.length - len, out, end - len, len);
    }

    /** HKDF-SHA256 for at most 32 bytes. */
    private static byte[] hkdf(byte[] salt, byte[] input, byte[] info, int length) throws GeneralSecurityException {
        return Arrays.copyOf(hmac(hmac(salt, input), join(info, new byte[]{1})), length);
    }

    private static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data);
    }

    private static byte[] join(byte[]... parts) {
        ByteBuffer out = ByteBuffer.allocate(Arrays.stream(parts).mapToInt(p -> p.length).sum());
        for (byte[] p : parts) out.put(p);
        return out.array();
    }

    static byte[] decode(String base64) {
        return Base64.getUrlDecoder().decode(base64);
    }

    static String encode(byte[] b) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }
}
