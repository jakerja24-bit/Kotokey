package com.kotokey.ime;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Typeface;
import android.content.Intent;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Japanese learning: spaced-repetition flashcards, an adaptive quiz, kana practice, sentence
 * building, phrases, your saved words, words you've typed, kanji by level and progress stats.
 */
public final class LearnActivity extends Activity {
    private OneUi ui;
    private StudyStore store;
    private TextToSpeech tts;
    private boolean ttsReady;
    private final Random random = new Random();
    private Runnable back;

    private static final String[][] SENTENCES = {
        {"I am a student.", "私は|学生|です"},
        {"This is my book.", "これは|私の|本|です"},
        {"I drink coffee every morning.", "毎朝|コーヒーを|飲みます"},
        {"Where is the station?", "駅は|どこ|ですか"},
        {"I went to Tokyo yesterday.", "昨日|東京に|行きました"},
        {"Let's eat together.", "一緒に|食べましょう"},
        {"I want to study Japanese.", "日本語を|勉強|したいです"},
        {"The weather is nice today.", "今日は|天気が|いいです"},
        {"I don't really understand.", "よく|わかりません"},
        {"Please speak slowly.", "ゆっくり|話して|ください"},
        {"What time is it now?", "今|何時|ですか"},
        {"I like music.", "音楽が|好きです"},
        {"My friend lives in Osaka.", "友達は|大阪に|住んでいます"},
        {"Are you free tomorrow?", "明日は|暇|ですか"},
        {"I'm reading a book in the library.", "図書館で|本を|読んでいます"},
        {"It was really fun.", "本当に|楽しかったです"},
        {"I want to see you.", "あなたに|会いたいです"},
        {"How much is this?", "これは|いくら|ですか"},
        {"I'm going home now.", "今から|家に|帰ります"},
        {"I can't eat meat.", "肉は|食べられません"},
        {"Please wait a little.", "少し|待って|ください"},
        {"I have two cats.", "猫が|二匹|います"},
        {"Japanese is difficult but interesting.", "日本語は|難しいけど|面白いです"},
        {"I bought a new phone.", "新しい|携帯を|買いました"},
        {"Shall we go to the movies on Saturday?", "土曜日に|映画を|見に|行きませんか"},
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        // Android 13+: system Back goes through this callback (Android 16 no longer calls
        // onBackPressed for apps that target it). Sub-pages go back to their parent page.
        if (android.os.Build.VERSION.SDK_INT >= 33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::goBack);
        CrashLog.install(this);
        ui = new OneUi(this);
        setContentView(ui.scroll);
        store = StudyStore.get(this);
        tts = new TextToSpeech(this, status -> {
            ttsReady = status == TextToSpeech.SUCCESS;
            if (ttsReady) tts.setLanguage(Locale.JAPAN);
        });
        ui.header("学  Learn Japanese", "Loading…");
        // The dictionary takes a moment the first time; build the home screen once it's ready.
        new Thread(() -> {
            JapaneseEngine.dictionary(this);
            runOnUiThread(() -> { home(); openRequestedPage(getIntent()); });
        }).start();
        Smart.refresh(this, null);
    }

