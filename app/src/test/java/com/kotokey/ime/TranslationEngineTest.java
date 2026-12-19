package com.kotokey.ime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.BeforeClass;
import org.junit.Test;

/**
 * Regression tests for the translation pipeline around the offline model: English clean-up
 * before translation, emoji handling, and the Japanese style layer applied to the kind of
 * sentences ML Kit produces (pronoun-heavy, polite, mixed register).
 *
 * The model itself can't run in unit tests; its quality is measured separately by
 * tools/translation_eval (see docs/TRANSLATION_ENGINE.md).
 */
public class TranslationEngineTest {
    private static JapaneseDictionary dict;

    @BeforeClass public static void load() throws Exception {
        try (InputStream in = new FileInputStream(asset("ja_core.tsv"))) { dict = JapaneseDictionary.load(in, "core"); }
    }

    private static File asset(String name) {
        File f = new File("src/main/assets/" + name);
        return f.exists() ? f : new File("app/src/main/assets/" + name);
    }

    private static File repoFile(String path) {
        File f = new File("../" + path);
        return f.exists() ? f : new File(path);
    }

    private static String en(String s) { return TranslationPrep.normalizeEnglish(s); }
    private static String ja(String s, String style) { return JapaneseStyle.apply(s, style, dict); }

    // ----- English before translation ---------------------------------------------------------

    @Test public void figurativeSoundIsNotAboutHearing() {
        assertEquals("But it still doesn't seem natural.", en("But it still doesn't sound natural."));
        assertEquals("That doesn't seem right.", en("That doesn't sound right."));
        assertEquals("That is good!", en("Sounds good!"));
        assertEquals("That is a good plan.", en("Sounds like a plan."));
        assertEquals("That seems fun.", en("That sounds fun."));
    }

    @Test public void userExampleBecomesMeaningLevelEnglish() {
        String in = "I'm using it to text you and help me learn Japanese. I'm excited that it's working, but it still doesn't sound natural. I have a bunch of features I want to show you the next time we meet.";
        String out = en(in);
        assertTrue(out, out.contains("to message you"));
        assertTrue(out, out.contains("I'm happy that it's working"));
        assertTrue(out, out.contains("doesn't seem natural"));
        assertTrue(out, out.contains("a lot of features"));
    }

    @Test public void shorthandAndTypos() {
        assertEquals("You are going to love this.", en("u r gonna love this."));
        assertEquals("I don't know, maybe tomorrow?", en("idk, maybe tmrw?"));
        assertEquals("I'm definitely coming because I want to see you.", en("im definately coming cuz i wanna see u."));
        assertEquals("What are you doing right now?", en("wyd rn?"));
        assertEquals("It's OK, never mind.", en("its ok, nvm."));
        // Words that only look like shorthand stay.
        assertEquals("She lets me drive. I'm ill.", en("She lets me drive. I'm ill."));
        assertEquals("Its color is blue.", en("Its color is blue."));
    }

    @Test public void idiomsBecomeTheirMeaning() {
        assertEquals("It's raining very hard.", en("It's raining cats and dogs."));
        assertEquals("The test was very easy.", en("The test was a piece of cake."));
        assertEquals("Good luck tomorrow!", en("Break a leg tomorrow!"));
        assertEquals("I'm not feeling well today.", en("I'm under the weather today."));
        assertEquals("Let's decide when the time comes.", en("Let's play it by ear."));
        assertEquals("I'm going to go to bed.", en("I'm gonna hit the sack."));
        assertEquals("Want to spend time together this weekend?", en("Want to hang out this weekend?"));
        assertEquals("Sorry, I'm going to be late.", en("Sorry, I'm running late."));
        assertEquals("I forgot, sorry, my mistake.", en("It slipped my mind, my bad."));
        assertEquals("I can't wait to see you!", en("I'm so excited to see you!"));
        assertEquals("I'm really looking forward to the trip.", en("I'm really excited for the trip."));
    }

