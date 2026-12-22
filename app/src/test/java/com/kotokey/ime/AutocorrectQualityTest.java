package com.kotokey.ime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Autocorrect on the real dictionary and word pairs, through the keyboard's own decision.
 * The numbers are the benchmark's ({@link AutocorrectBenchmark}); the thresholds sit just under
 * what the current engine scores, so a change that makes autocorrect worse fails here.
 */
public class AutocorrectQualityTest {
    @BeforeClass public static void load() throws Exception { AutocorrectBenchmark.setUp(true); }

    private static String fix(String typed) { return AutocorrectBenchmark.finalWord(typed, null, ""); }

    @Test public void benchmarkDoesNotGetWorse() throws Exception {
        AutocorrectBenchmark.Score sim = AutocorrectBenchmark.simulated("src/main/assets/english_bigrams.tsv", 1500, 11);
        assertTrue(sim.toString(), sim.fixRate() >= 82);
        assertEquals(sim.toString(), 100.0, sim.keepRate(), 0.001);   // a correctly typed word is never changed
        AutocorrectBenchmark.Score mis = AutocorrectBenchmark.pairs("dev_misspellings.tsv");
        assertTrue(mis.toString(), mis.fixRate() >= 87);
        AutocorrectBenchmark.Score unknown = AutocorrectBenchmark.unknownValid("dev_unknown_valid.txt");
        assertTrue(unknown.toString(), unknown.keepRate() >= 45);
        AutocorrectBenchmark.Score sentences = AutocorrectBenchmark.sentences("heldout_sentences.tsv", new ArrayList<>());
        assertEquals(sentences.toString(), 100.0, sentences.keepRate(), 0.001);
        assertTrue(sentences.toString(), sentences.fixRate() >= 84);
    }

    /** Space-bar taps that landed on the letter above it, from real texts typed on this keyboard. */
    @Test public void spaceTapOnLetterAboveSpaceSplitsWords() {
        assertEquals("but wouldn't", fix("butnwouldnt"));
        assertEquals("been like", fix("beenclike"));
        assertEquals("this for", fix("tjisnfor"));      // and fixes the misspelt word
        assertEquals("got it", fix("gotnitn"));          // the space was the last tap
        assertEquals("mean the", fix("meancrhe"));
        assertEquals("but it worked", fix("butnutbworked"));
        assertEquals("but I", fix("butbi"));
        assertEquals("put it", fix("putnit"));
        assertEquals("it was fine", fix("itnwasnfine"));
        assertEquals("hello world", fix("helloworld"));  // a missed space, as before
        // Real words and slang stay as typed or get their usual one-word fix.
        assertEquals("canceled", fix("cancled"));
        assertEquals("everything", fix("everthing"));
        for (String w : new String[] {"motherboards", "ringtones", "selectable", "sienna", "plasmid",
                "clearinghouse", "candida", "ambrose", "imma", "tryna", "brandon", "scavenger"})
            assertEquals(w, w, fix(w));
    }

    /** A tap low on the key, toward the space bar, makes reading it as a space cheaper. */
    @Test public void lowTapCountsTowardSpace() {
        java.util.Map<Character, float[]> c = Autocorrect.defaultLayout();
        String typed = "notnpqoer";
        java.util.List<float[]> taps = new ArrayList<>();
        for (char ch : typed.toCharArray()) taps.add(c.get(ch).clone());
        taps.get(3)[1] += 0.6f;     // the "n" landed at the bottom edge of its key
        assertEquals("not power", AutocorrectBenchmark.finalWord(typed, taps, ""));
    }

    @Test public void formsOfDictionaryWordsAreWords() {
        assertEquals("routers", fix("routers"));        // was "reuters"
        assertEquals("organised", fix("organised"));    // British spelling
        assertEquals("colours", fix("colours"));
        assertEquals("camcorders", fix("camcorders"));
        assertEquals("committed", fix("commited"));   // a misspelled form is still fixed
        assertEquals("beginning", fix("begining"));
        assertTrue(!fix("grocerys").equals("grocerys"));   // consonant + y takes -ies: not a real plural
    }

    @Test public void wordsWrittenTogetherStay() {
        String r = fix("cellphone");
        assertTrue(r, r.equals("cellphone") || r.equals("cell phone"));   // never "cellophane"
        assertEquals("everything", fix("everthing"));                     // one cheap edit still fixes
    }

    @Test public void commonSlipsStillFixed() {
        assertEquals("the", fix("teh"));
        assertEquals("because", fix("becuase"));
        assertEquals("definitely", fix("definately"));
        assertEquals("the", fix("th"));
    }

    @Test public void backspaceSlideNeedsADeliberateDrag() {
        assertEquals(0, TypingText.backspaceSwipeWords(28));   // used to select a word here
        assertEquals(0, TypingText.backspaceSwipeWords(60));
        assertEquals(1, TypingText.backspaceSwipeWords(64));
        assertEquals(2, TypingText.backspaceSwipeWords(90));
    }
}
