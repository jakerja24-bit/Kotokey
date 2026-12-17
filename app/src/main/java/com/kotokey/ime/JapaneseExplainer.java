package com.kotokey.ime;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Vocabulary and grammar notes built from the offline dictionary: word-by-word breakdowns of
 * Japanese text, conjugation explanations and a few checks for common learner mistakes.
 * Everything here comes from JMdict/KANJIDIC data or the fixed rules below; nothing is generated.
 */
public final class JapaneseExplainer {

    private static final Map<String, String> PARTICLES = new HashMap<>();
    static {
        PARTICLES.put("は", "topic marker (pronounced \"wa\"): as for …");
        PARTICLES.put("が", "subject marker; also \"but\" between clauses");
        PARTICLES.put("を", "object marker (pronounced \"o\"): what the verb acts on");
        PARTICLES.put("に", "to / at / in (a time, place or target)");
        PARTICLES.put("で", "at / in (where something happens); by means of");
        PARTICLES.put("へ", "toward (pronounced \"e\")");
        PARTICLES.put("と", "and (complete lists) / with / quoting");
        PARTICLES.put("の", "'s / of (connects nouns); also softens questions");
        PARTICLES.put("も", "also / too / even");
        PARTICLES.put("か", "question marker; \"or\" between nouns");
        PARTICLES.put("ね", "sentence ending: \"…, right?\" / seeking agreement");
        PARTICLES.put("よ", "sentence ending: emphasis / telling something new");
        PARTICLES.put("から", "from; after a clause: because");
        PARTICLES.put("まで", "until / up to");
        PARTICLES.put("より", "than / from");
        PARTICLES.put("けど", "but / although (casual)");
        PARTICLES.put("けれど", "but / although");
        PARTICLES.put("や", "and (incomplete list: … and so on)");
        PARTICLES.put("な", "sentence ending: feeling, wish or (masculine) emphasis");
        PARTICLES.put("だ", "plain copula: is / am / are");
        PARTICLES.put("です", "polite copula: is / am / are");
    }

    /** A piece of written text and what the dictionary knows about it (match may be null). */
    public static final class Piece {
        public final String text;
        public final JapaneseDictionary.Match match;
        Piece(String text, JapaneseDictionary.Match match) { this.text = text; this.match = match; }
    }

