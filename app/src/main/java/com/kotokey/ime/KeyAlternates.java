package com.kotokey.ime;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Long-press characters, Gboard style: the hint digit/symbol first, then accents. */
final class KeyAlternates {
    private static final Map<String, String[]> ACCENTS = new HashMap<>();
    private static final Map<String, String> HINTS = new HashMap<>();
    static {
        String top = "qwertyuiop", digits = "1234567890";
        for (int i = 0; i < top.length(); i++) HINTS.put(String.valueOf(top.charAt(i)), String.valueOf(digits.charAt(i)));
        String[][] hints = {{"a","@"},{"s","#"},{"d","$"},{"f","_"},{"g","&"},{"h","-"},{"j","+"},{"k","("},{"l",")"},
                {"z","*"},{"x","\""},{"c","'"},{"v",":"},{"b",";"},{"n","!"},{"m","?"}};
        for (String[] h : hints) HINTS.put(h[0], h[1]);
        ACCENTS.put("a", new String[]{"á","à","â","ä","ã","å","æ","ā"});
        ACCENTS.put("c", new String[]{"ç","ć","č"});
        ACCENTS.put("e", new String[]{"é","è","ê","ë","ē","ę"});
        ACCENTS.put("i", new String[]{"í","ì","î","ï","ī"});
        ACCENTS.put("n", new String[]{"ñ","ń"});
        ACCENTS.put("o", new String[]{"ó","ò","ô","ö","õ","ø","œ","ō"});
        ACCENTS.put("s", new String[]{"ß","ś","š"});
        ACCENTS.put("u", new String[]{"ú","ù","û","ü","ū"});
        ACCENTS.put("y", new String[]{"ý","ÿ"});
        ACCENTS.put("z", new String[]{"ž","ź","ż"});
        ACCENTS.put("l", new String[]{"ł"});
        ACCENTS.put("d", new String[]{"ð"});
        ACCENTS.put("t", new String[]{"þ"});
        ACCENTS.put(".", new String[]{",","?","!","'","\"",":",";","-","…"});
        ACCENTS.put(",", new String[]{"'","\"","?","!"});
        ACCENTS.put("-", new String[]{"–","—","_","·"});
        ACCENTS.put("$", new String[]{"¢","€","£","¥","₩","₹"});
        ACCENTS.put("?", new String[]{"¿"});
        ACCENTS.put("!", new String[]{"¡"});
        ACCENTS.put("\"", new String[]{"“","”","«","»"});
        ACCENTS.put("'", new String[]{"‘","’","‚"});
        ACCENTS.put("0", new String[]{"ⁿ","∅"});
        ACCENTS.put("©", new String[]{"®","™"});
        ACCENTS.put("%", new String[]{"‰"});
        ACCENTS.put("1", new String[]{"¹","½","⅓","¼"});
        ACCENTS.put("2", new String[]{"²","⅔"});
        ACCENTS.put("3", new String[]{"³","¾"});
    }

    /** Hint character shown in a key's corner (null if none). */
    static String hint(String key) { return HINTS.get(key); }

    /**
     * @param includeHint    whether the numbers/symbols long-press option is on.
     * @param includeAccents false in Japanese (romaji) mode, where accents make no sense.
     * @return the options, or an empty list. Index 0 is selected by default.
     */
    static List<String> forKey(String key, boolean includeHint, boolean includeAccents, boolean upper) {
        List<String> out = new ArrayList<>();
        String lower = key.toLowerCase(java.util.Locale.ROOT);
        if (includeHint && HINTS.containsKey(lower)) out.add(HINTS.get(lower));
        String[] accents = includeAccents ? ACCENTS.get(lower) : null;
        if (accents != null) for (String a : accents)
            out.add(upper ? a.toUpperCase(java.util.Locale.ROOT) : a);
        return out;
    }
    private KeyAlternates() {}
}
