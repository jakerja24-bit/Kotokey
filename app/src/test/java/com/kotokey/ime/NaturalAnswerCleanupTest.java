package com.kotokey.ime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/**
 * The answers below are real outputs of the converted natural-translation model (TinySwallow
 * 1.5B, LiteRT-LM runtime 0.11, run on the dev and held-out sets in CI). Each shows a habit of a
 * small model that {@link TranslationPrompt#clean} must undo before the answer reaches the user.
 */
public class NaturalAnswerCleanupTest {

    @Test public void signOffAboutTranslatingIsDropped() {
        String src = "I finally finished the project I was telling you about. It took way longer than I expected, but I'm really happy with how it turned out.";
        String raw = "プロジェクト、ついに完成したよ。期待以上に時間がかかったけど、すごく満足してる。  Let me know if you need anything else translated!";
        assertEquals("プロジェクト、ついに完成したよ。期待以上に時間がかかったけど、すごく満足してる。",
                TranslationPrompt.clean(raw, src, true));
    }

    @Test public void chatterLeftAloneWhenTheMessageIsAboutTranslation() {
        String src = "This app helps me translate. Let me know if the translation is weird.";
        String raw = "このアプリで翻訳してるんだ。翻訳が変だったら教えてね。";
        assertEquals(raw, TranslationPrompt.clean(raw, src, true));
    }

    @Test public void tooShortOnceChatterIsGoneIsRejected() {
        // "lol no way, that's hilarious" → "わかった！😊 Let's translate this message:" is wrong and
        // nearly empty once cleaned; rejecting it lets the next prompt format try.
        assertNull(TranslationPrompt.clean("わかった！😊    Let's translate this message:",
                "lol no way, that's hilarious", true));
    }

    @Test public void inventedEmojisAreRemovedTypedOnesKept() {
        assertEquals("Seriously? That's awesome!",
                TranslationPrompt.clean("Seriously? That's awesome! 😄", "まじで？やばいね笑", false));
        assertEquals("Can't wait!", TranslationPrompt.clean("Can't wait! 🎉", "楽しみにしてるね！", false));
        assertEquals("ずっと考えちゃってるんだよね。また会えるの楽しみだよ❤️",
                TranslationPrompt.clean("ずっと考えちゃってるんだよね。また会えるの楽しみだよ❤️",
                        "I keep thinking about it. Can't wait to see you again ❤️", true));
        assertEquals("お誕生日おめでとう！🎂🎉",
                TranslationPrep.dropInventedEmojis("お誕生日おめでとう！🎂🎉", "Happy birthday!! 🎂🎉"));
        // Skin tones and joiners stay with an emoji the sender typed.
        assertEquals("いいね👍🏽", TranslationPrep.dropInventedEmojis("いいね👍🏽", "nice 👍🏽"));
    }

    @Test public void markdownEmphasisIsStripped() {
        String out = TranslationPrompt.clean("**\"Oh man, that's right on.\"**", "それなー、マジでそれ", false);
        assertEquals("Oh man, that's right on.", out);
    }

    @Test public void cleanupNeverLosesText() {
        String s = "3.5時間かかった。でも、楽しかった！ほんとに?? うん…";
        assertEquals(s, TranslationPrompt.dropMetaSentences(s));
        String e = "It's 2.5 km away. Mr. Tanaka said hi! See you at 7:30.";
        assertEquals(e, TranslationPrompt.dropMetaSentences(e));
    }

    @Test public void goodAnswersPassUntouched() {
        String[][] ok = {
            {"Are you free this weekend? We could go see the cherry blossoms if the weather's nice.", "週末空いてる？天気良ければ桜見に行かない？"},
            {"lmk when you're free, no rush", "空いてる時教えてくれる？急いでないよ。"},
            {"Break a leg at your presentation tomorrow!", "明日のプレゼン、頑張ってね！"},
        };
        for (String[] c : ok) assertEquals(c[1], TranslationPrompt.clean(c[1], c[0], true));
        String en = TranslationPrompt.clean("Sorry for the delay, the train was down", "遅れてごめん、電車が止まっちゃって💦", false);
        assertEquals("Sorry for the delay, the train was down", en);
        assertFalse(en.contains("💦"));   // put back by the emoji step of the pipeline, not by clean()
        assertTrue(TranslationPrompt.clean("I'm so tired today. I'm going to bed.", "今日めっちゃ疲れたー。もう寝るね", false) != null);
    }

    @Test public void answersBorrowingAnExampleAreCaught() {
        // Both real outputs reuse the prompt's "running about 10 minutes late" example.
        assertTrue(TranslationPrompt.inventsNumbers("わかった、10分くらい遅れるね。", "That doesn't sound right to me."));
        assertTrue(TranslationPrompt.inventsNumbers("わかった！ 10分くらい遅れるよ。ごめんね。", "lol no way, that's hilarious"));
        // Numbers the sender wrote, as digits or words, are fine.
        assertFalse(TranslationPrompt.inventsNumbers("10分後に着くよ", "running late, there in 10"));
        assertFalse(TranslationPrompt.inventsNumbers("10分くらい遅れる", "running ten minutes late"));
        assertFalse(TranslationPrompt.inventsNumbers("I'll be there in 5 minutes", "５分で着く"));
        assertFalse(TranslationPrompt.inventsNumbers("三時に会おう", "let's meet at three"));
        assertFalse(TranslationPrompt.inventsNumbers("申し訳ございません。明日までに資料を送ります。",
                "I apologize for the late reply. I will send the documents by tomorrow."));
    }
}
