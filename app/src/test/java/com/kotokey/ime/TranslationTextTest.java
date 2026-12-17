package com.kotokey.ime;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.*;

public class TranslationTextTest {
    @Test public void translatesTheWholeMessage() {
        assertEquals("Hello! How are you?", TranslationText.activePhrase("Hello! How are you?"));
        assertEquals("I love you.", TranslationText.activePhrase("I love you."));
    }

    @Test public void veryLongTextStartsAtASentence() {
        StringBuilder b = new StringBuilder();
        while (b.length() < TranslationText.MAX_CHARS + 100) b.append("This is one sentence. ");
        String phrase = TranslationText.activePhrase(b.toString());
        assertTrue(phrase.length() <= TranslationText.MAX_CHARS);
        assertTrue(phrase.trim().startsWith("This is one sentence."));
    }

    @Test public void splitsIntoSentencesLosslessly() {
        String text = "Hi! I'm running late, sorry.\nSee you at 7. Is that ok?";
        List<String> p = TranslationText.pieces(text);
        assertEquals(Arrays.asList("Hi! ", "I'm running late, sorry.\n", "See you at 7. ", "Is that ok?"), p);
        assertEquals(text, String.join("", p));
        assertEquals(Arrays.asList("こんにちは。", "元気ですか？"), TranslationText.pieces("こんにちは。元気ですか？"));
    }

    @Test public void keepsNumbersAndAbbreviationsTogether() {
        assertEquals(1, TranslationText.pieces("It costs 3.50 dollars").size());
    }

    @Test public void normalMessagesStayWhole() {
        String s = "I wanted to tell you that the restaurant is open again, and I think we should go this weekend. Are you free?";
        assertEquals(Arrays.asList(s), TranslationText.chunks(s, TranslationText.CHUNK));
    }

    @Test public void longMessagesSplitOnlyBetweenSentences() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 12; i++) b.append("This is sentence number ").append(i).append(", and it has a comma in it. ");
        String text = b.toString();
        List<String> c = TranslationText.chunks(text, TranslationText.CHUNK);
        assertTrue(c.size() >= 2);
        assertEquals(text, String.join("", c));
        for (String chunk : c) {
            assertTrue(chunk.trim().endsWith("."));            // never cut mid-sentence
            assertTrue(chunk.length() <= TranslationText.CHUNK);
        }
    }

    @Test public void joinsTranslations() {
        List<String> orig = Arrays.asList("Hi! ", "How are you?\n", "See you.");
        assertEquals("やあ！元気？\nまたね。", TranslationText.join(orig, new String[] {"やあ！", "元気？", "またね。"}, true));
        assertEquals("Hi! How are you?\nSee you.", TranslationText.join(orig, new String[] {"Hi!", "How are you?", "See you."}, false));
    }

    @Test public void ignoresOneLetter() {
        assertFalse(TranslationText.worthTranslating("I"));
        assertTrue(TranslationText.worthTranslating("I love you."));
    }
}
