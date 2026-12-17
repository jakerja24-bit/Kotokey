package com.kotokey.ime;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Personal touch calibration ("adaptive touch zones"). Learns, per letter, where this user's
 * finger tends to land relative to the key centre, from words typed without correction. Offsets
 * are in key widths/heights and capped so a key never moves more than about a third of its size.
 */
final class TouchModel {
    private static final String STORE = "touch_model_v1";
    private static final float LIMIT = 0.35f;
    private final float[] dx = new float[26], dy = new float[26];
    private final int[] samples = new int[26];
    private int pending;

    void load(Context context) {
        SharedPreferences p = context.getSharedPreferences(STORE, Context.MODE_PRIVATE);
        for (int i = 0; i < 26; i++) {
            dx[i] = p.getFloat("x" + i, 0);
            dy[i] = p.getFloat("y" + i, 0);
            samples[i] = p.getInt("n" + i, 0);
        }
    }

    void save(Context context) {
        if (pending == 0) return;
        pending = 0;
        SharedPreferences.Editor e = context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit();
        for (int i = 0; i < 26; i++) {
            e.putFloat("x" + i, dx[i]).putFloat("y" + i, dy[i]).putInt("n" + i, samples[i]);
        }
        e.apply();
    }

    void reset(Context context) {
        java.util.Arrays.fill(dx, 0); java.util.Arrays.fill(dy, 0); java.util.Arrays.fill(samples, 0);
        context.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit().clear().apply();
    }

    /** Offset of the user's typical touch for this letter, in key units: {x, y}. */
    float offsetX(char c) { int i = c - 'a'; return i < 0 || i >= 26 ? 0 : dx[i]; }
    float offsetY(char c) { int i = c - 'a'; return i < 0 || i >= 26 ? 0 : dy[i]; }

    /** One confirmed touch: the letter was right and landed at this offset from the key centre. */
    void learn(char c, float offsetXKeys, float offsetYKeys) {
        int i = c - 'a';
        if (i < 0 || i >= 26) return;
        // Ignore wild touches; they were probably corrected letters, not a habit.
        if (Math.abs(offsetXKeys) > 0.75f || Math.abs(offsetYKeys) > 0.75f) return;
        samples[i] = Math.min(samples[i] + 1, 10000);
        float rate = Math.max(0.02f, 1f / (samples[i] + 8));
        dx[i] = clamp(dx[i] + rate * (offsetXKeys - dx[i]));
        dy[i] = clamp(dy[i] + rate * (offsetYKeys - dy[i]));
        pending++;
    }

    private static float clamp(float v) { return Math.max(-LIMIT, Math.min(LIMIT, v)); }
}
