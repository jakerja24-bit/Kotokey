package com.kotokey.ime;

import org.junit.Test;
import static org.junit.Assert.*;

public class TypingTextTest {
    @Test public void heldBackspaceStartsSlowly() {
        // A 0.7 s press removes only one or two letters after the first, not half a word.
        int t = TypingText.BACKSPACE_HOLD_MS, letters = 1;
        while (t + TypingText.backspaceRepeatDelay(letters, 45) <= 700) { t += TypingText.backspaceRepeatDelay(letters, 45); letters++; }
        assertTrue("letters " + letters, letters <= 2);
        assertEquals(60, TypingText.backspaceRepeatDelay(10, 45));
        assertEquals(150, TypingText.backspaceRepeatDelay(46, 45));
    }

    @Test public void deletesLastWordWithTrailingSpace() {
        assertEquals("world ".length(), TypingText.wordsBackLength("hello world ", 1));
    }
    @Test public void deletesSeveralWords() {
        assertEquals("hello world".length(), TypingText.wordsBackLength("hello world", 2));
    }
    @Test public void keepsContractionsTogether() {
        assertEquals("don't".length(), TypingText.wordsBackLength("I don't", 1));
    }
    @Test public void punctuationRunIsOneWord() {
        assertEquals("?!".length(), TypingText.wordsBackLength("what?!", 1));
    }
    @Test public void emptyText() {
        assertEquals(0, TypingText.wordsBackLength("", 3));
    }
}
