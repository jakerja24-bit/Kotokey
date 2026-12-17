package com.kotokey.ime;

/** Extracts the current complete sentence/phrase without splitting on each word. */
final class TranslationText {
    private TranslationText() {}

    static String activePhrase(String text) {
        if (text == null || text.isEmpty()) return "";
        int start = 0;
        // A completed sentence followed by whitespace starts a new phrase.
        // Keep punctuation at the end of the current sentence for the model.
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') start = i + 1;
            else if (".!?。！？".indexOf(c) >= 0 && i + 1 < text.length()
                    && Character.isWhitespace(text.charAt(i + 1))) start = i + 1;
        }
        return text.substring(start);
    }

    static boolean worthTranslating(String text) {
        if (text == null) return false;
        String s = text.trim();
        if (s.length() < 2 || s.length() > 240) return false;
        // Avoid noisy translations of a single unfinished Latin letter.
        return !(s.length() == 1 && Character.isLetter(s.charAt(0)));
    }
}
