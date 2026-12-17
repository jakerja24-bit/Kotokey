package com.kotokey.ime;

import org.junit.Test;
import static org.junit.Assert.*;

public class TypingTextTest {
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