    /** Split written Japanese into dictionary words, longest match first. */
    public static List<Piece> breakdown(String text, JapaneseDictionary dict) {
        List<Piece> out = new ArrayList<>();
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (!Kana.isJapanese(String.valueOf(c))) {
                int j = i + 1;
                while (j < text.length() && !Kana.isJapanese(String.valueOf(text.charAt(j)))) j++;
                out.add(new Piece(text.substring(i, j), null));
                i = j;
                continue;
            }
            JapaneseDictionary.Match found = null;
            int len = 0;
            for (int l = Math.min(10, text.length() - i); l >= 1; l--) {
                String part = text.substring(i, i + l);
                if (!Kana.isJapanese(part.substring(l - 1))) continue;
                List<JapaneseDictionary.Match> m = dict == null ? new ArrayList<>() : dict.analyzeWritten(part);
                if (l > 1 && !m.isEmpty()) { found = m.get(0); len = l; break; }
                if (l == 1) { found = m.isEmpty() ? null : m.get(0); len = 1; }
            }
            // Prefer a known particle over a one-character noun (は "tooth", に "two"…)
            String one = text.substring(i, i + len);
            if (len <= 2 && PARTICLES.containsKey(one)) found = null;
            out.add(new Piece(one, found));
            i += len;
        }
        return out;
    }

    /** A compact one-line note for a word: reading, romaji, meaning, and its conjugation. */
    public static String wordLine(String written, JapaneseDictionary.Match m) {
        String particle = PARTICLES.get(written);
        if (m == null) return particle == null ? null : written + "  — " + particle;
        StringBuilder b = new StringBuilder();
        b.append(written);
        String reading = m.inflected() ? Conjugator.applyEnding(m.entry.reading, firstClass(m.entry), endingOf(m)) : m.entry.reading;
        if (reading == null) reading = m.reading;
        if (!reading.equals(written)) b.append("  ").append(reading);
        b.append(" (").append(Kana.toRomaji(reading)).append(")");
        b.append("  — ").append(shortGloss(m.entry.gloss));
        if (m.inflected()) b.append("\n   ↳ ").append(Conjugator.explain(m.label)).append(" of ").append(m.entry.surface);
        if (m.entry.hasFlag("uk") && Kana.hasKanji(written)) b.append("\n   ↳ usually written in kana: ").append(m.entry.reading);
        String register = register(m.entry);
        if (register != null) b.append("\n   ↳ ").append(register);
        return b.toString();
    }

    private static String firstClass(JapaneseDictionary.Entry e) {
        List<String> c = e.classes();
        return c.isEmpty() ? "" : c.get(0);
    }

    private static String endingOf(JapaneseDictionary.Match m) {
        String cls = firstClass(m.entry);
        for (Conjugator.Form f : Conjugator.forms(cls)) if (f.label.equals(m.label)) return f.ending;
        return "";
    }

    static String register(JapaneseDictionary.Entry e) {
        if (e.hasFlag("hon")) return "honorific (respectful) language";
        if (e.hasFlag("hum")) return "humble language";
        if (e.hasFlag("sl") || e.hasFlag("net")) return "slang";
        if (e.hasFlag("col")) return "colloquial";
        if (e.hasFlag("vulg")) return "vulgar";
        if (e.hasFlag("derog")) return "derogatory";
        if (e.hasFlag("male")) return "mostly used by men";
        if (e.hasFlag("fem")) return "mostly used by women";
        if (e.hasFlag("form")) return "formal / literary";
        return null;
    }

    public static String shortGloss(String gloss) {
        int cut = gloss.indexOf(" / ");
        String first = cut > 0 ? gloss.substring(0, cut) : gloss;
        return first.length() > 70 ? first.substring(0, 67) + "…" : first;
    }

    /** Word-by-word notes for a Japanese sentence (translations, or text you typed). */
    public static String explainText(String text, JapaneseDictionary dict) {
        StringBuilder b = new StringBuilder();
        for (Piece p : breakdown(text, dict)) {
            String line = wordLine(p.text, p.match);
            if (line == null) continue;
            if (b.length() > 0) b.append('\n');
            b.append(line);
        }
        return b.toString();
    }

    /** Notes for a conversion candidate (each word it's made of). */
    public static String explainCandidate(KanaKanjiConverter.Candidate c, JapaneseDictionary dict) {
        StringBuilder b = new StringBuilder();
        if (c.segments == null || c.segments.isEmpty()) {
            b.append(c.text).append(" (").append(Kana.toRomaji(c.reading)).append(")");
            if (!c.text.equals(c.reading)) b.append(Kana.allHiragana(c.reading) && c.text.equals(Kana.toKatakana(c.reading))
                    ? "  — katakana spelling" : "");
            return b.toString();
        }
        for (KanaKanjiConverter.Segment s : c.segments) {
            String line;
            if (s.entry == null) line = PARTICLES.containsKey(s.surface) ? s.surface + "  — " + PARTICLES.get(s.surface) : null;
            else if (PARTICLES.containsKey(s.surface) && (s.entry.hasPos("prt") || s.entry.hasPos("cop"))) line = s.surface + "  — " + PARTICLES.get(s.surface);
            else line = wordLine(s.surface, dict == null ? null : dict.describe(s.reading, s.surface));
            if (line == null && s.entry != null) line = s.surface + "  " + s.reading + "  — " + shortGloss(s.entry.gloss);
            if (line == null) continue;
            if (b.length() > 0) b.append('\n');
            b.append(line);
        }
        return b.toString();
    }

    // ----- Common mistakes ---------------------------------------------------------------------

    public static final class Issue {
        public final String wrong, right, note;
        Issue(String wrong, String right, String note) { this.wrong = wrong; this.right = right; this.note = note; }
    }

    private static final Object[][] RULES = {
        {Pattern.compile("こんにちわ$"), "こんにちは", "The greeting is written こんにちは: the は is the old topic particle, read \"wa\"."},
        {Pattern.compile("こんばんわ$"), "こんばんは", "Written こんばんは: the final は is read \"wa\"."},
        {Pattern.compile("(私|わたし|僕|ぼく|俺|おれ|今日|きょう|これ|それ|あれ|名前|なまえ|彼|かれ|彼女|かのじょ)わ$"), "$1は",
            "The topic particle is written は, even though it's pronounced \"wa\"."},
        {Pattern.compile("(ご飯|ごはん|水|みず|本|ほん|日本語|にほんご|映画|えいが|音楽|おんがく|写真|しゃしん|何|なに)お(食べ|たべ|飲|の|読|よ|見|み|聞|き|勉強|べんきょう|撮|と)$"),
            "$1を$2", "The object particle is written を, even though it's pronounced \"o\"."},
        {Pattern.compile("(私|わたし|僕|俺|学校|がっこう|家|うち|日本|にほん|東京|とうきょう)え(行|い|来|き|帰|かえ)$"), "$1へ$2",
            "\"Toward\" is the particle へ, pronounced \"e\"."},
        {Pattern.compile("(わかり|分かり|読み|よみ|見|み|書き|かき|言い|いい)ずらい$"), "$1づらい",
            "\"Hard to …\" is づらい (from つらい), not ずらい."},
        {Pattern.compile("(少し|すこし|一つ|ひとつ|一人|ひとり)づつ$"), "$1ずつ", "\"… at a time\" is written ずつ."},
        {Pattern.compile("(見|み|来|こ|食べ|たべ|寝|ね|起き|おき)れる$"), "$1られる",
            "Dropping ら (見れる) is common in speech, but the standard potential is 見られる / 食べられる."},
    };

    /** A likely mistake at the end of the text, or null. */
    public static Issue check(String before) {
        if (before == null || before.isEmpty()) return null;
        String tail = before.length() > 40 ? before.substring(before.length() - 40) : before;
        for (Object[] rule : RULES) {
            Matcher m = ((Pattern) rule[0]).matcher(tail);
            if (!m.find()) continue;
            String wrong = m.group();
            String right = m.replaceFirst((String) rule[1]).substring(m.start());
            return new Issue(wrong, right, (String) rule[2]);
        }
        return null;
    }

    private JapaneseExplainer() {}
}
