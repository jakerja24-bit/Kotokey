package com.kotokey.ime;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Smart mode: optional on-device AI (Gemini Nano) that makes translations sound more natural,
 * explains grammar, checks sentences and runs a practice chat. It is free and private (the
 * model runs on the phone). When the phone has no model, or Smart mode is off, every caller
 * keeps using KotoKey's offline rules instead, so nothing depends on it.
 */
final class Smart {
    static final String PREFS = "smart_mode";
    static final String ENABLED = "enabled";
    /** Not checked yet in this process. */
    static final int UNKNOWN = -2;

    private static volatile int status = UNKNOWN;
    private static boolean checking;
    private static final Map<String, String> CACHE = new LinkedHashMap<String, String>(64, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, String> e) { return size() > 80; }
    };

    static boolean enabled(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(ENABLED, true);
    }

    static void setEnabled(Context c, boolean on) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(ENABLED, on).apply();
    }

    static int status() { return status; }

    /** Ready to answer right now (switched on and the model is on the phone). */
    static boolean ready(Context c) {
        if (status == UNKNOWN) refresh(c, null);
        return status == SmartModel.AVAILABLE && enabled(c);
    }

    static String describe(int s) {
        switch (s) {
            case SmartModel.AVAILABLE: return "Ready · runs on this phone";
            case SmartModel.DOWNLOADABLE: return "Available · tap to download the on-device model";
            case SmartModel.DOWNLOADING: return "Downloading the on-device model…";
            case SmartModel.UNSUPPORTED: return "Not available on this phone (needs Android 12+ with Gemini Nano)";
            case UNKNOWN: return "Checking…";
            default: return "Not available on this phone · KotoKey uses its offline features";
        }
    }

    /** Ask the system whether Gemini Nano is here; {@code done} (may be null) runs afterwards. */
    static void refresh(Context c, Runnable done) {
        if (checking) { if (done != null) done.run(); return; }
        checking = true;
        try {
            SmartModel.checkStatus(s -> {
                checking = false;
                status = s;
                c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt("last_status", s).apply();
                if (done != null) done.run();
            });
        } catch (Throwable t) {
            // Library missing or refused on this device: behave exactly like an older phone.
            checking = false;
            status = SmartModel.UNSUPPORTED;
            if (done != null) done.run();
        }
    }

    static void download(SmartCallback.Download callback) {
        try {
            SmartModel.download((bytes, total, done, error) -> {
                if (done && error == null) status = SmartModel.AVAILABLE;
                callback.onProgress(bytes, total, done, error);
            });
        } catch (Throwable t) {
            callback.onProgress(0, 0, true, "Smart mode isn't available on this phone");
        }
    }

    private static void ask(String prompt, SmartCallback callback) {
        String cached;
        synchronized (CACHE) { cached = CACHE.get(prompt); }
        if (cached != null) { callback.onResult(cached); return; }
        try {
            SmartModel.generate(prompt, new SmartCallback() {
                @Override public void onResult(String text) {
                    synchronized (CACHE) { CACHE.put(prompt, text); }
                    callback.onResult(text);
                }
                @Override public void onError(String message) { callback.onError(message); }
            });
        } catch (Throwable t) {
            callback.onError("Smart mode isn't available on this phone");
        }
    }

    // ----- Prompts ---------------------------------------------------------------------------

    /** Rewrite a machine translation into natural Japanese in the chosen style. */
    static void restyle(String english, String draft, String style, SmartCallback callback) {
        String desc = JapaneseStyle.DESCRIPTIONS[styleIndex(style)];
        String prompt = "You translate English text messages into natural, everyday Japanese.\n"
                + "Style: " + JapaneseStyle.NAMES[styleIndex(style)] + " (" + desc + ").\n"
                + "Keep the meaning exactly. Sound like a native speaker texting, not a textbook.\n"
                + "Reply with only the Japanese text, no romaji, no notes, no quotes.\n\n"
                + "English: " + english + "\n"
                + "Rough translation: " + draft + "\n"
                + "Natural Japanese:";
        ask(prompt, new SmartCallback() {
            @Override public void onResult(String text) {
                String clean = cleanJapanese(text);
                if (clean == null) callback.onError("Unclear answer");
                else callback.onResult(clean);
            }
            @Override public void onError(String message) { callback.onError(message); }
        });
    }

    /** A short grammar explanation for a learner. */
    static void explain(String japanese, String english, SmartCallback callback) {
        String prompt = "You are a friendly Japanese teacher for an English speaker.\n"
                + "Explain this Japanese sentence briefly: the grammar, each particle, any conjugation, "
                + "and how polite or casual it sounds. Use short bullet points and plain English. "
                + "Under 120 words.\n\n"
                + "Japanese: " + japanese + "\n"
                + (english == null || english.isEmpty() ? "" : "Meaning: " + english + "\n")
                + "Explanation:";
        ask(prompt, callback);
    }

    /** Check a learner's Japanese: say if it's natural and give a corrected version. */
    static void correct(String japanese, SmartCallback callback) {
        String prompt = "You are a kind Japanese teacher checking a learner's text message.\n"
                + "If the Japanese below is natural and correct, reply exactly: ✓ Looks natural.\n"
                + "Otherwise reply on the first line with 'Better: ' and the corrected Japanese, "
                + "then one or two short lines in English explaining the fix.\n\n"
                + "Learner's Japanese: " + japanese + "\nReply:";
        ask(prompt, callback);
    }

    /**
     * The tutor's next turn in a practice chat. {@code history} alternates learner / tutor lines,
     * oldest first. The tutor answers in simple Japanese, adds the English, and gently corrects.
     */
    static void chat(List<String[]> history, int jlptLevel, String topic, SmartCallback callback) {
        StringBuilder b = new StringBuilder();
        b.append("You are Koto, a friendly Japanese conversation partner for a JLPT N").append(jlptLevel)
                .append(" learner. Topic: ").append(topic).append(".\n")
                .append("Rules: answer in short, simple, natural Japanese (one or two sentences) suited to N")
                .append(jlptLevel).append(", then on a new line write the English in brackets. ")
                .append("If the learner made a mistake, add a final line starting with 'Tip:' that shows the correct Japanese. ")
                .append("Always end your Japanese with a simple question to keep the chat going.\n\n");
        int start = Math.max(0, history.size() - 8);
        for (int i = start; i < history.size(); i++) {
            String[] turn = history.get(i);
            b.append("learner".equals(turn[0]) ? "Learner: " : "Koto: ").append(turn[1]).append("\n");
        }
        b.append("Koto:");
        SmartModel.generate(b.toString(), callback);
    }

    private static int styleIndex(String style) {
        for (int i = 0; i < JapaneseStyle.KEYS.length; i++) if (JapaneseStyle.KEYS[i].equals(style)) return i;
        return 0;
    }

    /** First line of an answer with Japanese in it, without quotes or labels; null if none. */
    static String cleanJapanese(String text) {
        if (text == null) return null;
        for (String line : text.split("\n")) {
            String s = line.trim();
            int colon = s.indexOf(':');
            if (colon >= 0 && colon < 24 && !Kana.isJapanese(s.substring(0, colon))) s = s.substring(colon + 1).trim();
            s = s.replaceAll("^[\"'「『*\\s]+|[\"'」』*\\s]+$", "");
            if (!s.isEmpty() && Kana.isJapanese(s)) return s.length() > 400 ? s.substring(0, 400) : s;
        }
        return null;
    }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    private Smart() {}
}
