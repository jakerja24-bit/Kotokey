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
}
