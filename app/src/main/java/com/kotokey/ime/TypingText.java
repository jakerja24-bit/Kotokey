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

    /**
     * Words selected by sliding left from the backspace key, for a slide of {@code dp}. The slide
     * only starts at 40 dp, and the first word needs another 24 dp, so a tap that drifts sideways
     * selects nothing.
     */
    static int backspaceSwipeWords(float dp) {
        if (dp < 40 + 24) return 0;
        return 1 + (int) ((dp - 40 - 24) / 24);
    }

    /** Backspace held this long (ms) starts repeating. A slow tap must stay one letter. */
    static final int BACKSPACE_HOLD_MS = 450;

    /**
     * Delay before the next repeat of a held backspace: slow for the first letters so a short hold
     * removes two or three letters, not half a word, then 60 ms, then 150 ms per whole word.
     */
    static int backspaceRepeatDelay(int repeats, int wordsAfter) {
        if (repeats > wordsAfter) return 150;
        if (repeats < 3) return 160;
        if (repeats < 6) return 110;
        return 60;
    }
}
