package com.kotokey.ime;

import android.content.Context;
import android.content.SharedPreferences;

/** Small offline starter lessons; not a general-purpose Japanese grammar model. */
final class JapaneseLearning {
    private static final String[][] LESSONS = {
        {"Good morning", "おはよう", "ohayou", "Casual greeting. おはようございます is more polite."},
        {"Thank you", "ありがとう", "arigatou", "ありがとうございます is the polite form."},
        {"I'm tired", "疲れた", "tsukareta", "疲れる means to get tired; 疲れた is the past form."},
        {"I want to see you", "会いたい", "aitai", "会う means meet; -たい expresses wanting to do something."},
        {"Good night", "おやすみ", "oyasumi", "おやすみなさい is a more polite form."},
        {"Are you okay?", "大丈夫？", "daijoubu", "A natural casual check-in; 大丈夫ですか is polite."},
        {"See you tomorrow", "また明日", "mata ashita", "また means again; 明日 means tomorrow."},
        {"I understand", "わかった", "wakatta", "Casual past form of わかる; わかりました is polite."},
        {"How was your day?", "今日はどうだった？", "kyou wa dou datta", "今日は means today; どうだった asks how something was."},
        {"I'm going to sleep", "もう寝るね", "mou neru ne", "もう means now/already; 寝る means sleep; ね softens the statement."},
        {"Are you busy?", "忙しい？", "isogashii", "忙しい is an i-adjective; casual questions can use rising intonation."},
        {"Take care", "気をつけてね", "ki wo tsukete ne", "気をつける means to be careful; てね sounds caring."},
        {"See you soon", "また近いうちにね", "mata chikai uchi ni ne", "近いうちに means sometime soon; casual and friendly."},
        {"I want to learn Japanese", "日本語を勉強したい", "nihongo wo benkyou shitai", "を marks the object; したい expresses wanting to do something."}
    };
    static String next(Context c) {
        SharedPreferences p = c.getSharedPreferences("japanese_learning", Context.MODE_PRIVATE);
        int i = p.getInt("lesson", 0) % LESSONS.length;
        String[] lesson = LESSONS[i];
        p.edit().putInt("lesson", i + 1).apply();
        return "Practice " + (i + 1) + "/" + LESSONS.length + "\n" + lesson[0] +
                "\n" + lesson[1] + "  (" + lesson[2] + ")\n" + lesson[3];
    }
    private JapaneseLearning() {}
}
