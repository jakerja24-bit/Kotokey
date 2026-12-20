package com.kotokey.ime;

import android.content.Context;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Translation styles for English → Japanese. ML Kit's offline model writes neutral-polite,
 * pronoun-heavy Japanese ("私は…。私は…。"). These rules make it read like a message:
 * <ul>
 *   <li>subject pronouns that Japanese leaves out are dropped (私は, and あなたは in questions);</li>
 *   <li>every clause gets the same register, not just the last verb
 *       (興奮していますが → 興奮してるけど, 行きますので → 行くから);</li>
 *   <li>sentence endings, remaining pronouns and set phrases follow the chosen style;</li>
 *   <li>feminine endings (わ, のよ, かしら) are never produced.</li>
 * </ul>
 * Verbs are re-conjugated with the dictionary (行きました → 行った). This is a restyle of the
 * model's sentence, not a second translation: word choice stays the model's.
 */
public final class JapaneseStyle {
    public static final String[] KEYS = {"masculine", "neutral", "casual", "polite", "formal", "romantic"};
    public static final String[] NAMES = {
        "Natural masculine (default)", "Neutral", "Casual", "Polite", "Formal", "Romantic"};
    public static final String[] DESCRIPTIONS = {
        "Everyday casual speech for a man: 俺, 君, plain verbs, だ endings",
        "Plain everyday Japanese without gendered words: 私, plain verbs",
        "Friendly casual: plain verbs, softer よ/ね endings",
        "Standard polite です/ます, as you'd use with colleagues or strangers",
        "Business-formal: 私, ございます, 申し訳ありません",
        "Warm and affectionate, for conversations with your girlfriend: 僕/君, ね/よ endings"};

    private static final Map<String, String[]> PHRASES = new LinkedHashMap<>();
    static {
        //                      masculine        neutral          casual           polite              formal                      romantic
        phrase("ありがとうございます", "ありがとう", "ありがとう", "ありがとう", "ありがとうございます", "誠にありがとうございます", "ありがとう");
        phrase("ありがとう", "ありがとう", "ありがとう", "ありがとう", "ありがとうございます", "誠にありがとうございます", "ありがとう");
        phrase("おやすみなさい", "おやすみ", "おやすみ", "おやすみ", "おやすみなさい", "おやすみなさいませ", "おやすみ");
        phrase("おはようございます", "おはよう", "おはよう", "おはよう", "おはようございます", "おはようございます", "おはよう");
        phrase("すみません", "ごめん", "ごめん", "ごめんね", "すみません", "申し訳ありません", "ごめんね");
        phrase("ごめんなさい", "ごめん", "ごめん", "ごめんね", "ごめんなさい", "申し訳ありません", "ごめんね");
        phrase("愛しています", "愛してる", "愛してる", "愛してる", "愛しています", "愛しております", "愛してるよ");
        phrase("大好きです", "大好き", "大好き", "大好きだよ", "大好きです", "大好きです", "大好きだよ");
        phrase("会いたいです", "会いたい", "会いたい", "会いたいな", "会いたいです", "お会いしたいです", "会いたいな");
        phrase("元気ですか", "元気？", "元気？", "元気？", "お元気ですか", "お元気でいらっしゃいますか", "元気？");
        phrase("何をしていますか", "何してる", "何してる", "何してるの", "何をしていますか", "何をなさっていますか", "何してるの");
    }

    private static void phrase(String polite, String... byStyle) { PHRASES.put(polite, byStyle); }

    /** The style to translate in: your choice, or Neutral while it needs Premium you don't have. */
    public static String current(Context context) { return Premium.effectiveStyle(context, chosen(context)); }