    @Test public void everyRuleIsAValidPattern() {
        // Each replacement must compile and only refer to groups that exist (a bad $n crashes at run time).
        StringBuilder all = new StringBuilder();
        for (String s : new String[] {"it still doesn't sound natural", "sounds like a plan", "texting you", "texted me",
                "I'm so excited that", "I am excited for", "I'm beat", "I'm dead lol", "hang out", "hung out", "grab lunch",
                "grab a coffee", "heading home", "cost an arm and a leg", "took a rain check", "pulled an all-nighter",
                "you totally killed it", "killing time", "I'm down for", "low-key", "its a"})
            all.append(s).append(". ");
        assertNotNull(en(all.toString()));
    }

    // ----- Emojis -----------------------------------------------------------------------------

    @Test public void emojisReturnToTheirSentence() {
        TranslationPrep.Prepared p = TranslationPrep.protect("I miss you ❤️. See you soon! 😘", false);
        assertFalse(p.text, p.text.contains("❤"));
        assertEquals("会いたい❤️。またすぐ会おう！😘", TranslationPrep.restore("会いたい。またすぐ会おう！", p).replace("。❤️", "❤️。"));
    }

    @Test public void emojiOnlyMessagesStayAsTheyAre() {
        TranslationPrep.Prepared p = TranslationPrep.protect("😂😂", false);
        assertTrue(p.onlySymbols);
        assertEquals("😂😂", TranslationPrep.restore("", p));
        assertEquals("😂 😂 :)", TranslationPrep.protect("😂 😂 :)", false).text);
    }

    @Test public void laughterOnlyMessagesBecomeTheOtherLanguagesLaugh() {
        // The model guessed "Oh man, that's right on." for 草; the basic engine says "grass".
        assertEquals("lol", TranslationPrep.protect("草", true).text);
        assertEquals("lol", TranslationPrep.protect("ｗｗｗ", true).text);
        assertEquals("笑", TranslationPrep.protect("lol", false).text);
        assertEquals("😂笑", TranslationPrep.protect("lmao 😂", false).text);
        // 草 inside a sentence is still the plant.
        assertFalse(TranslationPrep.protect("庭の草を刈った", true).onlySymbols);
    }

    @Test public void laughterBecomesWarai() {
        TranslationPrep.Prepared p = TranslationPrep.protect("I'm so tired lol, going to bed", false);
        assertEquals("I'm so tired, going to bed", p.text);
        assertEquals("すごく疲れたから寝る笑", TranslationPrep.restore("すごく疲れたから寝る", p));
    }

    @Test public void japaneseLaughterBecomesLol() {
        TranslationPrep.Prepared p = TranslationPrep.protect("それなｗｗｗ", true);
        assertEquals("それな", p.text);
        assertEquals("Exactly lol", TranslationPrep.restore("Exactly", p));
        assertEquals("本当にそうだね", TranslationPrep.normalizeJapanese("それな"));
    }

    @Test public void emojisSurviveWhenSentenceCountChanges() {
        TranslationPrep.Prepared p = TranslationPrep.protect("Good morning ☀️ Did you sleep well? 😊", false);
        String out = TranslationPrep.restore("おはよう、よく眠れた？", p);
        assertTrue(out, out.contains("☀️") && out.contains("😊"));
    }

    // ----- Japanese style layer on ML Kit-style output ----------------------------------------

    /** ML Kit's raw output for the user's example message, approximately. */
    private static final String EXAMPLE_RAW = "私はあなたにメッセージを送り、日本語を学ぶためにそれを使っています。"
            + "私はそれが機能していることを嬉しく思いますが、まだ自然ではありません。"
            + "私は次に会うときにあなたに見せたい機能がたくさんあります。";

    @Test public void noRepeatedPronounsInMasculine() {
        String out = ja(EXAMPLE_RAW, "masculine");
        assertFalse(out, out.contains("俺は"));
        assertFalse(out, out.contains("私は"));
        assertTrue(out, out.contains("君に"));
    }

    @Test public void registerIsConsistentThroughEveryClause() {
        String out = ja(EXAMPLE_RAW, "masculine");
        assertFalse(out, Pattern.compile("(ます|です|ません)").matcher(out).find());
        assertTrue(out, out.contains("嬉しく思うけど"));
        assertTrue(out, out.contains("使ってる"));
        assertEquals("疲れてるから、早く寝る。", ja("私は疲れていますので、早く寝ます。", "masculine"));
        assertEquals("楽しかったけど、疲れた。", ja("楽しかったですが、疲れました。", "casual"));
        assertEquals("雨だけど、行く。", ja("雨ですが、行きます。", "neutral"));
    }

