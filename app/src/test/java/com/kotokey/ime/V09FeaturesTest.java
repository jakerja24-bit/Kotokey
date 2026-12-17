package com.kotokey.ime;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;

import org.junit.BeforeClass;
import org.junit.Test;

/** Flick-keyboard marks, next-word defaults, Smart mode answer cleanup and update tags. */
public class V09FeaturesTest {
    private static JapaneseDictionary dict;

    @BeforeClass public static void load() throws Exception {
        File f = new File("src/main/assets/ja_core.tsv");
        if (!f.exists()) f = new File("app/src/main/assets/ja_core.tsv");
        try (InputStream in = new FileInputStream(f)) { dict = JapaneseDictionary.load(in, "core"); }
    }

    @Test public void kanaMarksCycle() {
        assertEquals('が', Kana.cycleMark('か'));
        assertEquals('か', Kana.cycleMark('が'));
        assertEquals('ば', Kana.cycleMark('は'));
        assertEquals('ぱ', Kana.cycleMark('ば'));
        assertEquals('は', Kana.cycleMark('ぱ'));
        assertEquals('っ', Kana.cycleMark('つ'));
        assertEquals('づ', Kana.cycleMark('っ'));
        assertEquals('ゃ', Kana.cycleMark('や'));
        assertEquals(0, Kana.cycleMark('ん'));
    }

    private static KanaKanjiConverter.Segment last(String kana) {
        List<KanaKanjiConverter.Candidate> c = KanaKanjiConverter.candidates(dict, kana, 5);
        for (KanaKanjiConverter.Candidate x : c) if (x.segments != null && !x.segments.isEmpty())
            return x.segments.get(x.segments.size() - 1);
        return null;
    }

    @Test public void nextWordDefaultsFollowGrammar() {
        KanaKanjiConverter.Segment desu = last("がくせいです");
        assertTrue(Arrays.asList(JapanesePredictor.defaults(desu, desu.surface)).contains("か"));
        KanaKanjiConverter.Segment noun = last("わたし");
        assertTrue(Arrays.asList(JapanesePredictor.defaults(noun, noun.surface)).contains("は"));
        assertTrue(Arrays.asList(JapanesePredictor.defaults(null, "行きます")).contains("か"));
        assertTrue(Arrays.asList(JapanesePredictor.defaults(null, "食べたい")).contains("です"));
        assertTrue(Arrays.asList(JapanesePredictor.defaults(null, "食べて")).contains("ください"));
        assertTrue(Arrays.asList(JapanesePredictor.defaults(null, "。")).contains("今日"));
    }

    @Test public void smartAnswersAreCleaned() {
        assertEquals("今日は何してる？", Smart.cleanJapanese("Natural Japanese: 「今日は何してる？」"));
        assertEquals("ありがとう", Smart.cleanJapanese("Sure!\n\"ありがとう\"\n(arigatou)"));
        assertNull(Smart.cleanJapanese("I can't help with that."));
        assertEquals("遅れてごめん。\n7時に会おう。", Smart.cleanJapanese("Japanese: 遅れてごめん。\n7時に会おう。\n(okurete gomen)"));
    }

    @Test public void releaseTagsGiveBuildNumbers() {
        assertEquals(16, UpdateCheck.parseBuild("build-16"));
        assertEquals(0, UpdateCheck.parseBuild("v1"));
    }

    @Test public void smallAndVoicedVowels() {
        assertArrayEquals(new char[] {'ぅ', 'ゔ', 'う'}, new char[] {Kana.cycleMark('う'), Kana.cycleMark('ぅ'), Kana.cycleMark('ゔ')});
    }
}
