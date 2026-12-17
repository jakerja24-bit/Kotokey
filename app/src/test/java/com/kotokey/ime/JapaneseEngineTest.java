package com.kotokey.ime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.List;

import org.junit.BeforeClass;
import org.junit.Test;

/** Kana–kanji conversion, conjugation, translation styles and spaced repetition, using the bundled dictionary. */
public class JapaneseEngineTest {
    private static JapaneseDictionary dict;

    @BeforeClass public static void load() throws Exception {
        File f = new File("src/main/assets/ja_core.tsv");
        if (!f.exists()) f = new File("app/src/main/assets/ja_core.tsv");
        try (InputStream in = new FileInputStream(f)) { dict = JapaneseDictionary.load(in, "core"); }
    }

    private static String top(String kana) {
        List<KanaKanjiConverter.Candidate> c = KanaKanjiConverter.candidates(dict, kana, 10);
        return c.isEmpty() ? null : c.get(0).text;
    }

    @Test public void convertsWholePhrases() {
        assertEquals("私は学生です", top("わたしはがくせいです"));
        assertEquals("今日はいい天気ですね", top("きょうはいいてんきですね"));
        assertEquals("日本語を勉強しています", top("にほんごをべんきょうしています"));
        assertEquals("学校に行く", top("がっこうにいく"));
        assertEquals("仕事が終わった", top("しごとがおわった"));
        assertEquals("友達と遊んだ", top("ともだちとあそんだ"));
        assertEquals("東京", top("とうきょう"));
        assertEquals("新幹線", top("しんかんせん"));
    }

    @Test public void offersKanaAndKatakana() {
        List<KanaKanjiConverter.Candidate> c = KanaKanjiConverter.candidates(dict, "てれび", 20);
        boolean kata = false, hira = false;
        for (KanaKanjiConverter.Candidate x : c) { kata |= x.text.equals("テレビ"); hira |= x.text.equals("てれび"); }
        assertTrue(kata);
        assertTrue(hira);
    }

    @Test public void learnsYourChoice() {
        JapaneseDictionary d = dict;
        String before = top("かみ");
        String other = before.equals("紙") ? "髪" : "紙";
        d.learn("かみ", other);
        assertEquals(other, top("かみ"));
        d.forgetChoice("かみ", other);
        assertEquals(before, top("かみ"));
    }

    @Test public void conjugatesAndDeinflects() {
        assertEquals("食べた", Conjugator.conjugate("食べる", "v1", "past"));
        assertEquals("行った", Conjugator.conjugate("行く", "v5ks", "past"));
        assertEquals("書いて", Conjugator.conjugate("書く", "v5k", "te"));
        assertEquals("飲みます", Conjugator.conjugate("飲む", "v5m", "polite"));
        assertEquals("来なかった", Conjugator.conjugate("来る", "vk", "neg-past"));
        assertEquals("勉強した", Conjugator.conjugate("勉強", "vs", "past"));
        assertEquals("寒くない", Conjugator.conjugate("寒い", "adji", "adj-neg"));
        boolean found = false;
        for (JapaneseDictionary.Match m : dict.analyze("たべました"))
            if (m.surface.equals("食べました") && m.label.equals("polite-past")) found = true;
        assertTrue(found);
    }

    @Test public void restylesTranslations() {
        assertEquals("明日東京に行く。", JapaneseStyle.apply("明日東京に行きます。", "masculine", dict));
        assertEquals("昨日映画を見た。", JapaneseStyle.apply("昨日映画を見ました。", "neutral", dict));
        assertEquals("疲れてる。", JapaneseStyle.apply("私は疲れています。", "masculine", dict));   // Japanese drops 私は
        assertEquals("僕の名前はジェイクだよ。", JapaneseStyle.apply("私の名前はジェイクです。", "romantic", dict));
        assertEquals("今日はとても寒い。", JapaneseStyle.apply("今日はとても寒いです。", "masculine", dict));
        assertEquals("それは本当に面白かった。", JapaneseStyle.apply("それは本当に面白かったです。", "neutral", dict));
        assertEquals("彼は来なかった。", JapaneseStyle.apply("彼は来ませんでした。", "casual", dict));
        assertEquals("疲れました。", JapaneseStyle.apply("疲れた。", "polite", dict));
        assertEquals("明日東京に行きます。", JapaneseStyle.apply("明日東京に行きます。", "polite", dict));
        assertEquals("誠にありがとうございます。", JapaneseStyle.apply("ありがとうございます。", "formal", dict));
    }

    @Test public void romaji() {
        assertEquals("kyou", Kana.toRomaji("きょう"));
        assertEquals("gakkou", Kana.toRomaji("がっこう"));
        assertEquals("shin'you", Kana.toRomaji("しんよう"));
        assertEquals("matcha", Kana.toRomaji("まっちゃ"));
        assertEquals("テレビ", Kana.toKatakana("てれび"));
    }

    @Test public void spotsCommonMistakes() {
        JapaneseExplainer.Issue i = JapaneseExplainer.check("こんにちわ");
        assertNotNull(i);
        assertEquals("こんにちは", i.right);
        i = JapaneseExplainer.check("わたしわ");
        assertNotNull(i);
        assertEquals("わたしは", i.right);
        assertNull(JapaneseExplainer.check("こんにちは"));
    }

    @Test public void explainsWords() {
        String notes = JapaneseExplainer.explainText("私は日本語を勉強しています", dict);
        assertTrue(notes, notes.contains("勉強しています"));
        assertTrue(notes, notes.contains("topic marker"));
    }

    @Test public void spacedRepetitionSchedules() {
        Srs.Card c = new Srs.Card("word", "猫", "ねこ", "cat", 5, "saved", 100);
        assertTrue(c.isNew());
        assertEquals(1, Srs.review(c, Srs.GOOD, 100));
        assertEquals(3, Srs.review(c, Srs.GOOD, 101));
        int third = Srs.review(c, Srs.GOOD, 104);
        assertTrue(third >= 7);
        assertEquals(0, Srs.review(c, Srs.AGAIN, 111));
        assertEquals(1, c.lapses);
        assertFalse(c.mature());
        Srs.Card copy = Srs.Card.parse(c.serialize());
        assertNotNull(copy);
        assertEquals(c.key(), copy.key());
        assertEquals(5, Srs.adaptLevel(5, 10, 10));      // too few answers to move
        assertEquals(4, Srs.adaptLevel(5, 20, 19));      // doing well: harder
        assertEquals(5, Srs.adaptLevel(4, 20, 8));       // struggling: easier
    }
}