    @Test public void politeStylesStayPolite() {
        String out = ja(EXAMPLE_RAW, "polite");
        assertTrue(out, out.endsWith("あります。"));
        assertFalse(out, out.contains("私は"));
        assertEquals("疲れていますので、早く寝ます。", ja("私は疲れていますので、早く寝ます。", "polite"));
    }

    @Test public void pronounsThatCarryMeaningStay() {
        assertEquals("俺が行く。", ja("私が行きます。", "masculine"));
        assertEquals("俺も行きたい。", ja("私も行きたいです。", "masculine"));
        assertEquals("僕の名前はジェイクだよ。", ja("私の名前はジェイクです。", "romantic"));
        assertEquals("私は。", ja("私は。", "masculine").replace("俺", "私"));   // nothing left to say: keep it
    }

    @Test public void youIsDroppedInQuestionsOnly() {
        assertEquals("明日来る？", ja("あなたは明日来ますか？", "masculine"));
        assertEquals("明日来るの？", ja("あなたは明日来ますか？", "casual"));
        assertEquals("君は本当に優しい。", ja("あなたは本当に優しいです。", "masculine"));
    }

    @Test public void politeEndingsWithParticles() {
        assertEquals("いい天気だね。", ja("いい天気ですね。", "masculine"));
        assertEquals("それはいいね。", ja("それはいいですね。", "neutral"));
        assertEquals("明日行くよ。", ja("明日行きますよ。", "casual"));
    }

    @Test public void neverFeminineEndings() {
        for (String style : JapaneseStyle.KEYS) {
            for (String raw : new String[] {"そうなのよ。", "いい天気だわ。", "どうかしら？", "行くわよ。", "あたしも行く。"}) {
                String out = ja(raw, style);
                assertFalse(style + ": " + out, out.matches("(?s).*(のよ|だわ|かしら|わよ|あたし)[。？！]*$") || out.contains("あたし"));
            }
        }
    }

    @Test public void longConversationMessage() {
        String raw = "私は今日仕事でとても忙しかったです。私は昼ごはんを食べる時間がありませんでしたが、"
                + "私は今は大丈夫です。あなたは今週末何をしますか？私はあなたと映画を見に行きたいです。";
        for (String style : new String[] {"masculine", "neutral", "casual", "romantic"}) {
            String out = ja(raw, style);
            Matcher m = Pattern.compile("(私は|俺は|僕は)").matcher(out);
            int n = 0; while (m.find()) n++;
            assertTrue(style + " repeats the subject: " + out, n <= 1);
            assertFalse(style + " mixes register: " + out, Pattern.compile("(ます|です|ません)[。、？！が]").matcher(out).find());
        }
    }

    @Test public void romanticStaysWarmWithoutFeminineEndings() {
        String out = ja("私はあなたがとても恋しいです。", "romantic");
        assertFalse(out, out.contains("私は"));
        assertFalse(out, out.endsWith("わ。"));
    }

    // ----- AI prompt --------------------------------------------------------------------------

    private static TranslationPrompt prompt() throws Exception {
        return new TranslationPrompt(new String(Files.readAllBytes(asset("translation_prompt.json").toPath()), StandardCharsets.UTF_8));
    }

    @Test public void promptHasEveryStyleAndTheMessage() throws Exception {
        TranslationPrompt p = prompt();
        for (String style : JapaneseStyle.KEYS) {
            String text = p.englishToJapanese("See you tomorrow!", style);
            assertTrue(style, text.contains("English: See you tomorrow!\n"));
            assertTrue(style, text.endsWith("\nJapanese:") || text.endsWith("英語：See you tomorrow!"));
            assertTrue(style, text.contains("feminine"));
        }
        assertTrue(p.japaneseToEnglish("またね").contains("Japanese: またね\n"));
        assertTrue(p.japaneseToEnglish("またね").endsWith("\nEnglish:"));
    }

