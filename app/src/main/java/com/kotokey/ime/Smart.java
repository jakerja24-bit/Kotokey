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
        lastRefresh = System.currentTimeMillis();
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

    private static long lastRefresh;

    /** Check again every few minutes while not ready (the system may finish a download meanwhile). */
    static void refreshIfStale(Context c) {
        long now = System.currentTimeMillis();
        if (status == SmartModel.AVAILABLE || status == SmartModel.UNSUPPORTED || now - lastRefresh < 5 * 60 * 1000) return;
        lastRefresh = now;
        refresh(c, null);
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

    /** The last thing that went wrong with Smart mode, kept for "Report a problem". */
    static volatile String lastError = "";

    static void noteError(Context c, String what, String message) {
        lastError = new java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US).format(new java.util.Date())
                + " " + what + ": " + message;
        if (c != null) prefs(c).edit().putString("last_error", lastError).apply();
        CrashLog.event(c, what, message);
    }

    static String lastError(Context c) {
        if (!lastError.isEmpty()) return lastError;
        return prefs(c).getString("last_error", "");
    }

    /** Short, readable reason for the translation bar. */
    static String shortReason(String message) {
        if (message == null) return "no answer";
        String m = message.toLowerCase(java.util.Locale.ROOT);
        if (m.contains("background") || m.contains("foreground")) return "Android allowed only the app on screen";
        if (m.contains("busy") || m.contains("quota") || m.contains("rate")) return "busy, try again";
        if (m.contains("incomplete")) return "answer was cut short";
        if (m.contains("unclear")) return "unclear answer";
        if (m.contains("timed out") || m.contains("no answer")) return "no answer";
        return message.length() > 40 ? message.substring(0, 40) + "…" : message;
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
                @Override public boolean wanted() { return callback.wanted(); }
            });
        } catch (Throwable t) {
            callback.onError("Smart mode isn't available on this phone");
        }
    }

    // ----- Prompts ---------------------------------------------------------------------------

    /**
     * Example messages for each style (same order as {@link JapaneseStyle#KEYS}). A small
     * on-device model follows examples far better than descriptions, so each style shows how a
     * native speaker would actually text the same three messages.
     */
    private static final String[] EXAMPLES_EN = {
        "I'm tired so I'm going to bed.",
        "Did you eat yet?",
        "That movie was really fun. Let's go again next week!",
        "Sorry, I'm running about 10 minutes late.",
    };
    private static final String[][] EXAMPLES_JA = {
        {"疲れたから、もう寝るわ。", "もう飯食った？", "あの映画、マジで面白かったな。来週また行こうぜ！", "悪い、10分くらい遅れる。"},
        {"疲れたから、もう寝る。", "もうご飯食べた？", "あの映画、本当に面白かった。来週また行こう！", "ごめん、10分くらい遅れる。"},
        {"疲れたからもう寝るね！", "ご飯もう食べた？", "あの映画めっちゃ面白かったよね！来週また行こうよ！", "ごめん！10分くらい遅れちゃう。"},
        {"疲れたので、もう寝ます。", "もうご飯を食べましたか？", "あの映画は本当に面白かったです。来週また行きましょう！", "すみません、10分ほど遅れます。"},
        {"疲れておりますので、本日はこれで休ませていただきます。", "お食事はもうお済みでしょうか。", "あの映画は大変興味深いものでした。来週もぜひご一緒させてください。", "大変申し訳ございません。10分ほど遅れて到着いたします。"},
        {"疲れちゃったから、もう寝るね。おやすみ。", "ご飯もう食べた？", "あの映画、すごく楽しかったね。来週また一緒に行こうね！", "ごめんね、10分くらい遅れちゃう。待っててね。"},
    };

    /** Translate an English message into natural Japanese in the chosen style. */
    static void restyle(String english, String draft, String style, SmartCallback callback) {
        restyleInternal(english, draft, style, callback);
    }

    private static void restyleInternal(String english, String draft, String style, SmartCallback callback) {
        int i = styleIndex(style);
        StringBuilder p = new StringBuilder()
                .append("Translate the English text message into Japanese the way a native Japanese speaker would really text it.\n")
                .append("- Translate the meaning, not word for word. Drop pronouns and words Japanese leaves out.\n")
                .append("- Style: ").append(JapaneseStyle.NAMES[i]).append(". ").append(JapaneseStyle.DESCRIPTIONS[i]).append(".\n")
                .append("- Keep names, brands and apps in English letters (ChatGPT, iPhone). Fix obvious English typos first.\n")
                .append("- Reply with only the Japanese message: no romaji, no quotes, no explanations.\n\n")
                .append("Examples in this style:\n");
        for (int k = 0; k < EXAMPLES_EN.length; k++)
            p.append("English: ").append(EXAMPLES_EN[k]).append("\nJapanese: ").append(EXAMPLES_JA[i][k]).append("\n\n");
        // The offline translator's version is often stiff; offer it only as a hint for meaning.
        if (draft != null && !draft.isEmpty())
            p.append("(A machine translation, often stiff or wrong, for reference only: ").append(draft).append(")\n");
        p.append("English: ").append(english.trim()).append("\nJapanese:");
        ask(p.toString(), new SmartCallback() {
            @Override public void onResult(String text) {
                String clean = cleanJapanese(text);
                if (clean == null) callback.onError("Unclear answer");
                // An answer much shorter than the basic translation probably left something out.
                else if (draft != null && clean.length() * 2 < draft.length()) callback.onError("Answer looked incomplete");
                else callback.onResult(clean);
            }
            @Override public void onError(String message) { callback.onError(message); }
            @Override public boolean wanted() { return callback.wanted(); }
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

    /**
     * The Japanese in an answer, every line of it (long messages keep their line breaks),
     * without quotes, labels or trailing notes; null if there is none.
     */
    static String cleanJapanese(String text) {
        if (text == null) return null;
        StringBuilder out = new StringBuilder();
        for (String line : text.split("\n")) {
            String s = line.trim();
            if (s.startsWith("English:")) break;          // the model started another example
            int colon = s.indexOf(':');
            if (colon >= 0 && colon < 24 && !Kana.isJapanese(s.substring(0, colon))) s = s.substring(colon + 1).trim();
            s = s.replaceAll("^[\"'「『*\\s]+|[\"'」』*\\s]+$", "");
            if (!s.isEmpty() && Kana.isJapanese(s)) {
                if (out.length() > 0) out.append('\n');
                out.append(s);
            } else if (out.length() > 0 && !s.isEmpty()) break;   // notes or romaji after the answer
        }
        if (out.length() == 0) return null;
        return out.length() > 3000 ? out.substring(0, 3000) : out.toString();
    }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }

    private Smart() {}
}
