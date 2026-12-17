package com.kotokey.ime;

/** Small text helpers for editing gestures (no Android dependencies, unit tested). */
final class TypingText {
    private TypingText() {}

    /** UTF-16 length of the last {@code words} words (and the spaces after them) before the cursor. */
    static int wordsBackLength(String text, int words) {
        if (text == null) return 0;
        int i = text.length();
        for (int w = 0; w < words && i > 0; w++) {
            while (i > 0 && Character.isWhitespace(text.charAt(i - 1))) i--;
            if (i > 0 && isWordChar(text.charAt(i - 1))) {
                while (i > 0 && isWordChar(text.charAt(i - 1))) i--;
            } else if (i > 0) {
                // A run of punctuation/emoji counts as one "word".
                while (i > 0 && !Character.isWhitespace(text.charAt(i - 1)) && !isWordChar(text.charAt(i - 1))) i--;
            }
        }
        return text.length() - i;
    }

    private static boolean isWordChar(char c) { return Character.isLetterOrDigit(c) || c == '\''; }
}
