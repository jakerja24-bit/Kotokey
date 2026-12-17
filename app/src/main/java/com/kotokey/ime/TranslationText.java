package com.kotokey.ime;

import java.util.ArrayList;
import java.util.List;

/**
 * Chooses what to translate (the whole message before the cursor). Normal messages are
 * translated whole for context; very long ones are split only between sentences.
 */
final class TranslationText {
    private TranslationText() {}

    /** How much text before the cursor is translated. */
    static final int MAX_CHARS = 1500;
    /**
     * Up to this many characters are translated in one request, so the translator sees the
     * whole context. Longer messages are cut only between sentences, into groups this size.
     */
    static final int CHUNK = 300;

    /**
     * The whole message before the cursor. When the field holds more than {@link #MAX_CHARS},
     * start at the first sentence or line boundary inside the window, never mid-word.
     */
    static String activePhrase(String text) {
        if (text == null || text.isEmpty()) return "";
        if (text.length() < MAX_CHARS) return text;
        String window = text.substring(text.length() - MAX_CHARS);
        for (int i = 0; i < window.length() - 1; i++) {
            char c = window.charAt(i);
            if (c == '\n' || "。！？".indexOf(c) >= 0
                    || ".!?".indexOf(c) >= 0 && Character.isWhitespace(window.charAt(i + 1)))
                return window.substring(i + 1);
        }
        int space = window.indexOf(' ');
        return space >= 0 ? window.substring(space + 1) : window;
    }

    static boolean worthTranslating(String text) {
        if (text == null) return false;
        String s = text.trim();
        if (s.length() < 2 || s.length() > MAX_CHARS) return false;
        // Avoid noisy translations of a single unfinished Latin letter.
        return !(s.length() == 1 && Character.isLetter(s.charAt(0)));
    }

    /**
     * Pieces to translate one by one. Each piece is a sentence with the whitespace that follows
     * it, so joining the pieces gives back the original text exactly.
     */
    static List<String> pieces(String text) {
        List<String> out = new ArrayList<>();
        int start = 0, n = text.length();
        for (int i = 0; i < n; i++) {
            char c = text.charAt(i);
            boolean end = c == '\n' || "。！？".indexOf(c) >= 0
                    || ".!?".indexOf(c) >= 0 && (i + 1 == n || Character.isWhitespace(text.charAt(i + 1)) || "\"')”’".indexOf(text.charAt(i + 1)) >= 0);
            if (!end) continue;
            int j = i + 1;
            while (j < n && "\"')”’」』".indexOf(text.charAt(j)) >= 0) j++;
            while (j < n && Character.isWhitespace(text.charAt(j))) j++;
            out.add(text.substring(start, j));
            start = j;
            i = j - 1;
        }
        if (start < n) out.add(text.substring(start));
        return out;
    }

    /**
     * What to send to the translator: the whole text when it fits in {@link #CHUNK}, otherwise
     * consecutive whole sentences grouped up to that size (a sentence is never cut). Joining
     * the chunks gives back the original text exactly.
     */
    static List<String> chunks(String text, int max) {
        List<String> out = new ArrayList<>();
        if (text.trim().length() <= max) { out.add(text); return out; }
        StringBuilder current = new StringBuilder();
        for (String sentence : pieces(text)) {
            boolean breakHere = current.length() > 0
                    && (current.length() + sentence.length() > max || current.toString().endsWith("\n\n"));
            if (breakHere) { out.add(current.toString()); current.setLength(0); }
            current.append(sentence);
        }
        if (current.length() > 0) out.add(current.toString());
        return out;
    }

    /**
     * Join translated pieces. Line breaks from the original are kept; otherwise Japanese
     * sentences join directly and English ones with a space.
     */
    static String join(List<String> originals, String[] translated, boolean toJapanese) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < translated.length; i++) {
            String t = translated[i] == null ? "" : translated[i].trim();
            if (t.isEmpty()) continue;
            if (b.length() > 0) {
                String prev = originals.get(i - 1);
                int nl = 0;
                for (int k = prev.length() - 1; k >= 0 && Character.isWhitespace(prev.charAt(k)); k--) if (prev.charAt(k) == '\n') nl++;
                if (nl > 0) b.append(nl > 1 ? "\n\n" : "\n");
                else if (!toJapanese) b.append(' ');
                else if (b.charAt(b.length() - 1) == ',') b.setCharAt(b.length() - 1, '、');
            }
            b.append(t);
        }
        return b.toString();
    }
}
