package com.kotokey.ime;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class AutocorrectTest {
    private static Autocorrect engine() {
        Map<String, Integer> words = new HashMap<>();
        String[] list = {"the", "they", "their", "there", "want", "what", "because", "receive", "hello", "help", "hell",
                "don't", "don", "done", "i'm", "in", "i", "its", "it's", "and", "amd", "tomorrow", "friend", "definitely",
                "world", "you", "your", "keyboard"};
        int[] freq = {80000, 9000, 8000, 9500, 3000, 9000, 2500, 600, 90, 1500, 400, 2500, 60, 1200, 4000, 22000, 9000,
                2200, 4000, 40000, 5, 160, 700, 500, 1800, 30000, 9000, 20};
        for (int i = 0; i < list.length; i++) words.put(list[i], freq[i]);
        Lexicon lexicon = new Lexicon();
        lexicon.build(words, Collections.<String>emptyList());
        return Autocorrect.withDefaultLayout(lexicon);
    }

    private static String fix(Autocorrect ac, String typed) {
        Autocorrect.Result r = ac.decode(typed, null, "", null);
        return r.correction == null ? null : r.correction.word;
    }

    @Test public void fixesCommonSlips() {
        Autocorrect ac = engine();
        assertEquals("the", fix(ac, "teh"));      // swapped letters
        assertEquals("want", fix(ac, "wnat"));
        assertEquals("because", fix(ac, "becuase"));
        assertEquals("receive", fix(ac, "recieve"));
        assertEquals("hello", fix(ac, "helllo"));  // double hit
        assertEquals("hello", fix(ac, "hwllo"));   // neighbouring key
        assertEquals("tomorrow", fix(ac, "tommorow"));
        assertEquals("definitely", fix(ac, "definately")); // spelling, not a slip
        assertEquals("friend", fix(ac, "freind"));
    }

    @Test public void addsApostrophes() {
        Autocorrect ac = engine();
        assertEquals("don't", fix(ac, "dont"));
        assertEquals("i'm", fix(ac, "im"));
        assertEquals("I'm", Autocorrect.display("i'm"));
    }

    @Test public void leavesRealWordsAlone() {
        Autocorrect ac = engine();
        assertNull(fix(ac, "hello"));
        assertNull(fix(ac, "its"));
        assertNull(fix(ac, "their"));
        assertNull(fix(ac, "qzxv"));   // nothing close: keep it
    }

    @Test public void fixesRareWordThatIsAlmostCertainlyASlip() {
        assertEquals("and", fix(engine(), "amd"));
    }

    @Test public void splitsMissedSpace() {
        assertEquals("hello world", fix(engine(), "helloworld"));
    }

    @Test public void touchPointsDecideBetweenNeighbours() {
        Autocorrect ac = engine();
        Map<Character, float[]> keys = Autocorrect.defaultLayout();
        // "thw": the last tap landed on w but right at its border with e.
        List<float[]> taps = new ArrayList<>();
        taps.add(keys.get('t')); taps.add(keys.get('h'));
        float[] w = keys.get('w'), e = keys.get('e');
        taps.add(new float[] {(w[0] + e[0]) / 2 + 0.05f, w[1]});
        Autocorrect.Result r = ac.decode("thw", taps, "", null);
        assertNotNull(r.correction);
        assertEquals("the", r.correction.word);
    }

    @Test public void historyChangesRanking() {
        Autocorrect ac = engine();
        Autocorrect.Result r = ac.decode("thw", null, "", (p, word) -> word.equals("they") ? 6 : 0);
        assertEquals("they", r.candidates.get(0).word);
    }
}
