package com.kotokey.ime;

import org.junit.Test;
import static org.junit.Assert.*;

public class TranslationTextTest {
    @Test public void keepsPunctuationForTranslation() {
        assertEquals("I love you.", TranslationText.activePhrase("I love you."));
    }
    @Test public void choosesCurrentSentence() {
        assertEquals(" How are you?", TranslationText.activePhrase("Hello! How are you?"));
    }
    @Test public void supportsJapanesePunctuation() {
        assertEquals(" 元気ですか？", TranslationText.activePhrase("こんにちは。 元気ですか？"));
    }
    @Test public void ignoresOneLetter() {
        assertFalse(TranslationText.worthTranslating("I"));
        assertTrue(TranslationText.worthTranslating("I love you."));
    }
}
