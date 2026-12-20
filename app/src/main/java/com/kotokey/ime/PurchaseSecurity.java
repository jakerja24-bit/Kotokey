package com.kotokey.ime;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/**
 * Checks that a purchase really came from Google Play: Play signs each purchase with the app's
 * private key, and the matching public licence key (Play Console → Monetization setup) is built
 * into the app. The public key is not a secret. No developer credential is ever in the APK.
 *
 * This is the on-device check. A server that asks the Google Play Developer API about each
 * purchase token is stronger (see docs/PLAY_SETUP.md); KotoKey has no server yet.
 */
final class PurchaseSecurity {
    private PurchaseSecurity() {}

    /** True when {@code signature} is Google Play's signature of {@code signedData}. */
    static boolean verify(String base64PublicKey, String signedData, String signature) {
        if (base64PublicKey == null || base64PublicKey.isEmpty() || signedData == null || signature == null
                || signature.isEmpty()) return false;
        try {
            PublicKey key = KeyFactory.getInstance("RSA")
                    .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(base64PublicKey)));
            Signature s = Signature.getInstance("SHA1withRSA");
            s.initVerify(key);
            s.update(signedData.getBytes(StandardCharsets.UTF_8));
            return s.verify(Base64.getDecoder().decode(signature));
        } catch (Exception e) {
            return false;
        }
    }

    /** A short one-way hash, so the cache can tell purchases apart without storing the token. */
    static String hash(String value) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 8; i++) b.append(String.format("%02x", d[i]));
            return b.toString();
        } catch (Exception e) {
            return "";
        }
    }
}
