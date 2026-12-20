package com.kotokey.ime;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Base64;

import javax.crypto.KeyGenerator;
import javax.crypto.Mac;
import javax.crypto.SecretKey;

/**
 * Keeps the last Google Play answer about Premium on the phone, so Premium works offline.
 * The record is sealed with a key that lives in the Android Keystore and can't be read out, so
 * editing the settings file doesn't unlock Premium. Without a valid seal it counts as no Premium.
 */
final class EntitlementStore {
    private static final String KEY_ALIAS = "kotokey_entitlement_v1";
    private static final String PREFS = "premium_entitlement";
    private static volatile Entitlement cached;

    private EntitlementStore() {}

    static Entitlement load(Context c) {
        Entitlement e = cached;
        if (e != null) return e;
        SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String data = p.getString("data", ""), mac = p.getString("mac", "");
        e = !data.isEmpty() && mac.equals(seal(data)) ? Entitlement.parse(data) : Entitlement.NONE;
        cached = e;
        return e;
    }

    static void save(Context c, Entitlement e) {
        String data = e.serialize();
        String mac = seal(data);
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("data", mac.isEmpty() ? "" : data).putString("mac", mac).apply();
        cached = mac.isEmpty() ? Entitlement.NONE : e;
    }

    /** The settings app and the keyboard share a process; drop the copy so the next read is fresh. */
    static void invalidate() { cached = null; }

    private static String seal(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key());
            return Base64.getEncoder().encodeToString(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            return "";
        }
    }

    private static synchronized SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) return ((KeyStore.SecretKeyEntry) ks.getEntry(KEY_ALIAS, null)).getSecretKey();
        KeyGenerator g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore");
        g.init(new KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_SIGN).build());
        return g.generateKey();
    }
}
