package com.kotokey.ime;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class GestureTypingTest {
    private static final float W = 100, H = 130;

    private static Map<Character, float[]> layout() {
        String[] rows = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
        Map<Character, float[]> centers = new HashMap<>();
        for (int r = 0; r < rows.length; r++)
            for (int i = 0; i < rows[r].length(); i++)
                centers.put(rows[r].charAt(i), new float[] {W * (i + .5f + (r == 1 ? .5f : r == 2 ? 1.5f : 0)), H * (r + .5f)});
        return centers;
    }

    private static Lexicon lexicon(Map<String, Integer> words) {
        Lexicon lexicon = new Lexicon();
        lexicon.build(words, Collections.<String>emptyList());
        return lexicon;
    }

    private static List<float[]> swipe(Map<Character, float[]> keys, String word, long seed) {
        Random random = new Random(seed);
        List<float[]> path = new ArrayList<>();
        float[] previous = null;
        char last = 0;
        for (char c : word.toCharArray()) {
            if (c == last) continue;
            last = c;
            float[] k = keys.get(c);
            float[] p = {k[0] + (float) random.nextGaussian() * 22, k[1] + (float) random.nextGaussian() * 22};
            if (previous == null) path.add(p);
            else for (int s = 1; s <= 8; s++)
                path.add(new float[] {previous[0] + (p[0] - previous[0]) * s / 8f, previous[1] + (p[1] - previous[1]) * s / 8f});
            previous = p;
        }
        return path;
    }

    @Test public void decodesCommonWords() {
        Map<String, Integer> dictionary = new HashMap<>();
        String[] words = {"hello", "help", "hero", "the", "tie", "you", "your", "love", "live", "good", "god",
                "thanks", "think", "morning", "keyboard", "together", "because", "tomorrow", "japanese"};
        for (int i = 0; i < words.length; i++) dictionary.put(words[i], 1000 - i * 10);
        Lexicon lexicon = lexicon(dictionary);
        Map<Character, float[]> keys = layout();
        GestureTyping decoder = new GestureTyping(keys, W);
        for (String word : new String[] {"hello", "thanks", "morning", "keyboard", "together", "tomorrow", "japanese", "love"}) {
            List<String> result = decoder.decode(swipe(keys, word, word.hashCode()), lexicon, "", null, 3);
            assertFalse("no result for " + word, result.isEmpty());
            assertEquals(word, result.get(0));
        }
    }

    @Test public void personalBoostBreaksTies() {
        Map<String, Integer> dictionary = new HashMap<>();
        dictionary.put("good", 500);
        dictionary.put("god", 500);
        Map<Character, float[]> keys = layout();
        GestureTyping decoder = new GestureTyping(keys, W);
        // g-o-d path: "good" collapses to the same path, so the boost decides.
        Lexicon lexicon = lexicon(dictionary);
        assertEquals("god", decoder.decode(swipe(keys, "god", 7), lexicon, "", (p, w) -> w.equals("god") ? 3 : 0, 2).get(0));
        assertEquals("good", decoder.decode(swipe(keys, "god", 7), lexicon, "", (p, w) -> w.equals("good") ? 3 : 0, 2).get(0));
    }

    @Test public void tooShortPathGivesNothing() {
        Map<String, Integer> dictionary = new HashMap<>();
        dictionary.put("hello", 10);
        GestureTyping decoder = new GestureTyping(layout(), W);
        List<float[]> path = new ArrayList<>();
        path.add(new float[] {10, 10});
        path.add(new float[] {12, 11});
        assertTrue(decoder.decode(path, lexicon(dictionary), "", null, 3).isEmpty());
    }
}
