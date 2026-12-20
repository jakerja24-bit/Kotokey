package com.kotokey.ime;

import android.content.SharedPreferences;

/** Keyboard colour themes: Gboard-inspired dark and light, KotoKey Classic and Modern, or your own colours. */
final class KeyboardTheme {
    static final String[] KEYS = {"gboard_dark", "gboard_light", "modern", "classic", "custom"};
    static final String[] NAMES = {"Dark (default)", "Light", "KotoKey Modern", "KotoKey Classic", "Custom colours"};

    final boolean light;
    final int surface, key, special, accent, text, accentText;

    KeyboardTheme(boolean light, int surface, int key, int special, int accent, int text, int accentText) {
        this.light = light; this.surface = surface; this.key = key; this.special = special;
        this.accent = accent; this.text = text; this.accentText = accentText;
    }

    static KeyboardTheme named(String name) {
        switch (name) {
            case "gboard_light":
                return new KeyboardTheme(true, 0xffe8eaed, 0xffffffff, 0xffc8ccd2, 0xff1a73e8, 0xff202124, 0xffffffff);
            case "modern":
                return new KeyboardTheme(false, 0xff151b2a, 0xff394c73, 0xff27324d, 0xff7c5cff, 0xfff6f8fc, 0xffffffff);
            case "classic":
                return new KeyboardTheme(false, 0xff202734, 0xff475364, 0xff354152, 0xff3473d9, 0xfff6f8fc, 0xfff6f8fc);
            default:
                return new KeyboardTheme(false, 0xff202124, 0xff3c4043, 0xff2d2f33, 0xff8ab4f8, 0xffe8eaed, 0xff202124);
        }
    }

    /** The theme the settings select. Older versions' "Modern" and "Light keys" switches still apply. */
    static KeyboardTheme resolve(SharedPreferences p) { return resolve(p, true); }

    /** The selected theme; without Premium, a Premium theme falls back to Dark or Light (and is kept for later). */
    static KeyboardTheme resolve(SharedPreferences p, boolean premium) {
        String name = selected(p);
        if (!premium && !name.equals("gboard_dark") && !name.equals("gboard_light")) {
            boolean light = name.equals("custom") ? p.getBoolean("c_light", false) : named(name).light;
            return named(light ? "gboard_light" : "gboard_dark");
        }
        return resolveNamed(p, name);
    }

    static String selected(SharedPreferences p) {
        String name = p.getString("theme", null);
        if (name == null) {
            if (p.getBoolean("modern", false)) name = "modern";
            else if (p.getBoolean("light", false)) name = "gboard_light";
            else name = "gboard_dark";
        }
        return name;
    }

    private static KeyboardTheme resolveNamed(SharedPreferences p, String name) {
        if (!name.equals("custom")) return named(name);
        KeyboardTheme base = named(p.getBoolean("c_light", false) ? "gboard_light" : "gboard_dark");
        int surface = p.getInt("c_surface", base.surface);
        int key = p.getInt("c_key", base.key);
        int accent = p.getInt("c_accent", base.accent);
        int text = p.getInt("c_text", base.text);
        boolean light = luminance(surface) > 0.5;
        int special = blend(key, surface, 0.45f);
        int accentText = luminance(accent) > 0.55 ? 0xff202124 : 0xffffffff;
        return new KeyboardTheme(light, surface, key, special, accent, text, accentText);
    }

    static double luminance(int c) {
        return (0.299 * ((c >> 16) & 0xff) + 0.587 * ((c >> 8) & 0xff) + 0.114 * (c & 0xff)) / 255.0;
    }

    static int blend(int a, int b, float t) {
        int r = (int) (((a >> 16) & 0xff) * (1 - t) + ((b >> 16) & 0xff) * t);
        int g = (int) (((a >> 8) & 0xff) * (1 - t) + ((b >> 8) & 0xff) * t);
        int bl = (int) ((a & 0xff) * (1 - t) + (b & 0xff) * t);
        return 0xff000000 | (r << 16) | (g << 8) | bl;
    }

    /** Swatches offered for custom colours. */
    static final int[] PALETTE = {
        0xff202124, 0xff121212, 0xff1f2937, 0xff0f172a, 0xff3c4043, 0xff4b5563, 0xff334155,
        0xffffffff, 0xfff1f3f4, 0xffe8eaed, 0xfffde7f3, 0xffe0f2fe, 0xffecfdf5, 0xfffef3c7,
        0xff8ab4f8, 0xff1a73e8, 0xff7c5cff, 0xffec4899, 0xfff43f5e, 0xfff59e0b, 0xff10b981,
        0xff06b6d4, 0xff9333ea
    };
}