    /** The style picked in settings (kept even while Premium is off). */
    public static String chosen(Context context) {
        String s = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)
                .getString("translation_style", "masculine");
        for (String k : KEYS) if (k.equals(s)) return s;
        return "masculine";
    }

    static String rewrite(Context context, String translation, boolean japaneseToEnglish) {
        if (japaneseToEnglish || translation == null) return translation;
        JapaneseDictionary dict = JapaneseEngine.dictionaryIfReady();
        return apply(translation, current(context), dict);
    }

    private static int index(String style) {
        for (int i = 0; i < KEYS.length; i++) if (KEYS[i].equals(style)) return i;
        return 0;
    }

    /** Restyle a Japanese text; {@code dict} may be null (then only phrases and copulas change). */
    public static String apply(String text, String style, JapaneseDictionary dict) {
        if (text == null || text.isEmpty()) return text;
        StringBuilder out = new StringBuilder();
        for (String[] sentence : sentences(text)) out.append(sentence(sentence[0], sentence[1], style, dict));
        return out.toString();
    }

    /** Split into [body, terminator] pairs; the terminator keeps 。！？ and any spaces. */
    static List<String[]> sentences(String text) {
        List<String[]> out = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if ("。！？!?\n".indexOf(c) < 0) continue;
            int end = i + 1;
            while (end < text.length() && "。！？!? 　\n".indexOf(text.charAt(end)) >= 0) end++;
            out.add(new String[] {text.substring(start, i), text.substring(i, end)});
            start = end;
            i = end - 1;
        }
        if (start < text.length()) out.add(new String[] {text.substring(start), ""});
        return out;
    }

    private static boolean plainStyle(String style) {
        return !style.equals("polite") && !style.equals("formal");
    }

    private static String sentence(String body, String end, String style, JapaneseDictionary dict) {
        if (body.isEmpty()) return end;
        int si = index(style);
        String core = dropSubject(body, end);
        String phrase = phraseFor(core, si);
        if (phrase == null && core.endsWith("か")) phrase = phraseFor(core.substring(0, core.length() - 1), si);
        if (phrase != null) {
            if (phrase.endsWith("？")) return phrase + end.replaceFirst("^[？?]", "");
            return phrase + end;
        }
        String result = plainStyle(style)
                ? toPlain(plainClauses(core, style, dict), style, dict) : toPolite(core, style, dict);
        result = pronouns(result, style);
        result = noFeminine(result, style);
        if (style.equals("formal")) result = result.replace("すみません", "申し訳ありません");
        return result + end;
    }

    private static String phraseFor(String body, int styleIndex) {
        String[] row = PHRASES.get(body);
        return row == null ? null : row[styleIndex];
    }

    // ----- Pronoun dropping --------------------------------------------------------------------

    private static final java.util.regex.Pattern FIRST_PERSON_TOPIC =
            java.util.regex.Pattern.compile("^(私|わたし|僕|俺|あたし)(たち|達)?は、?");
    private static final java.util.regex.Pattern SECOND_PERSON_TOPIC =
            java.util.regex.Pattern.compile("^(あなた|君|きみ)は、?");

    /**
     * Japanese leaves out "I" and, in questions, "you" when context makes them clear. ML Kit
     * writes 私は at the start of nearly every sentence; drop it (but keep 私が, 私も, 私の, which
     * carry meaning, and keep the word when nothing else would be left).
     */
    static String dropSubject(String body, String end) {
        java.util.regex.Matcher m = FIRST_PERSON_TOPIC.matcher(body);
        if (m.find() && body.length() - m.end() >= 2) return body.substring(m.end());
        boolean question = end.contains("？") || end.contains("?") || body.endsWith("か");
        m = SECOND_PERSON_TOPIC.matcher(body);
        if (question && m.find() && body.length() - m.end() >= 2) return body.substring(m.end());
        return body;
    }

    // ----- Clause-level register ---------------------------------------------------------------

    private static final java.util.regex.Pattern POLITE_CLAUSE = java.util.regex.Pattern.compile(
            "(ませんでした|ました|ません|ます|でした|です)(が|けれども|けれど|けど|ので|から|し|、)");

    /**
     * Make clauses before the last one plain too: ML Kit keeps them polite
     * (楽しいですが、…), which mixes registers inside one sentence.
     */
    static String plainClauses(String s, String style, JapaneseDictionary dict) {
        java.util.regex.Matcher m = POLITE_CLAUSE.matcher(s);
        StringBuilder out = new StringBuilder();
        int start = 0;
        while (m.find()) {
            if (m.end() >= s.length()) break;       // the final ending is handled by toPlain
            String clause = s.substring(start, m.end(1));
            String plain = plainClause(clause, style, dict);
            if (plain == null) { out.append(s, start, m.end()); start = m.end(); continue; }
            String conj = m.group(2);
            switch (conj) {
                case "が": case "けれども": case "けれど": conj = "けど"; break;
                case "ので": conj = "から"; break;
                default: break;
            }
            out.append(plain).append(conj);
            start = m.end();
        }
        out.append(s.substring(start));
        return out.toString();
    }

    /** One polite clause → plain, with no sentence-final particles; null if not recognised. */
    private static String plainClause(String s, String style, JapaneseDictionary dict) {
        if (s.endsWith("ます") || s.endsWith("ました") || s.endsWith("ません") || s.endsWith("ませんでした")) {
            return replaceFinalVerb(s, dict, true, style);
        }
        String[][] copula = {
            {"ではありませんでした", "じゃなかった"}, {"じゃありませんでした", "じゃなかった"},
            {"ではありません", "じゃない"}, {"じゃありません", "じゃない"}, {"でした", "だった"},
        };
        for (String[] c : copula) if (s.endsWith(c[0])) return s.substring(0, s.length() - c[0].length()) + c[1];
        if (s.endsWith("です")) {
            String before = s.substring(0, s.length() - 2);
            if (endsWithAdjective(before, dict) || before.endsWith("ない") || before.endsWith("たい")
                    || before.endsWith("た")) return before;
            return before + "だ";
        }
        return null;
    }

    // ----- No feminine endings ----------------------------------------------------------------

    /** {@link #noFeminine} for every sentence of a text. */
    static String noFeminineText(String text, String style) {
        StringBuilder out = new StringBuilder();
        for (String[] sentence : sentences(text)) out.append(noFeminine(sentence[0], style)).append(sentence[1]);
        return out.toString();
    }

    /** Feminine sentence endings are not used unless a style asks for them (none does). */
    static String noFeminine(String s, String style) {
        boolean masculine = style.equals("masculine");
        String[][] endings = {
            {"かしら", "かな"}, {"だわね", "だね"}, {"わね", "ね"}, {"わよ", "よ"}, {"だわ", "だ"},
            {"のよね", "よね"}, {"のよ", masculine ? "んだ" : "の"},
        };
        for (String[] e : endings) if (s.endsWith(e[0])) { s = s.substring(0, s.length() - e[0].length()) + e[1]; break; }
        return s.replace("あたし", style.equals("masculine") ? "俺" : style.equals("romantic") ? "僕" : "私");
    }

    // ----- Polite → plain ---------------------------------------------------------------------

    private static String toPlain(String s, String style, JapaneseDictionary dict) {
        // Polite ending + particle (いいですね, 行きますよ, 楽しかったですよね): restyle the
        // ending, keep the particle.
        java.util.regex.Matcher tail = java.util.regex.Pattern
                .compile("(です|ます|ました|ません|でした)(よね|ね|よ)$").matcher(s);
        if (tail.find()) {
            String head = s.substring(0, tail.end(1));
            String plain = plainClause(head, style, dict);
            if (plain != null) {
                return plain + tail.group(2);
            }
        }
        boolean masculine = style.equals("masculine");
        boolean soft = style.equals("casual") || style.equals("romantic");
        // Questions: drop the polite か and let the rising ？ carry it (masculine keeps か for "-か？").
        boolean hadKa = false;
        if (s.endsWith("ますか") || s.endsWith("ですか") || s.endsWith("ましたか") || s.endsWith("でしたか")) {
            s = s.substring(0, s.length() - 1);
            hadKa = true;
        }
        String verb = replaceFinalVerb(s, dict, true, style);
        if (verb != null) {
            if (hadKa) return soft ? verb + "の" : verb;
            if (style.equals("romantic") && verb.endsWith("たい")) return verb + "な";
            return verb;
        }
        String[][] copula = {
            {"ではありませんでした", "じゃなかった"}, {"じゃありませんでした", "じゃなかった"},
            {"ではありません", "じゃない"}, {"じゃありません", "じゃない"},
            {"でしょう", masculine ? "だろう" : "でしょ"}, {"でした", "だった"},
        };
        for (String[] c : copula) {
            if (s.endsWith(c[0])) return s.substring(0, s.length() - c[0].length()) + c[1] + (soft && !hadKa ? "よ" : "");
        }
        if (s.endsWith("です")) {
            String before = s.substring(0, s.length() - 2);
            if (endsWithAdjective(before, dict) || before.endsWith("ない") || before.endsWith("たい")
                    || before.endsWith("た")) {
                // 高いです → 高い, 面白かったです → 面白かった (no だ after adjectives or past forms)
                if (hadKa) return before + (soft ? "の" : "");
                if (soft && before.endsWith("たい")) return before + "な";
                return before + (soft ? "ね" : "");
            }
            if (hadKa) return before;
            return before + (masculine ? "だ" : soft ? "だよ" : "だ");
        }
        if (s.endsWith("ください")) {
            String before = s.substring(0, s.length() - 4);
            if (before.endsWith("て") || before.endsWith("で"))
                return before + (masculine ? "くれ" : style.equals("romantic") ? "ね" : "");
        }
        return hadKa ? s + "か" : s;
    }

    private static boolean endsWithAdjective(String s, JapaneseDictionary dict) {
        if (dict == null || !s.endsWith("い")) return false;
        for (int start = Math.max(0, s.length() - 6); start < s.length() - 1; start++) {
            for (JapaneseDictionary.Match m : dict.analyzeWritten(s.substring(start)))
                if (m.entry.hasPos("adji") || m.entry.hasPos("adjix")) return true;
        }
        return false;
    }

    /**
     * Re-conjugate the verb at the end of the sentence. Returns the whole sentence with the new
     * verb form, or null when the sentence doesn't end in a verb we recognise.
     */
    private static String replaceFinalVerb(String s, JapaneseDictionary dict, boolean plain, String style) {
        if (dict == null) return null;
        for (int start = Math.max(0, s.length() - 12); start < s.length(); start++) {
            String tail = s.substring(start);
            for (JapaneseDictionary.Match m : dict.analyzeWritten(tail)) {
                List<String> classes = m.entry.classes();
                if (classes.isEmpty() || m.entry.hasPos("adji") || m.entry.hasPos("adjix")) continue;
                String target = plain ? plainLabel(m.label, style) : politeLabel(m.label);
                if (target == null) continue;
                String dictForm = dictionaryForm(tail, m, classes.get(0));
                if (dictForm == null) continue;
                String form = Conjugator.conjugate(dictForm, classes.get(0), target);
                if (form == null) continue;
                return s.substring(0, start) + form;
            }
        }
        return null;
    }

    /** The written dictionary form matching the typed spelling (行きました → 行く, not いく). */
    private static String dictionaryForm(String tail, JapaneseDictionary.Match m, String cls) {
        for (Conjugator.Form f : Conjugator.forms(cls)) {
            if (!f.label.equals(m.label)) continue;
            if (tail.endsWith(f.ending)) return tail.substring(0, tail.length() - f.ending.length()) + Conjugator.baseEnding(cls);
            if (cls.equals("vk") && f.ending.length() > 1 && tail.endsWith(f.ending.substring(1)))
                return tail.substring(0, tail.length() - f.ending.length() + 1) + "る";
        }
        return m.entry.surface;
    }

    private static String plainLabel(String label, String style) {
        boolean shortForms = !style.equals("neutral");
        switch (label) {
            case "polite": return "plain";
            case "polite-past": return "past";
            case "polite-neg": return "neg";
            case "polite-neg-past": return "neg-past";
            case "polite-vol": return "vol";
            case "prog-polite": return shortForms ? "prog-short" : "prog";
            case "prog-polite-past": return shortForms ? "prog-short-past" : "prog-past";
            case "pot-polite": return "pot";
            default: return null;
        }
    }

    private static String politeLabel(String label) {
        switch (label) {
            case "plain": return "polite";
            case "past": return "polite-past";
            case "neg": return "polite-neg";
            case "neg-past": return "polite-neg-past";
            case "vol": return "polite-vol";
            case "prog": case "prog-short": return "prog-polite";
            case "prog-past": case "prog-short-past": return "prog-polite-past";
            case "pot": return "pot-polite";
            default: return null;
        }
    }

    // ----- Plain → polite ---------------------------------------------------------------------

    private static String toPolite(String s, String style, JapaneseDictionary dict) {
        if (s.endsWith("です") || s.endsWith("ます") || s.endsWith("でした") || s.endsWith("ました")
                || s.endsWith("ません") || s.endsWith("ましょう") || s.endsWith("ください")) return s;
        if (s.endsWith("だった")) return s.substring(0, s.length() - 3) + "でした";
        if (s.endsWith("だ")) return s.substring(0, s.length() - 1) + "です";
        if (s.endsWith("じゃない")) return s.substring(0, s.length() - 4) + "ではありません";
        String verb = replaceFinalVerb(s, dict, false, style);
        if (verb != null) return verb;
        if (endsWithAdjective(s, dict)) return s + "です";
        return s;
    }

    // ----- Pronouns ---------------------------------------------------------------------------

    private static String pronouns(String s, String style) {
        switch (style) {
            case "masculine":
                return replaceWord(replaceWord(s, "私", "俺"), "あなた", "君");
            case "romantic":
                return replaceWord(replaceWord(s, "私", "僕"), "あなた", "君");
            case "casual":
                return replaceWord(s, "あなた", "君");
            case "formal":
                return replaceWord(replaceWord(replaceWord(s, "僕", "私"), "俺", "私"), "君", "あなた");
            case "polite":
                return replaceWord(replaceWord(s, "俺", "私"), "お前", "あなた");
            default:
                return replaceWord(replaceWord(s, "俺", "私"), "僕", "私");
        }
    }

    /** Replace a pronoun only when a particle follows, so 私立 or 僕達's 僕 aren't touched by accident. */
    private static String replaceWord(String s, String from, String to) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (true) {
            int j = s.indexOf(from, i);
            if (j < 0) { out.append(s.substring(i)); break; }
            int after = j + from.length();
            boolean particle = after < s.length() && "はがのをにもとへ、たち達".indexOf(s.charAt(after)) >= 0
                    || after == s.length();
            boolean start = j == 0 || "、。！？ 「".indexOf(s.charAt(j - 1)) >= 0 || !Kana.isKanji(s.charAt(j - 1));
            out.append(s, i, j).append(particle && start ? to : from);
            i = after;
        }
        return out.toString();
    }

    private JapaneseStyle() {}
}
