package com.kotokey.ime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class RomajiKanaTest {
    @Test public void commonPhrases() {
        assertEquals("こんにちは", RomajiKana.convert("konnichiha", true));
        assertEquals("ありがとう", RomajiKana.convert("arigatou", true));
        assertEquals("おはよう", RomajiKana.convert("ohayou", true));
        assertEquals("にほんご", RomajiKana.convert("nihongo", true));
    }
    @Test public void pendingAndGeminateConsonants() {
        assertEquals("k", RomajiKana.convert("k", false));
        assertEquals("か", RomajiKana.convert("ka", false));
        assertEquals("がっこう", RomajiKana.convert("gakkou", true));
        assertEquals("n", RomajiKana.convert("n", false));
        assertEquals("ん", RomajiKana.convert("n", true));
    }
    @Test public void simpleWordSuggestions() {
        assertEquals("the", WordSuggestions.correction("teh"));
        assertNull(WordSuggestions.correction("hello"));
        assertTrue(WordSuggestions.suggestions("morn").contains("morning"));
    }
}
