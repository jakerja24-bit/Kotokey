package com.kotokey.ime;

import java.util.HashMap;
import java.util.Map;

/** Hiragana/katakana helpers and kana → Hepburn romaji (for romaji assistance and learning cards). */
public final class Kana {
    private static final Map<String, String> ROMAJI = new HashMap<>();
    static {
        String[] table = {
            "あa","いi","うu","えe","おo","かka","きki","くku","けke","こko","さsa","しshi","すsu","せse","そso",
            "たta","ちchi","つtsu","てte","とto","なna","にni","ぬnu","ねne","のno","はha","ひhi","ふfu","へhe","ほho",
            "まma","みmi","むmu","めme","もmo","やya","ゆyu","よyo","らra","りri","るru","れre","ろro","わwa","をwo","んn",
            "がga","ぎgi","ぐgu","げge","ごgo","ざza","じji","ずzu","ぜze","ぞzo","だda","ぢji","づzu","でde","どdo",
            "ばba","びbi","ぶbu","べbe","ぼbo","ぱpa","ぴpi","ぷpu","ぺpe","ぽpo","ゔvu",
            "ぁa","ぃi","ぅu","ぇe","ぉo","ゃya","ゅyu","ょyo","ゎwa",
            "きゃkya","きゅkyu","きょkyo","しゃsha","しゅshu","しょsho","ちゃcha","ちゅchu","ちょcho",
            "にゃnya","にゅnyu","にょnyo","ひゃhya","ひゅhyu","ひょhyo","みゃmya","みゅmyu","みょmyo",
            "りゃrya","りゅryu","りょryo","ぎゃgya","ぎゅgyu","ぎょgyo","じゃja","じゅju","じょjo",
            "びゃbya","びゅbyu","びょbyo","ぴゃpya","ぴゅpyu","ぴょpyo","ぢゃja","ぢゅju","ぢょjo",
            "しぇshe","ちぇche","じぇje","ふぁfa","ふぃfi","ふぇfe","ふぉfo","うぃwi","うぇwe","てぃti","でぃdi","とぅtu","どぅdu"
        };
        for (String t : table) {
            int split = t.charAt(1) >= 'a' && t.charAt(1) <= 'z' ? 1 : 2;
            ROMAJI.put(t.substring(0, split), t.substring(split));
        }
    }

    public static boolean isHiragana(char c) { return c >= 'ぁ' && c <= 'ゖ' || c == 'ー'; }
    public static boolean isKatakana(char c) { return c >= 'ァ' && c <= 'ヺ' || c == 'ー'; }
    public static boolean isKanji(char c) { return c >= '一' && c <= '鿿' || c >= '㐀' && c <= '䶿' || c == '々'; }

    public static boolean allHiragana(String s) {
        if (s == null || s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) if (!isHiragana(s.charAt(i))) return false;
        return true;
    }

    public static boolean hasKanji(String s) {
        for (int i = 0; i < s.length(); i++) if (isKanji(s.charAt(i))) return true;
        return false;
    }

    public static boolean isJapanese(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (isHiragana(c) || isKatakana(c) || isKanji(c)) return true;
        }
        return false;
    }

    public static String toKatakana(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'ぁ' && c <= 'ゖ' ? (char) (c + 0x60) : c);
        }
        return b.toString();
    }

    public static String toHiragana(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            b.append(c >= 'ァ' && c <= 'ヶ' ? (char) (c - 0x60) : c);
        }
        return b.toString();
    }

    /** Hepburn romaji for kana text ("きょうは" → "kyouha"; particles are not re-read as "wa"). */
    public static String toRomaji(String kana) {
        String s = toHiragana(kana);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length();) {
            char c = s.charAt(i);
            if (c == 'っ' && i + 1 < s.length()) {
                String next = romajiAt(s, i + 1);
                if (next != null && !next.isEmpty() && "aeiou".indexOf(next.charAt(0)) < 0) {
                    out.append(next.startsWith("ch") ? 't' : next.charAt(0));
                }
                i++; continue;
            }
            if (c == 'ー') {
                if (out.length() > 0) out.append(out.charAt(out.length() - 1));
                i++; continue;
            }
            if (i + 1 < s.length() && ROMAJI.containsKey(s.substring(i, i + 2))) {
                out.append(ROMAJI.get(s.substring(i, i + 2))); i += 2; continue;
            }
            String r = ROMAJI.get(String.valueOf(c));
            if (r == null) { out.append(c); i++; continue; }
            // ん before a vowel or y is written n' so it reads back unambiguously.
            if (c == 'ん' && i + 1 < s.length()) {
                String next = romajiAt(s, i + 1);
                if (next != null && !next.isEmpty() && "aeiouy".indexOf(next.charAt(0)) >= 0) r = "n'";
            }
            out.append(r);
            i++;
        }
        return out.toString();
    }

    private static String romajiAt(String s, int i) {
        if (i + 1 < s.length() && ROMAJI.containsKey(s.substring(i, i + 2))) return ROMAJI.get(s.substring(i, i + 2));
        return ROMAJI.get(String.valueOf(s.charAt(i)));
    }

    private Kana() {}

    /** Flick keyboard's ゛小 key: each press steps a kana through its marked and small forms. */
    private static final String[] MARK_CYCLES = {
        "かが", "きぎ", "くぐ", "けげ", "こご", "さざ", "しじ", "すず", "せぜ", "そぞ",
        "ただ", "ちぢ", "つっづ", "てで", "とど", "はばぱ", "ひびぴ", "ふぶぷ", "へべぺ", "ほぼぽ",
        "あぁ", "いぃ", "うぅゔ", "えぇ", "おぉ", "やゃ", "ゆゅ", "よょ", "わゎ",
    };

    /** The next form of {@code c} (か → が → か, は → ば → ぱ → は, つ → っ → づ), or 0 if none. */
    public static char cycleMark(char c) {
        for (String cycle : MARK_CYCLES) {
            int i = cycle.indexOf(c);
            if (i >= 0) return cycle.charAt((i + 1) % cycle.length());
        }
        return 0;
    }
}
