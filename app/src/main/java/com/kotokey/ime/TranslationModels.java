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

    /**
     * Translate a message of any length. Up to {@link TranslationText#CHUNK} characters go in one
     * request for full context; longer text goes in groups of whole sentences (the on-device model
     * drops words from very long input), joined back with the original line breaks.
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