    @Override protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        if (JapaneseEngine.dictionaryIfReady() != null) openRequestedPage(intent);
    }

    /** From the widget or a reminder: go straight to a page. */
    private void openRequestedPage(android.content.Intent intent) {
        String page = intent == null ? null : intent.getStringExtra("page");
        if (page == null) return;
        intent.removeExtra("page");
        if (page.equals("review") && !store.due().isEmpty()) review();
        // Free plan: stay on the Learn home page rather than showing the Premium page unasked.
        else if (!Premium.isPremium(this)) return;
        else if (page.equals("daily") || page.equals("review")) dailyReview();
        else if (page.equals("chat")) chat();
    }

    @Override protected void onDestroy() {
        WordWidget.updateAll(this);
        if (tts != null) tts.shutdown();
        super.onDestroy();
    }

    @Override public void onBackPressed() { goBack(); }

    private void goBack() {
        if (back != null) { Runnable b = back; back = null; b.run(); }
        else finish();
    }

    private void speak(String text) {
        if (!ttsReady) { Toast.makeText(this, "Japanese text-to-speech isn't ready (check Android's text-to-speech settings)", Toast.LENGTH_SHORT).show(); return; }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "learn");
    }

    private static String levelName(int level) { return KanjiDictionary.Kanji.levelName(level); }

    // ----- Home --------------------------------------------------------------------------------

    private void home() {
        back = null;
        ui.clear();
        int level = store.level();
        int due = store.due().size();
        int streak = store.streak();
        ui.header("学  Learn Japanese", "Level " + levelName(level) + (streak > 0 ? "  ·  🔥 " + streak + "-day streak" : ""));

        ui.card();
        ui.note(due > 0 ? due + " card" + (due == 1 ? "" : "s") + " ready to review."
                : store.all().isEmpty() ? "Start with “Learn new words”, or save words from the keyboard with ☆ in learning mode."
                : "All caught up. New reviews appear as cards come due.");
        ui.button(due > 0 ? "Review " + due + " card" + (due == 1 ? "" : "s") : "Review", this::review);
        ui.button("Learn " + store.newPerDay() + " new " + levelName(level) + " words", () -> learnNew(level));

        List<JapaneseEngine.SeenWord> recent = JapaneseEngine.recentWords(this, 7);
        ui.category("Practice");
        ui.card();
        ui.row(lock("Daily review"), recent.isEmpty() ? "Words from your own conversations · type some Japanese first"
                : recent.size() + " word" + (recent.size() == 1 ? "" : "s") + " you typed this week", premium(this::dailyReview));
        ui.row(lock("Practice chat ✨"), Smart.ready(this) ? "Chat in Japanese with Koto, an on-device AI partner, at your level"
                : "Needs Smart mode (on-device AI) · " + Smart.describe(Smart.status()), premium(this::chat));
        ui.row(lock("Quiz"), "Multiple choice at your level; it moves you up or down as you improve", premium(this::quiz));
        ui.row("Hiragana", "Read the basic and voiced kana", () -> kanaQuiz(false));
        ui.row("Katakana", "Loanwords and names use these", () -> kanaQuiz(true));
        ui.row(lock("Sentence builder"), "Put the words in the right order", premium(() -> sentence(random.nextInt(SENTENCES.length))));
        ui.row("Everyday phrases", "Short phrases with notes, to listen to and save", this::phrases);
        ui.row(lock("Kanji by level"), "Readings, meanings and stroke counts", premium(() -> kanjiLevels()));

        ui.category("Your words");
        ui.card();
        ui.valueRow("Flashcards", "Everything you're studying", String.valueOf(store.all().size()), this::cardList);
        ui.valueRow(lock("Words from your typing"), "Japanese you've typed with KotoKey, to turn into flashcards",
                String.valueOf(JapaneseEngine.seenWords(this).size()), premium(this::typedWords));

        ui.category("Progress");
        ui.card();
        int acc = store.accuracy30();
        ui.note("Reviews today: " + store.reviewsOn(StudyStore.today())
                + "   ·   Total: " + store.totalReviews()
                + "\nAccuracy (30 days): " + (acc < 0 ? "—" : acc + "%")
                + "\nLearned (21+ day interval): " + store.count(null, 0, true) + " of " + store.all().size() + " cards");
        KanjiDictionary k = JapaneseEngine.kanji(this);
        for (int lv : new int[] {5, 4, 3, 1}) {
            int total = k == null ? 0 : k.level(lv).size();
            if (total == 0) continue;
            int learned = store.count("kanji", lv, true);
            int studying = store.count("kanji", lv, false);
            int words = store.count("word", lv, false);
            progress("JLPT " + levelName(lv) + " kanji", learned, studying, total,
                    words > 0 ? words + " " + levelName(lv) + " words in your cards" : null);
        }
        ui.note("Levels are estimated: kanji use KANJIDIC's pre-2010 JLPT lists (old level 2 covers N3 and N2), and word levels come from the hardest kanji in each word.");

        ui.category("Settings");
        ui.card();
        ui.valueRow("Current level", "The quiz adjusts this automatically", levelName(level), this::chooseLevel);
        ui.valueRow("New words per session", null, String.valueOf(store.newPerDay()), () -> {
            String[] opts = {"5", "10", "15", "20", "30"};
            new AlertDialog.Builder(this).setTitle("New words per session").setItems(opts, (d, i) -> {
                store.setNewPerDay(Integer.parseInt(opts[i])); home();
            }).show();
        });
        ui.row("Add a kanji level to flashcards", "Adds the next 10 kanji from your level", () -> {
            int n = store.introduce(StudyStore.kanjiDeck(this, level), 10);
            Toast.makeText(this, n == 0 ? notAdded("You already have every " + levelName(level) + " kanji") : "Added " + n + " kanji", Toast.LENGTH_SHORT).show();
            home();
        });
    }

    /** "Quiz 🔒" when the section needs Premium you don't have. */
    private String lock(String title) { return Premium.isPremium(this) ? title : title + "  🔒"; }

    /** Runs {@code open} with Premium; otherwise opens the Premium page in settings. */
    private Runnable premium(Runnable open) {
        return () -> {
            if (Premium.isPremium(this)) open.run();
            else startActivity(new Intent(this, MainActivity.class).putExtra("open_premium", true));
        };
    }

    /** Why nothing was added: the free plan's limit, or {@code otherwise}. */
    private String notAdded(String otherwise) {
        return store.full() ? "The free plan holds " + Premium.FREE_CARD_LIMIT
                + " flashcards (yours all stay). KotoKey Premium makes it unlimited." : otherwise;
    }

    private void progress(String title, int learned, int studying, int total, String extra) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.addView(ui.text(title + "  ·  " + learned + " learned, " + studying + " studying of " + total, 15, ui.textColor));
        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(Math.max(1, total));
        bar.setProgress(learned);
        bar.setSecondaryProgress(studying);
        box.addView(bar, new LinearLayout.LayoutParams(-1, ui.dp(14)));
        if (extra != null) box.addView(ui.text(extra, 13, ui.summaryColor));
        ui.custom(box);
    }

    private void chooseLevel() {
        String[] names = {"N5 (beginner)", "N4", "N3–N2", "N1 (advanced)"};
        int[] values = {5, 4, 3, 1};
        new AlertDialog.Builder(this).setTitle("Study level").setItems(names, (d, i) -> {
            store.setLevel(values[i]);
            home();
        }).show();
    }

    private void learnNew(int level) {
        List<Srs.Card> deck = StudyStore.vocabularyDeck(this, level);
        int n = store.introduce(deck, store.newPerDay());
        if (n == 0) Toast.makeText(this, notAdded("You've added every " + levelName(level) + " word in the core dictionary. Try the next level."), Toast.LENGTH_LONG).show();
        review();
    }

    // ----- Review (spaced repetition) ----------------------------------------------------------

    private void review() {
        List<Srs.Card> queue = store.due();
        if (queue.isEmpty()) {
            Toast.makeText(this, "Nothing to review right now", Toast.LENGTH_SHORT).show();
            home();
            return;
        }
        showCard(queue, 0, false);
    }

    private void showCard(List<Srs.Card> queue, int reviewed, boolean revealed) {
        back = this::home;
        ui.clear();
        if (queue.isEmpty()) {
            ui.header("Done!", reviewed + " review" + (reviewed == 1 ? "" : "s") + " finished");
            ui.button("Back", this::home);
            return;
        }
        Srs.Card c = queue.get(0);
        ui.header(queue.size() + " left", c.isNew() ? "New card" : "Review");
        ui.card();
        TextView front = ui.text(c.front, c.front.length() <= 4 ? 56 : 36, ui.textColor);
        front.setGravity(Gravity.CENTER);
        front.setPadding(0, ui.dp(24), 0, ui.dp(24));
        ui.custom(front);
        if (!revealed) {
            ui.button("Show answer", () -> showCard(queue, reviewed, true));
            ui.button("🔊 Listen", () -> speak(c.reading.isEmpty() ? c.front : c.reading.split("[ ・、]")[0]));
            return;
        }
        String reading = c.reading;
        String romaji = c.kind.equals("kanji") ? "" : Kana.toRomaji(reading);
        TextView answer = ui.text((reading.isEmpty() || reading.equals(c.front) ? "" : reading + "\n")
                + (romaji.isEmpty() || c.kind.equals("kana") ? "" : romaji + "\n") + c.meaning, 20, ui.textColor);
        answer.setGravity(Gravity.CENTER);
        ui.custom(answer);
        if (c.kind.equals("word")) {
            KanjiDictionary k = JapaneseEngine.kanji(this);
            String kanji = k == null ? "" : k.explainWord(c.front);
            if (!kanji.isEmpty()) ui.note(kanji);
        }
        ui.button("🔊 Listen", () -> speak(c.kind.equals("kanji") ? c.front : c.reading));
        LinearLayout grades = new LinearLayout(this);
        grades.setOrientation(LinearLayout.HORIZONTAL);
        String[] labels = {"Again", "Hard", "Good", "Easy"};
        long today = StudyStore.today();
        for (int g = 0; g < 4; g++) {
            final int grade = g;
            TextView b = ui.pill(labels[g] + "\n" + Srs.preview(c, g, today), () -> {
                store.answer(c, grade);
                List<Srs.Card> rest = new ArrayList<>(queue.subList(1, queue.size()));
                if (grade == Srs.AGAIN) rest.add(c);   // see it again this session
                showCard(rest, reviewed + 1, false);
            }, g == 2);
            b.setTextSize(14);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ui.dp(60), 1);
            lp.setMargins(ui.dp(4), ui.dp(10), ui.dp(4), 0);
            grades.addView(b, lp);
        }
        ui.root.addView(grades);
    }

    // ----- Quiz (adaptive) ---------------------------------------------------------------------

    private void quiz() {
        int level = store.level();
        List<Srs.Card> pool = new ArrayList<>();
        for (Srs.Card c : store.all()) if (!c.kind.equals("kana") && !c.meaning.isEmpty()) pool.add(c);
        List<Srs.Card> deck = StudyStore.vocabularyDeck(this, level);
        pool.addAll(deck.subList(0, Math.min(deck.size(), 150)));
        if (pool.size() < 4) { Toast.makeText(this, "Not enough words yet", Toast.LENGTH_SHORT).show(); return; }
        quizQuestion(pool, 0, 0, level);
    }

    private void quizQuestion(List<Srs.Card> pool, int asked, int right, int startLevel) {
        back = this::home;
        ui.clear();
        if (asked >= 10) {
            int now = store.level();
            ui.header(right + " / 10", now != startLevel ? "Level changed to " + levelName(now) : "Level " + levelName(now));
            ui.button("Another round", this::quiz);
            ui.button("Done", this::home);
            return;
        }
        Srs.Card q = pool.get(random.nextInt(pool.size()));
        boolean reverse = random.nextBoolean();
        List<Srs.Card> options = new ArrayList<>();
        options.add(q);
        int guard = 0;
        while (options.size() < 4 && guard++ < 200) {
            Srs.Card o = pool.get(random.nextInt(pool.size()));
            boolean dup = false;
            for (Srs.Card x : options) if (x.front.equals(o.front) || x.meaning.equals(o.meaning)) dup = true;
            if (!dup) options.add(o);
        }
        Collections.shuffle(options);
        ui.header("Question " + (asked + 1) + " of 10", reverse ? "Which word means this?" : "What does this mean?");
        ui.card();
        TextView prompt = ui.text(reverse ? q.meaning : q.front, reverse ? 22 : 44, ui.textColor);
        prompt.setGravity(Gravity.CENTER);
        prompt.setPadding(0, ui.dp(18), 0, ui.dp(18));
        ui.custom(prompt);
        for (Srs.Card o : options) {
            String label = reverse ? o.front : o.meaning;
            TextView[] holder = new TextView[1];
            holder[0] = ui.button(label, () -> {
                boolean ok = o == q;
                store.recordQuiz(ok);
                if (!ok) {
                    new AlertDialog.Builder(this).setTitle("Not quite")
                            .setMessage(q.front + (q.reading.isEmpty() ? "" : "  " + q.reading) + "\n" + q.meaning)
                            .setPositiveButton("Next", (d, w) -> quizQuestion(pool, asked + 1, right, startLevel))
                            .setOnCancelListener(d -> quizQuestion(pool, asked + 1, right, startLevel)).show();
                } else {
                    Toast.makeText(this, "✓ " + q.front + "  " + q.reading, Toast.LENGTH_SHORT).show();
                    quizQuestion(pool, asked + 1, right + 1, startLevel);
                }
            });
            holder[0].setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
        }
    }

    // ----- Kana ----------------------------------------------------------------------------------

    private void kanaQuiz(boolean katakana) { kanaQuestion(katakana, 0, 0); }

    private void kanaQuestion(boolean katakana, int asked, int right) {
        back = this::home;
        ui.clear();
        List<Srs.Card> deck = StudyStore.kanaDeck(katakana);
        if (asked >= 15) {
            ui.header(right + " / 15", katakana ? "Katakana" : "Hiragana");
            ui.button("Again", () -> kanaQuiz(katakana));
            ui.button("Add all " + (katakana ? "katakana" : "hiragana") + " to flashcards", () -> {
                int n = store.introduce(deck, deck.size());
                Toast.makeText(this, n == 0 ? notAdded("Already in your flashcards") : "Added " + n + " cards", Toast.LENGTH_SHORT).show();
            });
            ui.button("Done", this::home);
            return;
        }
        Srs.Card q = deck.get(random.nextInt(deck.size()));
        List<String> options = new ArrayList<>();
        options.add(q.meaning);
        while (options.size() < 4) {
            String r = deck.get(random.nextInt(deck.size())).meaning;
            if (!options.contains(r)) options.add(r);
        }
        Collections.shuffle(options);
        ui.header((katakana ? "Katakana " : "Hiragana ") + (asked + 1) + " / 15", "How is it read?");
        ui.card();
        TextView prompt = ui.text(q.front, 72, ui.textColor);
        prompt.setGravity(Gravity.CENTER);
        ui.custom(prompt);
        speak(q.reading);
        for (String o : options) {
            ui.button(o, () -> {
                boolean ok = o.equals(q.meaning);
                store.recordAnswer(ok);
                if (!ok) Toast.makeText(this, q.front + " is “" + q.meaning + "”", Toast.LENGTH_SHORT).show();
                kanaQuestion(katakana, asked + 1, right + (ok ? 1 : 0));
            });
        }
    }

    // ----- Sentence builder ---------------------------------------------------------------------

    private void sentence(int index) {
        back = this::home;
        String[] s = SENTENCES[index];
        String[] parts = s[1].split("\\|");
        List<String> shuffled = new ArrayList<>(java.util.Arrays.asList(parts));
        do { Collections.shuffle(shuffled); } while (parts.length > 1 && String.join("", shuffled).equals(String.join("", parts)));
        buildSentence(index, parts, shuffled, new ArrayList<>());
    }

    private void buildSentence(int index, String[] parts, List<String> remaining, List<String> chosen) {
        ui.clear();
        String english = SENTENCES[index][0];
        ui.header("Build the sentence", english);
        ui.card();
        TextView answer = ui.text(chosen.isEmpty() ? "Tap the words in order" : String.join("", chosen), 24,
                chosen.isEmpty() ? ui.summaryColor : ui.textColor);
        answer.setGravity(Gravity.CENTER);
        answer.setPadding(0, ui.dp(16), 0, ui.dp(16));
        ui.custom(answer);
        if (remaining.isEmpty()) {
            String correct = String.join("", parts);
            boolean ok = String.join("", chosen).equals(correct);
            store.recordAnswer(ok);
            ui.note(ok ? "✓ Correct!" : "Correct order: " + correct);
            JapaneseDictionary dict = JapaneseEngine.dictionaryIfReady();
            if (dict != null) ui.note(JapaneseExplainer.explainText(correct, dict));
            ui.button("🔊 Listen", () -> speak(correct));
            ui.button("Next sentence", () -> sentence((index + 1 + random.nextInt(SENTENCES.length - 1)) % SENTENCES.length));
            ui.button("Done", this::home);
            return;
        }
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout row = null;
        int inRow = 0;
        for (String w : remaining) {
            if (row == null || inRow == 3) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                wrap.addView(row);
                inRow = 0;
            }
            TextView chip = ui.pill(w, () -> {
                List<String> rem = new ArrayList<>(remaining);
                rem.remove(w);
                List<String> ch = new ArrayList<>(chosen);
                ch.add(w);
                buildSentence(index, parts, rem, ch);
            }, false);
            chip.setTextSize(18);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ui.dp(52), 1);
            lp.setMargins(ui.dp(4), ui.dp(4), ui.dp(4), ui.dp(4));
            row.addView(chip, lp);
            inRow++;
        }
        ui.root.addView(wrap);
        if (!chosen.isEmpty()) ui.button("Undo", () -> {
            List<String> ch = new ArrayList<>(chosen);
            String last = ch.remove(ch.size() - 1);
            List<String> rem = new ArrayList<>(remaining);
            rem.add(last);
            buildSentence(index, parts, rem, ch);
        });
    }

    // ----- Phrases, cards, typed words, kanji ---------------------------------------------------

    private void phrases() {
        back = this::home;
        ui.clear();
        ui.header("Everyday phrases", "Tap to listen · ☆ to save");
        ui.card();
        for (String[] l : JapaneseLearning.LESSONS) {
            ui.valueRow(l[1] + "   " + l[0], l[2] + " — " + l[3], "☆", () -> {
                boolean added = store.add(new Srs.Card("word", l[1], l[2], l[0], 5, "saved", StudyStore.today()));
                speak(l[1]);
                Toast.makeText(this, added ? "Saved " + l[1] : notAdded("Already saved"), Toast.LENGTH_SHORT).show();
            });
        }
    }

    private void cardList() {
        back = this::home;
        ui.clear();
        List<Srs.Card> all = store.all();
        ui.header("Flashcards", all.size() + " cards · long-press to remove");
        if (all.isEmpty()) { ui.card(); ui.note("No cards yet."); return; }
        ui.card();
        long today = StudyStore.today();
        for (Srs.Card c : all) {
            String when = c.due <= today ? "due" : "in " + (c.due - today) + "d";
            TextView summary = ui.row(c.front + (c.reading.isEmpty() || c.reading.equals(c.front) ? "" : "   " + c.reading),
                    c.meaning + "   ·   " + when + (c.level > 0 ? "   ·   " + levelName(c.level) : ""),
                    () -> speak(c.kind.equals("kanji") ? c.front : c.reading));
            View row = (View) summary.getParent().getParent();
            row.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this).setMessage("Remove " + c.front + " from your flashcards?")
                        .setPositiveButton("Remove", (d, w) -> { store.remove(c.key()); cardList(); })
                        .setNegativeButton("Cancel", null).show();
                return true;
            });
        }
    }

    // ----- Daily review: words from your own conversations -----------------------------------

    private void dailyReview() {
        List<JapaneseEngine.SeenWord> recent = JapaneseEngine.recentWords(this, 7);
        if (recent.size() < 4) recent = JapaneseEngine.seenWords(this);   // older words, if the week was quiet
        if (recent.isEmpty()) {
            back = this::home;
            ui.clear();
            ui.header("Daily review", "From your conversations");
            ui.card();
            ui.note("Type in Japanese with KotoKey (or translate your messages into Japanese) and the words you use show up here each day as a quick quiz.");
            ui.button("Back", this::home);
            return;
        }
        KanjiDictionary k = JapaneseEngine.kanji(this);
        List<Srs.Card> targets = new ArrayList<>();
        for (JapaneseEngine.SeenWord w : recent) {
            if (targets.size() >= 10) break;
            targets.add(new Srs.Card("word", w.surface, w.reading, w.gloss, k == null ? 0 : k.wordLevel(w.surface), "typed", StudyStore.today()));
        }
        Collections.shuffle(targets, random);
        List<Srs.Card> pool = new ArrayList<>(targets);
        List<Srs.Card> deck = StudyStore.vocabularyDeck(this, store.level());
        pool.addAll(deck.subList(0, Math.min(deck.size(), 120)));
        dailyQuestion(targets, pool, 0, 0);
    }

    private void dailyQuestion(List<Srs.Card> targets, List<Srs.Card> pool, int index, int right) {
        back = this::home;
        ui.clear();
        if (index >= targets.size()) {
            ui.header(right + " / " + targets.size(), "Daily review done" + (store.streak() > 0 ? "  ·  🔥 " + store.streak() + "-day streak" : ""));
            ui.card();
            ui.note(right == targets.size() ? "Perfect! These words are sticking." : "Words you missed were added to your flashcards, so they'll come back.");
            ui.button("Done", this::home);
            WordWidget.updateAll(this);
            return;
        }
        Srs.Card q = targets.get(index);
        List<Srs.Card> options = new ArrayList<>();
        options.add(q);
        int guard = 0;
        while (options.size() < 4 && guard++ < 300 && pool.size() > 4) {
            Srs.Card o = pool.get(random.nextInt(pool.size()));
            boolean dup = false;
            for (Srs.Card x : options) if (x.front.equals(o.front) || x.meaning.equals(o.meaning)) dup = true;
            if (!dup) options.add(o);
        }
        Collections.shuffle(options, random);
        ui.header("Word " + (index + 1) + " of " + targets.size(), "You typed this recently · what does it mean?");
        ui.card();
        TextView prompt = ui.text(q.front, q.front.length() <= 4 ? 48 : 34, ui.textColor);
        prompt.setGravity(Gravity.CENTER);
        prompt.setPadding(0, ui.dp(18), 0, ui.dp(6));
        ui.custom(prompt);
        TextView reading = ui.text(q.reading.equals(q.front) ? "" : q.reading, 18, ui.summaryColor);
        reading.setGravity(Gravity.CENTER);
        ui.custom(reading);
        ui.button("🔊 Listen", () -> speak(q.reading));
        for (Srs.Card o : options) {
            TextView b = ui.button(o.meaning, () -> {
                boolean ok = o == q;
                store.recordAnswer(ok);
                if (ok) {
                    Toast.makeText(this, "✓ " + q.front + "  " + Kana.toRomaji(q.reading), Toast.LENGTH_SHORT).show();
                    dailyQuestion(targets, pool, index + 1, right + 1);
                } else {
                    boolean added = store.add(q);
                    new AlertDialog.Builder(this).setTitle("Not quite")
                            .setMessage(q.front + "  " + q.reading + "\n" + q.meaning + (added ? "\n\nAdded to your flashcards." : ""))
                            .setPositiveButton("Next", (d, w) -> dailyQuestion(targets, pool, index + 1, right))
                            .setOnCancelListener(d -> dailyQuestion(targets, pool, index + 1, right)).show();
                }
            });
            b.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
        }
    }

    // ----- Practice chat (Smart mode) ----------------------------------------------------------

    private final List<String[]> chatHistory = new ArrayList<>();
    private String chatTopic = "everyday life";
    private static final String[] TOPICS = {"everyday life", "food", "weekend plans", "hobbies", "travel in Japan",
            "school or work", "ordering at a café", "introducing yourself", "the weather", "shopping"};

    private void chat() {
        back = this::home;
        ui.clear();
        ui.header("Practice chat ✨", "Koto · on-device AI · level " + levelName(store.level()));
        if (!Smart.ready(this)) {
            ui.card();
            ui.note("The practice chat runs on your phone's built-in AI (Gemini Nano), which isn't available here yet.\n\n"
                    + "Status: " + Smart.describe(Smart.status()) + "\n\n"
                    + "Phones with it (for example recent Galaxy S and Pixel models) can turn it on in KotoKey Settings → Smart mode. "
                    + "Meanwhile, the sentence builder and daily review practise the same skills offline.");
            ui.button("Open Smart mode settings", () -> startActivity(new android.content.Intent(this, MainActivity.class)));
            ui.button("Sentence builder instead", () -> sentence(random.nextInt(SENTENCES.length)));
            return;
        }
        ui.card();
        ui.valueRow("Topic", null, chatTopic, () -> new AlertDialog.Builder(this).setTitle("Topic")
                .setItems(TOPICS, (d, i) -> { chatTopic = TOPICS[i]; chatHistory.clear(); chat(); }).show());
        if (chatHistory.isEmpty()) ui.note("Write in Japanese (romaji is fine on the KotoKey keyboard). Koto answers simply, adds the English, and gives a tip when something could be more natural.");
        for (String[] turn : chatHistory) chatBubble(turn[0].equals("learner"), turn[1]);
        android.widget.EditText input = new android.widget.EditText(this);
        input.setHint("こんにちは！");
        input.setTextColor(ui.textColor);
        input.setHintTextColor(ui.summaryColor);
        input.setTextSize(18);
        ui.card();
        ui.custom(input);
        TextView send = ui.button(chatHistory.isEmpty() ? "Start: Koto says hello" : "Send", null);
        send.setOnClickListener(v -> {
            String text = input.getText().toString().trim();
            if (text.isEmpty() && !chatHistory.isEmpty()) return;
            if (text.isEmpty()) text = "(The learner is ready. Greet them and ask an easy first question.)";
            else chatHistory.add(new String[] {"learner", text});
            send.setText("Koto is typing…");
            send.setEnabled(false);
            List<String[]> sent = new ArrayList<>(chatHistory);
            if (chatHistory.isEmpty()) sent.add(new String[] {"learner", text});
            Smart.chat(sent, store.level(), chatTopic, new SmartCallback() {
                @Override public void onResult(String reply) {
                    chatHistory.add(new String[] {"koto", reply.length() > 600 ? reply.substring(0, 600) : reply});
                    chat();
                    ui.scroll.post(() -> ui.scroll.fullScroll(View.FOCUS_DOWN));
                }
                @Override public void onError(String message) {
                    send.setEnabled(true);
                    send.setText("Send");
                    Toast.makeText(LearnActivity.this, "Koto couldn't answer: " + message, Toast.LENGTH_LONG).show();
                }
            });
        });
        if (!chatHistory.isEmpty()) ui.button("New conversation", () -> { chatHistory.clear(); chat(); });
        ui.scroll.post(() -> ui.scroll.fullScroll(View.FOCUS_DOWN));
    }

    private void chatBubble(boolean mine, String text) {
        TextView t = ui.text(text, 17, mine ? 0xffffffff : ui.textColor);
        t.setPadding(ui.dp(14), ui.dp(10), ui.dp(14), ui.dp(10));
        t.setBackground(ui.round(mine ? OneUi.ACCENT : ui.dividerColor, 18));
        t.setTextIsSelectable(true);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(mine ? Gravity.END : Gravity.START);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(mine ? ui.dp(40) : 0, ui.dp(4), mine ? 0 : ui.dp(40), ui.dp(4));
        row.addView(t, lp);
        if (!mine) {
            String japanese = text.split("\n")[0];
            t.setOnClickListener(v -> speak(japanese));
        }
        ui.root.addView(row);
    }

    private void typedWords() {
        back = this::home;
        ui.clear();
        List<JapaneseEngine.SeenWord> words = JapaneseEngine.seenWords(this);
        ui.header("From your typing", "Words you've used in Japanese · tap + to study one");
        if (words.isEmpty()) {
            ui.card();
            ui.note("Type in Japanese with the keyboard and the dictionary words you use collect here (never from password fields).");
            return;
        }
        ui.button("Add all to flashcards", () -> {
            int n = 0;
            KanjiDictionary k = JapaneseEngine.kanji(this);
            for (JapaneseEngine.SeenWord w : words)
                if (store.add(new Srs.Card("word", w.surface, w.reading, w.gloss, k == null ? 0 : k.wordLevel(w.surface), "typed", StudyStore.today()))) n++;
            Toast.makeText(this, "Added " + n + " words", Toast.LENGTH_SHORT).show();
            typedWords();
        });
        ui.card();
        for (JapaneseEngine.SeenWord w : words) {
            boolean have = store.has("word", w.surface);
            ui.valueRow(w.surface + "   " + w.reading, w.gloss + "   ·   used " + w.count + "×", have ? "✓" : "+", () -> {
                if (have) { speak(w.reading); return; }
                KanjiDictionary k = JapaneseEngine.kanji(this);
                store.add(new Srs.Card("word", w.surface, w.reading, w.gloss, k == null ? 0 : k.wordLevel(w.surface), "typed", StudyStore.today()));
                typedWords();
            });
        }
        ui.button("Clear this list", () -> new AlertDialog.Builder(this).setMessage("Forget the words collected from your typing?")
                .setPositiveButton("Clear", (d, w) -> { JapaneseEngine.clearSeen(this); typedWords(); })
                .setNegativeButton("Cancel", null).show());
    }

    private void kanjiLevels() {
        back = this::home;
        ui.clear();
        ui.header("Kanji by level", "Tap a level");
        ui.card();
        KanjiDictionary k = JapaneseEngine.kanji(this);
        for (int lv : new int[] {5, 4, 3, 1}) {
            int n = k == null ? 0 : k.level(lv).size();
            ui.valueRow("JLPT " + levelName(lv), null, n + " kanji", () -> kanjiGrid(lv));
        }
    }

    private void kanjiGrid(int level) {
        back = this::kanjiLevels;
        ui.clear();
        KanjiDictionary k = JapaneseEngine.kanji(this);
        List<KanjiDictionary.Kanji> list = k == null ? new ArrayList<>() : k.level(level);
        ui.header("JLPT " + levelName(level), list.size() + " kanji · most common first");
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        LinearLayout row = null;
        for (int i = 0; i < list.size(); i++) {
            if (i % 6 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                grid.addView(row);
            }
            KanjiDictionary.Kanji kj = list.get(i);
            boolean have = store.has("kanji", String.valueOf(kj.literal));
            TextView cell = ui.pill(String.valueOf(kj.literal), () -> kanjiDetail(kj, level), have);
            cell.setTextSize(24);
            cell.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ui.dp(56), 1);
            lp.setMargins(ui.dp(3), ui.dp(3), ui.dp(3), ui.dp(3));
            row.addView(cell, lp);
        }
        if (row != null) while (row.getChildCount() < 6) row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        ui.root.addView(grid);
    }

    private void kanjiDetail(KanjiDictionary.Kanji kj, int level) {
        String text = kj.describe();
        new AlertDialog.Builder(this).setTitle(String.valueOf(kj.literal)).setMessage(text)
                .setPositiveButton("Add to flashcards", (d, w) -> {
                    String reading = kj.on + (kj.on.isEmpty() || kj.kun.isEmpty() ? "" : " · ") + kj.kun;
                    boolean added = store.add(new Srs.Card("kanji", String.valueOf(kj.literal), reading, kj.meanings, level, "saved", StudyStore.today()));
                    Toast.makeText(this, added ? "Added" : notAdded("Already in your flashcards"), Toast.LENGTH_SHORT).show();
                    kanjiGrid(level);
                })
                .setNeutralButton("🔊", (d, w) -> speak(String.valueOf(kj.literal)))
                .setNegativeButton("Close", null).show();
    }
}
