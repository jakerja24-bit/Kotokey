package com.kotokey.ime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import org.junit.BeforeClass;
import org.junit.Test;

/** Missing apostrophes: "its fine" → "it's fine", but "the dog wants its toy" stays. */
public class ContractionsTest {
    @BeforeClass public static void load() throws Exception { AutocorrectBenchmark.setUp(true); }

    @Test public void nextWordDecides() {
        assertEquals("it's", Contractions.beforeNext("", "its", "fine"));
        assertEquals("It's", Contractions.beforeNext("", "Its", "been"));
        assertEquals("you're", Contractions.beforeNext("", "your", "welcome"));
        assertEquals("you're", Contractions.beforeNext("when", "your", "free"));
        assertEquals("We're", Contractions.beforeNext("", "Were", "going"));
        assertNull(Contractions.beforeNext("wants", "its", "toy"));
        assertNull(Contractions.beforeNext("", "your", "mom"));
        assertNull(Contractions.beforeNext("", "your", "good"));     // "your good friend"
        assertNull(Contractions.beforeNext("they", "were", "going"));
        assertNull(Contractions.beforeNext("", "were", "there"));    // "Were there any left?"
        assertNull(Contractions.beforeNext("", "it's", "fine"));     // already right
    }

    @Test public void previousWordDecides() {
        assertEquals("I'd", Contractions.alone("", "id"));
        assertEquals("I'll", Contractions.alone("ok", "ill"));
        assertEquals("ill", Contractions.alone("feel", "ill"));
        assertEquals("lets", Contractions.alone("he", "lets"));
        assertNull(Contractions.alone("", "lets"));                   // the spelling search makes it "let's"
        assertEquals("ID", Contractions.alone("my", "ID"));
        assertEquals("y'all", Contractions.alone("", "yall"));
        assertEquals("he'd", Contractions.alone("", "hed"));
    }

    @Test public void sentencesComeOutRight() throws Exception {
        List<String> wrong = new ArrayList<>();
        int lines = 0;
        for (String line : Files.readAllLines(Paths.get(AutocorrectBenchmark.EVAL + "contraction_sentences.tsv"), StandardCharsets.UTF_8)) {
            if (line.startsWith("#") || line.trim().isEmpty()) continue;
            String[] p = line.split("\t");
            String got = String.join(" ", AutocorrectBenchmark.finalSentence(p[0].split(" ")));
            lines++;
            if (!got.equalsIgnoreCase(p[1])) wrong.add(p[0] + " → " + got);
        }
        assertEquals("all " + lines + " lines, wrong: " + wrong, 0, wrong.size());
    }
}
