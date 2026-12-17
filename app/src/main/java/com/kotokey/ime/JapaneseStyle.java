package com.kotokey.ime;

import android.content.Context;
import java.util.LinkedHashMap;
import java.util.Map;

/** Conservative local tone adjustments; never claims full grammatical rewriting. */
final class JapaneseStyle {
    private static final Map<String,String> CASUAL = new LinkedHashMap<>();
    static {
        CASUAL.put("ありがとうございます。", "ありがとう。");
        CASUAL.put("おやすみなさい。", "おやすみ。");
        CASUAL.put("私は疲れています。", "今日は疲れた。");
        CASUAL.put("会いたいです。", "会いたい。");
        CASUAL.put("大好きです。", "大好きだよ。");
        CASUAL.put("元気ですか？", "元気？");
        CASUAL.put("何をしていますか？", "何してる？");
    }
    static String rewrite(Context context, String translation, boolean japaneseToEnglish) {
        if (japaneseToEnglish || translation == null) return translation;
        String style = context.getSharedPreferences("kotokey_appearance", Context.MODE_PRIVATE)
                .getString("japanese_style", "casual");
        if ("polite".equals(style) || "formal".equals(style)) return translation;
        String result = translation;
        for (Map.Entry<String,String> entry : CASUAL.entrySet())
            if (result.equals(entry.getKey())) return entry.getValue();
        // Restrict broad rewrites to sentence-final endings. Arbitrary substring
        // replacements can change meaning, so avoid stripping honorifics or subjects.
        if ("casual".equals(style) || "masculine".equals(style) || "romantic".equals(style)) {
            result = result.replaceAll("です。$", "だよ。")
                    .replaceAll("ですか[？?]$", "？")
                    .replaceAll("しています。$", "してる。")
                    .replaceAll("していますか[？?]$", "してる？")
                    .replaceAll("ません。$", "ないよ。");
            if ("romantic".equals(style) && result.equals("会いたい。")) result = "会いたいな。";
        }
        return result;
    }
    private JapaneseStyle() {}
}