    @Test public void promptExamplesNeverComeFromTheHeldOutSet() throws Exception {
        String promptJson = new String(Files.readAllBytes(asset("translation_prompt.json").toPath()), StandardCharsets.UTF_8);
        for (String set : new String[] {"tools/translation_eval/heldout_en_ja.json", "tools/translation_eval/heldout_ja_en.json"}) {
            File f = repoFile(set);
            if (!f.exists()) continue;
            JSONArray items = new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8)).getJSONArray("items");
            for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.getJSONObject(i);
                for (String key : new String[] {"en", "ja", "ref"}) {
                    if (!it.has(key)) continue;
                    String v = it.getString(key);
                    if (v.length() > 12) assertFalse("held-out text leaked into the prompt: " + v, promptJson.contains(v));
                }
            }
        }
    }

    @Test public void promptPolicyFromTheDevSetEvaluation() throws Exception {
        TranslationPrompt p = prompt();
        assertEquals(java.util.Arrays.asList("v1", "ja0"), p.policy(true));
        assertEquals(java.util.Arrays.asList("ja0"), p.policy(false));
        String ja0 = p.build("ja0", "I miss u", "romantic", true);
        assertTrue(ja0, ja0.endsWith("英語：I miss u") && ja0.contains("僕"));
        assertTrue(p.build("ja0", "またね", null, false).endsWith("日本語：またね"));
    }

    @Test public void modelAnnotationsAreStripped() {
        // Seen in eval run 3 (TinySwallow): markdown labels and a trailing "(Translation: …)".
        assertEquals("ありがとう！助かった", TranslationPrompt.clean("**Japanese:** ありがとう！助かった", "Thanks! That helped", true));
        assertEquals("本当に行きたいんだけど、忙しくて...", TranslationPrompt.clean("本当に行きたいんだけど、忙しくて...   (Translation: I really want to go, but I'm so busy...)", "I really want to go but I'm busy", true));
    }

    @Test public void copiedPromptExamplesAreRejected() throws Exception {
        TranslationPrompt p = prompt();
        // The 1.5B model answered the user's example message with this prompt example (eval run 1, d01).
        assertTrue(p.copiedExample("ごめん、10分くらい遅れる。", "I'm using it to text you and help me learn Japanese."));
        assertFalse(p.copiedExample("ごめん、10分くらい遅れる。", "Sorry, I'm running about 10 minutes late."));
        assertFalse(p.copiedExample("また明日ね！", "See you tomorrow!"));
        // A message that says the same as an example may get the example's answer: that's right.
        assertFalse(p.copiedExample("ごめん、10分くらい遅れる。", "sorry im running 10 mins late"));
        assertFalse(p.copiedExample("ごめん、10分くらい遅れる。", "Sorry I'm about 10 minutes late"));
        assertFalse(p.copiedExample("もうご飯食べた？", "did u eat yet"));
        // ...but not a different message that only shares a word or two.
        assertTrue(p.copiedExample("ごめん、10分くらい遅れる。", "sorry about that"));
        assertTrue(p.copiedExample("もうご飯食べた？", "Did you see it yet?"));
        // A late message with no number gets no "10分" (seen on a phone, 0.10.5).
        assertTrue(p.copiedExample("申し訳ない、10分くらい遅れる。", "sorry im late"));
    }

    @Test public void cleaningTheModelAnswer() {
        assertEquals("また明日ね！", TranslationPrompt.clean(" Japanese: 「また明日ね！」\nEnglish: next", "See you tomorrow!", true));
        assertNull(TranslationPrompt.clean("See you tomorrow!", "See you tomorrow!", true));          // not Japanese
        assertNull(TranslationPrompt.clean("はい", "I have a lot of features I want to show you the next time we meet.", true));  // dropped content
        assertEquals("See you tomorrow!", TranslationPrompt.clean("See you tomorrow!", "また明日ね！", false));
        assertNull(TranslationPrompt.clean("また明日", "また明日ね！", false));
        // Meta answers seen in the evaluation (TinySwallow, JA→EN)
        assertEquals("Good job today!", TranslationPrompt.clean("Sure thing! Here's the translation:\nGood job today!", "今日もお疲れ様！", false));
        assertNull(TranslationPrompt.clean("Sure thing! Here's the translation:", "今日もお疲れ様！", false));
        assertNull(TranslationPrompt.clean("Please provide the Japanese text message for translation.", "またね", false));
    }
}
