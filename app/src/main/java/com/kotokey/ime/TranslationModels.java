package com.kotokey.ime;

import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;

/** Small factory, so both language directions use identical model settings. */
final class TranslationModels {
    static final String PREFS = "kotokey_prefs";
    static final String READY = "translation_models_ready";

    static Translator create(boolean englishToJapanese) {
        return Translation.getClient(new TranslatorOptions.Builder()
                .setSourceLanguage(englishToJapanese ? TranslateLanguage.ENGLISH : TranslateLanguage.JAPANESE)
                .setTargetLanguage(englishToJapanese ? TranslateLanguage.JAPANESE : TranslateLanguage.ENGLISH)
                .build());
    }
    private TranslationModels() {}

    /** Result of {@link #translateMessage}: the model's raw text and the finished translation. */
    interface MessageDone { void accept(String basic, String finished); }

    /**
     * The full offline pipeline for one message:
     * shorthand, typo and idiom clean-up ({@link TranslationPrep}) → ML Kit → style rules
     * ({@link JapaneseStyle}) or English polish → emojis put back where they were.
     * {@code done} gets (null, null) if the model failed.
     */
    static void translateMessage(android.content.Context context, Translator translator, String text,
                                 boolean toJapanese, MessageDone done) {
        TranslationPrep.Prepared prepared = TranslationPrep.protect(text, !toJapanese);
        if (prepared.onlySymbols) { done.accept(prepared.text, prepared.text); return; }   // emojis as typed; "草" → "lol"
        String source = toJapanese ? TranslationPrep.normalizeEnglish(prepared.text)
                : TranslationPrep.normalizeJapanese(prepared.text);
        translateLong(translator, source, toJapanese, result -> {
            if (result == null) { done.accept(null, null); return; }
            String styled = toJapanese ? JapaneseStyle.rewrite(context, result, false)
                    : TranslationPrep.polishEnglish(result);
            done.accept(TranslationPrep.restore(result, prepared), TranslationPrep.restore(styled, prepared));
        });
    }

    /**
     * Translate a whole message in one request ({@link TranslationText#CHUNK} covers every message
     * the keyboard translates, so nothing is split and the context stays intact).
     * {@code done} gets the full translation, or null if any piece failed.
     */
    static void translateLong(Translator translator, String text, boolean toJapanese, java.util.function.Consumer<String> done) {
        java.util.List<String> parts = TranslationText.chunks(text, TranslationText.CHUNK);
        String[] results = new String[parts.size()];
        int[] left = {parts.size()};
        boolean[] failed = {false};
        if (parts.isEmpty()) { done.accept(""); return; }
        for (int i = 0; i < parts.size(); i++) {
            final int index = i;
            String part = parts.get(i).trim();
            if (part.isEmpty()) {
                results[i] = "";
                if (--left[0] == 0 && !failed[0]) done.accept(TranslationText.join(parts, results, toJapanese));
                continue;
            }
            translator.translate(part)
                    .addOnSuccessListener(r -> {
                        results[index] = r;
                        if (--left[0] == 0 && !failed[0]) done.accept(TranslationText.join(parts, results, toJapanese));
                    })
                    .addOnFailureListener(e -> {
                        if (!failed[0]) { failed[0] = true; done.accept(null); }
                    });
        }
    }
}
