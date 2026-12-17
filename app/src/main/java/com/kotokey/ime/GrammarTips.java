package com.kotokey.ime;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Tiny dictionary of verified beginner notes. No generated or invented grammar claims. */
final class GrammarTips {
    private static final Map<String,String> TIPS = new HashMap<>();
    static {
        TIPS.put("こんにちは", "こんにちは (konnichiwa) — hello / good afternoon. Final は is pronounced 'wa' here.");
        TIPS.put("ありがとう", "ありがとう (arigatou) — thank you (casual). Add ございます for a polite expression.");
        TIPS.put("おはよう", "おはよう (ohayou) — good morning (casual). Polite: おはようございます.");
        TIPS.put("こんばんは", "こんばんは (konbanwa) — good evening. The final は sounds like 'wa'.");
        TIPS.put("おやすみ", "おやすみ (oyasumi) — good night (casual). Polite: おやすみなさい.");
        TIPS.put("すみません", "すみません (sumimasen) — excuse me / sorry / sometimes thank you, depending on context.");
        TIPS.put("だいすき", "大好き (daisuki) — really like / love. Often used to express affection.");
        TIPS.put("わたし", "私 (watashi) — I / me, a widely usable and relatively neutral pronoun.");
        TIPS.put("hello", "Hello — common English greeting. Japanese varies by situation and time of day.");
        TIPS.put("thank you", "Thank you — Japanese register matters: ありがとう (casual), ありがとうございます (polite).");
    }
    static String explain(String from, String translated) {
        String direct = TIPS.get(from.trim().toLowerCase(Locale.ROOT));
        if (direct != null) return direct;
        direct = TIPS.get(translated.trim().toLowerCase(Locale.ROOT));
        if (direct != null) return direct;
        return "Detailed grammar notes aren't included for this phrase yet. " +
                "ML Kit gives a translation, but tone and context can change the best wording.";
    }
    private GrammarTips() {}
}
