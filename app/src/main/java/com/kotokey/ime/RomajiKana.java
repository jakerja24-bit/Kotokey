package com.kotokey.ime;

import java.util.HashMap;
import java.util.Map;

/**
 * Predictable romanization-to-hiragana input for the first version.
 * Keeps partial consonants visible ("k" -> "か" after "a").
 * Does not attempt kanji conversion.
 */
public final class RomajiKana {
    private static final Map<String, String> MAP = new HashMap<>();
    static {
        add("a あ,i い,u う,e え,o お");
        add("ka か,ki き,ku く,ke け,ko こ,sa さ,shi し,si し,su す,se せ,so そ");
        add("ta た,chi ち,ti ち,tsu つ,tu つ,te て,to と,na な,ni に,nu ぬ,ne ね,no の");
        add("ha は,hi ひ,fu ふ,hu ふ,he へ,ho ほ,ma ま,mi み,mu む,me め,mo も");
        add("ya や,yu ゆ,yo よ,ra ら,ri り,ru る,re れ,ro ろ,wa わ,wo を,nn ん");
        add("ga が,gi ぎ,gu ぐ,ge げ,go ご,za ざ,ji じ,zi じ,zu ず,ze ぜ,zo ぞ");
        add("da だ,di ぢ,du づ,de で,do ど,ba ば,bi び,bu ぶ,be べ,bo ぼ");
        add("pa ぱ,pi ぴ,pu ぷ,pe ぺ,po ぽ,vu ゔ");
        add("kya きゃ,kyu きゅ,kyo きょ,sha しゃ,shu しゅ,sho しょ,sya しゃ,syu しゅ,syo しょ");
        add("cha ちゃ,chu ちゅ,cho ちょ,tya ちゃ,tyu ちゅ,tyo ちょ,nya にゃ,nyu にゅ,nyo にょ");
        add("hya ひゃ,hyu ひゅ,hyo ひょ,mya みゃ,myu みゅ,myo みょ,rya りゃ,ryu りゅ,ryo りょ");
        add("gya ぎゃ,gyu ぎゅ,gyo ぎょ,ja じゃ,ju じゅ,jo じょ,jya じゃ,jyu じゅ,jyo じょ");
        add("bya びゃ,byu びゅ,byo びょ,pya ぴゃ,pyu ぴゅ,pyo ぴょ");
        add("fa ふぁ,fi ふぃ,fe ふぇ,fo ふぉ,wi うぃ,we うぇ,ye いぇ");
        add("tsa つぁ,tsi つぃ,tse つぇ,tso つぉ,che ちぇ,she しぇ,je じぇ");
        add("la ぁ,li ぃ,lu ぅ,le ぇ,lo ぉ,xa ぁ,xi ぃ,xu ぅ,xe ぇ,xo ぉ");
        add("lya ゃ,lyu ゅ,lyo ょ,xya ゃ,xyu ゅ,xyo ょ,ltu っ,xtu っ,ltsu っ");
    }

    private static void add(String defs) {
        for (String entry : defs.split(",")) {
            String[] pair = entry.trim().split("\\s+", 2);
            if (pair.length == 2) MAP.put(pair[0], pair[1]);
        }
    }

    private static boolean consonant(char c) {
        return c >= 'a' && c <= 'z' && "aeiou".indexOf(c) == -1;
    }

    public static String convert(String raw, boolean finalizeWord) {
        String s = raw.toLowerCase(java.util.Locale.ROOT);
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < s.length();) {
            char c = s.charAt(i);
            // Doubling a consonant (except n) yields a small tsu.
            if (i + 1 < s.length() && c == s.charAt(i + 1) && consonant(c) && c != 'n') {
                result.append('っ'); i++; continue;
            }
            // A single n before another consonant (except y) is pronounced ん.
            if (c == 'n' && i + 1 < s.length()) {
                char next = s.charAt(i + 1);
                if (next == '\'' || next == 'n') {
                    result.append('ん'); i += 2; // 'nn' before a vowel needs to keep second n.
                    if (next == 'n' && i < s.length() && "aeiouy".indexOf(s.charAt(i)) >= 0) i--;
                    continue;
                }
                if (consonant(next) && next != 'y') {
                    result.append('ん'); i++; continue;
                }
            }
            if (c == 'n' && i == s.length() - 1 && finalizeWord) {
                result.append('ん'); i++; continue;
            }
            String converted = null;
            int count = 0;
            for (int len = Math.min(4, s.length() - i); len > 0; len--) {
                String candidate = MAP.get(s.substring(i, i + len));
                if (candidate != null) { converted = candidate; count = len; break; }
            }
            if (converted != null) { result.append(converted); i += count; }
            else { result.append(c); i++; }
        }
        return result.toString();
    }
    private RomajiKana() {}
}
