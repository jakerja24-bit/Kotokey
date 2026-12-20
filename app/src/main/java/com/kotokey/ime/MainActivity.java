package com.kotokey.ime;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.nl.translate.Translator;

/**
 * KotoKey settings, laid out like Samsung's One UI: a main list of sections, each opening its own page.
 * Covers setup, typing, Japanese and dictionary packs, translation, learning, appearance,
 * clipboard & voice, and privacy.
 */
public final class MainActivity extends Activity {
    private static final int PICK_BACKGROUND = 72;
    private static final int MIC_REQUEST = 73;
    private static final int NOTIFY_REQUEST = 74;
    private static final int EXPORT_BACKUP = 75;
    private static final int IMPORT_BACKUP = 76;
    private OneUi ui;
    private SharedPreferences appearance;
    private Translator enJa, jaEn;
    private Runnable back;
    private Runnable current;
    private TextView modelStatus;
    private final Runnable japanese = this::japanesePage;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        // Android 13+: system Back goes through this callback (Android 16 no longer calls
        // onBackPressed for apps that target it). Sub-pages go back to their parent page.
        if (android.os.Build.VERSION.SDK_INT >= 33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::goBack);
        CrashLog.install(this);
        appearance = getSharedPreferences("appearance", MODE_PRIVATE);
        ui = new OneUi(this);
        setContentView(ui.scroll);
        JapaneseEngine.warmUp(this);
        Smart.refresh(this, () -> { if (back == null && current != null) current.run(); });
        main();
        handleIntent(getIntent());
        // Daily update check; the main page shows a banner when a newer build is out.
        if (BuildConfig.GITHUB_UPDATES)
            UpdateCheck.checkIfDue(this, (newer, name, url, error) -> { if (newer && back == null) main(); });
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent != null && intent.getBooleanExtra("request_microphone", false)) requestMicrophone();
        if (intent != null && intent.getBooleanExtra("open_premium", false)) {
            intent.removeExtra("open_premium");
            page(this::premiumPage, true);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        PlayBilling.refreshIfStale(this);
        if (current != null) current.run();   // refresh setup status after visiting Android settings
    }

    @Override public void onBackPressed() { goBack(); }

    private void goBack() {
        if (back != null) { Runnable b = back; back = null; b.run(); }
        else finish();
    }

    private void page(Runnable builder, boolean sub) {
        premiumShowing = false;
        current = builder;
        back = sub ? this::main : null;
        builder.run();
    }

    // ----- Main list --------------------------------------------------------------------------

    private void main() {
        premiumShowing = false;
        current = this::main;
        back = null;
        ui.clear();
        ui.header("KotoKey", "English ↔ 日本語 keyboard");

        boolean enabled = isEnabled(), selected = isDefault(), models = modelsReady();
        if (!enabled || !selected || !models) {
            ui.category("Get started");
            ui.card();
            ui.valueRow("1. Turn on KotoKey", "In Android's keyboard list", enabled ? "On ✓" : "Open",
                    () -> startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
            ui.valueRow("2. Make it your keyboard", "Choose KotoKey in the picker", selected ? "Selected ✓" : "Choose", () -> {
                InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.showInputMethodPicker();
            });
            ui.valueRow("3. Download translation", "English ⇄ Japanese models, once, over Wi-Fi", models ? "Done ✓" : "Download",
                    () -> page(this::translationPage, true));
        }

        updateBanner();
        smartBanner();

        ui.card();
        boolean premium = Premium.isPremium(this);
        ui.row(premium ? "KotoKey Premium ✓" : "KotoKey Premium",
                !BuildConfig.PREMIUM_GATED ? (Premium.simulateFree(this) ? "Previewing the free plan" : "Everything is unlocked in this build")
                        : premium ? "Thank you! Manage your subscription"
                        : "All translation styles, unlimited learning and themes", () -> page(this::premiumPage, true));
        ui.card();
        ui.row("Smart mode ✨", Smart.describe(Smart.status()) , () -> page(this::smartPage, true));
        ui.row("Natural translation model", NaturalModel.supported() ? NaturalModel.describe(this)
                : "Needs Android 12 or newer", () -> page(this::naturalPage, true));
        ui.row("Typing", "Glide typing, autocorrect, auto-capitals, gestures", () -> page(this::typingPage, true));
        ui.row("Japanese & dictionaries", "Kana–kanji conversion, offline dictionary packs", () -> page(japanese, true));
        ui.row("Translation", "Live translation, translation style, floating bubble", () -> page(this::translationPage, true));
        ui.row("Learn Japanese", "Flashcards, quizzes, progress, learning mode", () -> page(this::learningPage, true));
        ui.card();
        ui.row("Theme & layout", "Colours, key height, number row, animations, sounds", () -> page(this::appearancePage, true));
        ui.row("Clipboard & voice", "Clipboard history, pinned items, voice typing", () -> page(this::clipboardPage, true));
        ui.row("Backup & restore", "Save flashcards, learned words and settings to a file", () -> page(this::backupPage, true));
        ui.row("About, updates & help", "Version, update check, report a problem, privacy", () -> page(this::aboutPage, true));

        ui.category("Try it");
        EditText trial = new EditText(this);
        trial.setTextColor(ui.textColor);
        trial.setHintTextColor(ui.summaryColor);
        trial.setTextSize(17);
        trial.setMinLines(3);
        trial.setHint("Tap here and try typing…");
        trial.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        trial.setBackground(null);
        ui.card();
        ui.custom(trial);
    }

    // ----- Typing -----------------------------------------------------------------------------

    private void typingPage() {
        ui.clear();
        ui.header("Typing", null);
        ui.card();
        toggle("Glide typing", "Slide across letters to type a word", "glide", true);
        toggle("Show glide trail", null, "glidetrail", true);
        toggle("Auto-correction", "Fixes slips using where you touched, word frequency and your history", "autocorrect", true);
        toggle("Auto-capitalization", null, "autocap", true);
        toggle("Double-tap space for period", null, "doublespace", true);
        toggle("Space-bar cursor & swipe-delete", "Slide on space to move the cursor; slide left from ⌫ to delete words", "gestures", true);
        toggle("Long-press for symbols", "Hints on letter keys; hold for numbers and accents", "longpress", true);
        toggle("Key popup on press", null, "popups", true);
        ui.category("Touch accuracy");
        ui.card();
        ui.note("Touch zones learn where your fingers land on each key as you type words correctly, so the keyboard gets more accurate for you over time.");
        ui.row("Reset touch calibration", null, () -> {
            getSharedPreferences("touch_model_v1", MODE_PRIVATE).edit().clear().apply();
            Toast.makeText(this, "Touch calibration reset", Toast.LENGTH_SHORT).show();
        });
        ui.card();
        ui.note("Tips: double-tap ⇧ for caps lock. Tap the left suggestion to keep exactly what you typed; long-press a suggestion to forget it. ☺ opens emoji; long-press ☺ or the space bar for Android's keyboard picker.");
    }

    // ----- Japanese ---------------------------------------------------------------------------

    private void japanesePage() {
        ui.clear();
        ui.header("Japanese", "Type romaji, get かな and 漢字");
        ui.card();
        ui.note("Switch to Japanese with 🌐. Type in romaji (nihongo → にほんご); the candidate bar offers kanji, katakana and predictions. "
                + "Space steps through candidates, Enter keeps what's shown, ▾ shows them all. Long-press a candidate for its meaning. "
                + "Choices you make come first next time.");
        String layout = appearance.getString("ja_layout", "qwerty");
        ui.valueRow("Romaji keyboard (QWERTY)", "Type nihongo → にほんご", "qwerty".equals(layout) ? "✓" : "", () -> {
            appearance.edit().putString("ja_layout", "qwerty").apply(); japanesePage(); });
        ui.valueRow("Flick keyboard (12-key かな)", "Tap あ, or flick ← い ↑ う → え ↓ お; ゛小 adds marks and small kana", "flick".equals(layout) ? "✓" : "", () -> {
            appearance.edit().putString("ja_layout", "flick").apply(); japanesePage(); });
        toggle("Next-word suggestions", "After you pick a conversion, suggest what usually follows (は, を, です…) and learn from your sentences", "ja_predict", true);
        ui.note("Editing a conversion: tap ▾, then tap one part (文節) of the sentence to change just that word.");
        ui.row("Forget my conversion choices", "Back to the dictionary's own ranking", () -> {
            JapaneseEngine.clearChoices(this);
            JapanesePredictor.clear(this);
            Toast.makeText(this, "Conversion choices cleared", Toast.LENGTH_SHORT).show();
        });

        ui.category("Offline dictionaries");
        ui.card();
        ui.valueRow("Core Japanese dictionary", "15,000 most common words and 2,387 everyday kanji · built in", "Installed", null);
        for (DictionaryPacks.Pack p : DictionaryPacks.PACKS) packRow(p);
        ui.card();
        ui.note("Packs download once from KotoKey's GitHub repository and then work offline. Remove one any time to free space. "
                + "Dictionary data: JMdict, JMnedict and KANJIDIC2 by the Electronic Dictionary Research and Development Group (CC BY-SA 4.0). "
                + "Conversion ranking uses word costs from Google's open-source Mozc dictionary (IPAdic).");
    }

    private void packRow(DictionaryPacks.Pack p) {
        String size = p.sizeKb >= 1024 ? String.format(java.util.Locale.US, "%.1f MB", p.sizeKb / 1024.0) : p.sizeKb + " KB";
        boolean installed = DictionaryPacks.installed(this, p.id);
        String summary = p.description + "\n" + (installed ? DictionaryPacks.installedSummary(this, p.id) : "Download " + size);
        TextView[] value = new TextView[1];
        value[0] = ui.valueRow(p.title, summary, installed ? "Remove" : "Install", () -> {
            if (DictionaryPacks.installed(this, p.id)) {
                new AlertDialog.Builder(this).setTitle("Remove " + p.title + "?")
                        .setMessage("You can install it again later.")
                        .setPositiveButton("Remove", (d, w) -> { DictionaryPacks.remove(this, p); japanesePage(); })
                        .setNegativeButton("Cancel", null).show();
                return;
            }
            if (value[0].getText().toString().startsWith("…")) return;
            value[0].setText("…");
            DictionaryPacks.install(this, p, (status, done, ok) -> {
                value[0].setText(done ? (ok ? "Remove" : "Retry") : "…");
                Toast.makeText(this, p.title + ": " + status, done ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
                if (done && ok && current == japanese) japanesePage();
            });
        });
    }

    // ----- Translation ------------------------------------------------------------------------

    private void translationPage() {
        ui.clear();
        ui.header("Translation", "On your phone, after a one-time download");
        ui.card();
        modelStatus = ui.note(modelsReady() ? "English ⇄ Japanese models downloaded ✓" : "Translation models not downloaded yet");
        ui.row("Download translation models", "About 60 MB over Wi-Fi; kept when you update KotoKey", this::downloadModels);
        toggle("Translation bar", "Shows a live translation above the keys; tap it to replace your text", "translation", true);

        ui.category("Translation style (English → Japanese)");
        ui.card();
        String style = JapaneseStyle.current(this);
        for (int i = 0; i < JapaneseStyle.KEYS.length; i++) {
            final String key = JapaneseStyle.KEYS[i];
            boolean allowed = Premium.styleAllowed(this, key);
            ui.valueRow(JapaneseStyle.NAMES[i], JapaneseStyle.DESCRIPTIONS[i], key.equals(style) ? "✓" : allowed ? "" : "🔒", () -> {
                if (!allowed) { page(this::premiumPage, true); return; }
                appearance.edit().putString("translation_style", key).apply();
                translationPage();
            });
        }
        if (!Premium.styleAllowed(this, JapaneseStyle.chosen(this)))
            ui.note("You chose " + JapaneseStyle.NAMES[Math.max(0, java.util.Arrays.asList(JapaneseStyle.KEYS).indexOf(JapaneseStyle.chosen(this)))]
                    + ", a Premium style, so translations use Neutral for now. Your choice comes back with Premium.");
        ui.note("The offline model writes neutral-polite Japanese; the style then adjusts endings, pronouns and set phrases (行きました → 行った, 私 → 俺). "
                + "Most everyday sentences come out right, but it's a rule-based restyle, so unusual sentences keep the model's wording. "
                + "With Smart mode ✨ on a supported phone, the on-device AI rewrites the translation in your style instead.");

        ui.category("Translate other apps' messages");
        ui.card();
        ui.row("Translate clipboard now", "Copy a message, then tap here", () -> {
            android.content.ClipboardManager cb = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            android.content.ClipData clip = cb == null ? null : cb.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) { Toast.makeText(this, "Copy a message first", Toast.LENGTH_SHORT).show(); return; }
            Intent i = new Intent(this, TranslateActivity.class);
            i.putExtra("source_text", clip.getItemAt(0).coerceToText(this).toString());
            startActivity(i);
        });
        ui.note("Select text in any app and choose KotoKey from the menu to translate it.");
        ui.row("Floating translation bubble", "Optional: enable “KotoKey floating translator” in Accessibility. It reads on-screen text only when you tap it."
                        + (Premium.isPremium(this) ? "" : " Free: " + Premium.FREE_BUBBLE_PER_DAY + " translations a day."),
                this::bubbleDisclosure);
    }

    /** Google Play's prominent disclosure for the accessibility service, shown before Android's settings. */
    private void bubbleDisclosure() {
        new AlertDialog.Builder(this).setTitle("Floating translator uses Accessibility")
                .setMessage("The floating translator is an Accessibility service. If you turn it on, KotoKey can:\n\n"
                        + "• Read the text on your screen, only at the moment you tap the 文 ⇄ bubble, to translate it.\n"
                        + "• Read the clipboard after you tap Copy in an app, to translate what you copied.\n"
                        + "• Draw the bubble and the translation card over other apps.\n\n"
                        + "The text is translated on your phone and shown to you. It is not saved, not sent to KotoKey or anyone else, "
                        + "and not used for anything else. It is not an accessibility tool for disabilities.\n\n"
                        + "You can turn it off at any time in Settings → Accessibility → KotoKey floating translator.")
                .setPositiveButton("Agree and open settings", (d, w) -> {
                    appearance.edit().putBoolean("bubble_disclosure_accepted", true).apply();
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                })
                .setNegativeButton("No thanks", null).show();
    }

    // ----- Premium ----------------------------------------------------------------------------

    private List<PlayBilling.Plan> plans = new ArrayList<>();
    private String plansError;
    private String selectedPlan = Premium.ANNUAL;
    private boolean plansRequested;

    private boolean premiumShowing;

    private void premiumPage() {
        ui.clear();
        premiumShowing = true;
        ui.header("KotoKey Premium", "Your keyboard stays free. Premium adds more.");
        Entitlement e = EntitlementStore.load(this);
        boolean premium = Premium.isPremium(this);

        if (!BuildConfig.PREMIUM_GATED) {
            ui.card();
            ui.note("This is the GitHub build of KotoKey, so everything is already unlocked. Premium is sold in the Google Play version. "
                    + "Google Play billing only works for apps installed from Google Play.");
            ui.switchRow("Preview the free plan", "See what's locked without Premium. Nothing is deleted.",
                    Premium.simulateFree(this), on -> { Premium.setSimulateFree(this, on); premiumPage(); });
        } else if (premium) {
            ui.card();
            String plan = e.plan.equals(Premium.ANNUAL) ? "Annual plan" : e.plan.equals(Premium.MONTHLY) ? "Monthly plan" : "Subscription";
            ui.note("✓ Premium is active. " + plan + ". " + (e.autoRenewing
                    ? "It renews automatically until you cancel."
                    : "You've cancelled: Premium stays on until the end of the period you've paid for, then the free plan continues."));
        } else if (e.state == Entitlement.State.ON_HOLD) {
            ui.card();
            ui.note("Premium is paused because Google Play couldn't take the last payment (account hold), or you paused it. "
                    + "Fix the payment method or resume in Google Play and Premium comes back. Nothing you saved is lost.");
            ui.row("Fix payment in Google Play", null, () -> openUrl(Premium.MANAGE_URL));
        } else if (e.state == Entitlement.State.PENDING) {
            ui.card();
            ui.note("Your payment is pending. Premium starts as soon as Google Play confirms it. You don't need to buy again.");
        }

        ui.category("What's included");
        ui.card();
        ui.note("Free, always:\n"
                + "• The whole keyboard: glide typing, autocorrect, predictions, kana–kanji conversion\n"
                + "• Offline English ⇄ Japanese translation in the Neutral style\n"
                + "• Learning mode on the keyboard, flashcard reviews, new words, kana quizzes and phrases (up to " + Premium.FREE_CARD_LIMIT + " flashcards)\n"
                + "• Dark and Light keyboard themes\n"
                + "• " + Premium.FREE_BUBBLE_PER_DAY + " floating-bubble translations a day\n\n"
                + "Premium:\n"
                + "• Masculine, Casual, Polite, Formal and Romantic translation styles\n"
                + "• Unlimited floating-bubble translations\n"
                + "• Advanced practice: quizzes, sentence builder, kanji by level, practice chat\n"
                + "• Personalised practice from the words you type\n"
                + "• Unlimited flashcards\n"
                + "• ✨ Grammar explanations and sentence checks (on phones with Smart mode)\n"
                + "• Modern, Classic and custom-colour themes");

        if (BuildConfig.PREMIUM_GATED && !premium) {
            ui.category("Choose a plan");
            if (!plansRequested) {
                plansRequested = true;
                PlayBilling.get(this).loadPlans((list, error) -> {
                    plans = list;
                    plansError = error;
                    if (premiumShowing) premiumPage();
                });
            }
            PlayBilling.Plan monthly = plan(Premium.MONTHLY), annual = plan(Premium.ANNUAL);
            ui.card();
            if (monthly == null && annual == null) {
                ui.note(plansError != null ? plansError + "\n\nTap to try again." : "Loading prices from Google Play…");
                if (plansError != null) ui.row("Try again", null, () -> { plansRequested = false; plansError = null; premiumPage(); });
            } else {
                int saving = monthly == null || annual == null ? -1
                        : Premium.annualSavingPercent(monthly.priceMicros, monthly.currency, annual.priceMicros, annual.currency);
                if (annual != null) planCard(annual, "Annual", annual.formattedPrice + " / year",
                        Premium.perMonth(annual.priceMicros, annual.currency, java.util.Locale.getDefault()) + " / month",
                        saving > 0 ? "BEST VALUE · SAVE " + saving + "%" : "BEST VALUE");
                if (monthly != null) planCard(monthly, "Monthly", monthly.formattedPrice + " / month", null, null);
                PlayBilling.Plan chosen = plan(selectedPlan) != null ? plan(selectedPlan) : annual != null ? annual : monthly;
                ui.button("Subscribe · " + chosen.formattedPrice + (chosen.basePlanId.equals(Premium.ANNUAL) ? " / year" : " / month"), () -> {
                    String err = PlayBilling.get(this).buy(this, chosen, (state, error) -> {
                        if (error != null) Toast.makeText(this, error, Toast.LENGTH_LONG).show();
                        else if (state.state == Entitlement.State.PENDING) Toast.makeText(this, "Payment pending. Premium starts when it's confirmed.", Toast.LENGTH_LONG).show();
                        else if (state.premiumAt(System.currentTimeMillis())) Toast.makeText(this, "Welcome to KotoKey Premium!", Toast.LENGTH_LONG).show();
                        premiumPage();
                    });
                    if (err != null) Toast.makeText(this, err, Toast.LENGTH_LONG).show();
                });
            }
            ui.card();
            ui.note("Prices are set by Google Play in your currency and include any taxes it adds. "
                    + "Subscriptions renew automatically at the same price until you cancel. "
                    + "Cancel any time in Google Play → Payments & subscriptions; Premium stays on until the end of the period you've paid for, "
                    + "and then KotoKey continues on the free plan. Nothing you've saved is deleted. No free trial, no ads.");
        }

        if (BuildConfig.PREMIUM_GATED) {
            ui.category("Your subscription");
            ui.card();
            ui.row("Restore purchases", "Bought Premium on another phone or reinstalled? Check Google Play again", () -> {
                Toast.makeText(this, "Checking Google Play…", Toast.LENGTH_SHORT).show();
                PlayBilling.get(this).refresh((state, error) -> {
                    Toast.makeText(this, error != null ? error
                            : state.premiumAt(System.currentTimeMillis()) ? "Premium restored ✓"
                            : state.state == Entitlement.State.PENDING ? "Your payment is still pending"
                            : state.state == Entitlement.State.ON_HOLD ? "Your subscription is on hold: fix the payment in Google Play"
                            : "No active Premium subscription on this Google account", Toast.LENGTH_LONG).show();
                    premiumPage();
                });
            });
            ui.row("Manage subscription", "Change plan, update payment or cancel, in Google Play", () -> openUrl(Premium.MANAGE_URL));
        }
        ui.category("Legal");
        ui.card();
        ui.row("Privacy policy", null, () -> openUrl(Premium.PRIVACY_URL));
        ui.row("Terms of service", null, () -> openUrl(Premium.TERMS_URL));
    }

    private PlayBilling.Plan plan(String id) {
        for (PlayBilling.Plan p : plans) if (p.basePlanId.equals(id)) return p;
        return null;
    }

    /** A selectable plan, One UI style: rounded card, accent outline when chosen. */
    private void planCard(PlayBilling.Plan plan, String title, String price, String detail, String badge) {
        boolean selected = plan.basePlanId.equals(selectedPlan) || plan(selectedPlan) == null && plan.basePlanId.equals(Premium.ANNUAL);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
        android.graphics.drawable.GradientDrawable bg = ui.round(ui.cardColor, 20);
        bg.setStroke(ui.dp(selected ? 2 : 1), selected ? OneUi.ACCENT : ui.dividerColor);
        box.setBackground(bg);
        if (badge != null) {
            TextView b = ui.text(badge, 12, 0xffffffff);
            b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            b.setPadding(ui.dp(8), ui.dp(2), ui.dp(8), ui.dp(2));
            b.setBackground(ui.round(OneUi.ACCENT, 10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.bottomMargin = ui.dp(6);
            box.addView(b, lp);
        }
        TextView t = ui.text((selected ? "◉  " : "○  ") + title, 18, ui.textColor);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        box.addView(t);
        box.addView(ui.text(price, 16, ui.textColor));
        if (detail != null && !detail.isEmpty()) box.addView(ui.text("≈ " + detail, 14, ui.summaryColor));
        box.setOnClickListener(v -> { selectedPlan = plan.basePlanId; premiumPage(); });
        box.setContentDescription(title + ", " + price + (badge == null ? "" : ", " + badge) + (selected ? ", selected" : ""));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = ui.dp(6);
        lp.bottomMargin = ui.dp(6);
        ui.custom(box);
    }

    // ----- Learning ---------------------------------------------------------------------------

    private void learningPage() {
        ui.clear();
        ui.header("Learn Japanese", null);
        ui.button("Open lessons & flashcards", () -> startActivity(new Intent(this, LearnActivity.class)));
        ui.card();
        toggle("Learning mode", "Show readings, romaji, meanings and grammar as you type; tap 学 on the keyboard to switch",
                "learning_mode", false);
        ui.note("In learning mode, Japanese you type is explained word by word (食べた — past of 食べる, to eat), common mistakes such as こんにちわ are pointed out with a fix, and English you type shows its translation broken into words. "
                + "Save any word as a flashcard with ☆. Long-press 学 on the keyboard to open lessons.");

        ui.category("Daily reminder");
        ui.card();
        boolean on = StudyReminder.enabled(this);
        int hour = StudyReminder.hour(this);
        ui.switchRow("Remind me to study", "A short notification on days you haven't reviewed yet, to keep your streak", on, value -> {
            if (value && android.os.Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, NOTIFY_REQUEST);
            StudyReminder.set(this, value, StudyReminder.hour(this));
        });
        ui.valueRow("Reminder time", null, String.format(java.util.Locale.US, "%d:00", hour), () -> {
            String[] hours = new String[24];
            for (int h = 0; h < 24; h++) hours[h] = String.format(java.util.Locale.US, "%02d:00", h);
            new AlertDialog.Builder(this).setTitle("Reminder time").setItems(hours, (d, h) -> {
                StudyReminder.set(this, StudyReminder.enabled(this), h);
                learningPage();
            }).show();
        });
        ui.card();
        ui.note("Home-screen widget: long-press your home screen → Widgets → KotoKey to add a word of the day with your cards due and streak.");
    }

    // ----- Smart mode ------------------------------------------------------------------------

    private void smartPage() {
        ui.clear();
        ui.header("Smart mode ✨", "Free on-device AI · nothing leaves your phone");
        ui.card();
        TextView status = ui.note("Status: " + Smart.describe(Smart.status())
                + (Smart.lastError(this).isEmpty() ? "" : "\nLast problem: " + Smart.lastError(this)));
        ui.switchRow("Use Smart mode", "When available, use the phone's built-in AI (Gemini Nano)", Smart.enabled(this),
                on -> Smart.setEnabled(this, on));
        TextView action = ui.valueRow("Check again", "Looks for Gemini Nano on this phone", "Check", null);
        Runnable[] refresh = new Runnable[1];
        refresh[0] = () -> {
            status.setText("Status: " + Smart.describe(Smart.status()));
            action.setText(Smart.status() == SmartModel.DOWNLOADABLE ? "Download" : "Check");
        };
        ((View) action.getParent()).setOnClickListener(v -> {
            if (Smart.status() == SmartModel.DOWNLOADABLE) {
                action.setText("…");
                Smart.download((bytes, total, done, error) -> {
                    if (!done) status.setText(total > 0 ? String.format(java.util.Locale.US, "Downloading… %d%%", (int) (bytes * 100 / Math.max(1, total))) : "Downloading…");
                    else if (error != null) { status.setText("Download failed: " + error); action.setText("Retry"); }
                    else Smart.refresh(this, refresh[0]);
                });
                return;
            }
            status.setText("Status: checking…");
            Smart.refresh(this, refresh[0]);
        });
        Smart.refresh(this, refresh[0]);

        ui.category("What it adds");
        ui.card();
        ui.note("• Translations: tap ✨ on the translation bar for a natural translation in your chosen style (Masculine, Casual, Polite…). "
                + "Android lets the AI answer only the app on screen, so KotoKey opens an invisible screen for a moment; the keyboard may blink.\n"
                + "• Learning mode: ✨ Explain gives a teacher-style grammar explanation; ✨ Check corrects your Japanese.\n"
                + "• Practice chat: talk with Koto, an AI partner, at your level (Learn Japanese → Practice chat).");
        ui.category("Which phones");
        ui.card();
        ui.note("Smart mode uses Gemini Nano through Android AICore, which comes with recent flagship phones (for example Galaxy S24/S25 series and Pixel 8/9/10). "
                + "It is free, works offline and is private. On other phones this page says \"not available\" and KotoKey keeps working with its offline features: "
                + "the translation model, rule-based styles and the built-in grammar notes.");
    }

    // ----- Natural translation model ----------------------------------------------------------

    private void naturalPage() {
        ui.clear();
        ui.header("Natural translation", "Optional offline AI model · works on most phones");
        ui.card();
        if (!NaturalModel.supported()) {
            ui.note("This model needs Android 12 or newer on a 64-bit phone. KotoKey keeps using the built-in translator with its clean-up rules.");
            return;
        }
        TextView status = ui.note("Status: " + NaturalModel.describe(this));
        ui.switchRow("Use it for translations", "After you pause typing, the translation bar switches to ✨ Natural",
                NaturalModel.enabled(this), on -> NaturalModel.setEnabled(this, on));
        TextView action = ui.valueRow(NaturalModel.installed(this) ? "Delete model" : "Download model",
                NaturalModel.NAME + " · " + (NaturalModel.SIZE / 1_000_000) + " MB, Wi-Fi recommended",
                NaturalModel.installed(this) ? "Delete" : "Download", null);
        Runnable[] tick = new Runnable[1];
        tick[0] = () -> {
            if (isFinishing()) return;
            status.setText("Status: " + NaturalModel.describe(this));
            action.setText(NaturalModel.installed(this) ? "Delete" : NaturalModel.describe(this).startsWith("Downloading") ? "Cancel" : "Download");
            if (NaturalModel.describe(this).startsWith("Downloading")) status.postDelayed(tick[0], 1000);
        };
        ((View) action.getParent()).setOnClickListener(v -> {
            if (NaturalModel.installed(this)) {
                NaturalModel.delete(this);
            } else if (NaturalModel.describe(this).startsWith("Downloading")) {
                NaturalModel.cancel(this);
            } else {
                int ram = NaturalModel.ramGb(this);
                if (ram > 0 && ram < NaturalModel.MIN_RAM_GB)
                    Toast.makeText(this, "This phone has about " + ram + " GB of memory; the model may be slow or stop. You can delete it any time.", Toast.LENGTH_LONG).show();
                NaturalModel.download(this);
            }
            status.postDelayed(tick[0], 300);
        });
        tick[0].run();

        ui.category("What it does");
        ui.card();
        ui.note("The built-in translator works word by word, so casual messages can sound stiff or literal. "
                + "This model reads your whole message and rewrites it the way a person would text it, in your chosen style, "
                + "and it also improves Japanese → English. It runs completely on your phone, also inside the keyboard; nothing is sent anywhere.\n\n"
                + "It takes a few seconds per message (faster on phones with a strong GPU). Until it answers, the bar shows the basic translation, "
                + "marked ⇄. The model runs in a separate process, so if your phone runs low on memory the keyboard keeps working.");
        ui.category("Limits");
        ui.card();
        ui.note("It is a small model: it can still pick an odd word, miss a rare idiom or mix up who did what in long messages. "
                + "Check important messages. See docs/TRANSLATION_ENGINE.md in the project for test results.");
    }

    // ----- Backup ------------------------------------------------------------------------------

    private void backupPage() {
        ui.clear();
        ui.header("Backup & restore", "Move your progress to a new phone");
        ui.card();
        ui.row("Back up to a file", "Flashcards, study streak, learned words and conversions, settings", () -> {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, Backup.suggestedName());
            startActivityForResult(i, EXPORT_BACKUP);
        });
        ui.row("Restore from a file", "Replaces what's on this phone with the backup", () -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, IMPORT_BACKUP);
        });
        ui.note("Save the file to Google Drive or Downloads. Translation models and dictionary packs aren't included (download them again on the new phone), and clipboard history never is.");
    }

    // ----- Appearance -------------------------------------------------------------------------

    private void appearancePage() {
        ui.clear();
        ui.header("Theme & layout", "Changes apply when the keyboard next opens");
        ui.category("Theme");
        ui.card();
        String theme = appearance.getString("theme", null);
        if (theme == null) theme = appearance.getBoolean("modern", false) ? "modern" : appearance.getBoolean("light", false) ? "gboard_light" : "gboard_dark";
        for (int i = 0; i < KeyboardTheme.KEYS.length; i++) {
            final String key = KeyboardTheme.KEYS[i];
            boolean allowed = Premium.themeAllowed(this, key);
            ui.valueRow(KeyboardTheme.NAMES[i], allowed ? null : "Premium", key.equals(theme) ? (allowed ? "✓" : "✓ 🔒") : allowed ? "" : "🔒", () -> {
                if (!allowed) { page(this::premiumPage, true); return; }
                appearance.edit().putString("theme", key).apply();
                appearancePage();
            });
        }
        if (!Premium.themeAllowed(this, theme))
            ui.note("This theme is part of Premium, so the keyboard uses Dark or Light for now. It comes back with Premium.");
        if ("custom".equals(theme) && Premium.themeAllowed(this, theme)) {
            ui.category("Custom colours");
            ui.card();
            colourRow("Background", "c_surface", KeyboardTheme.named("gboard_dark").surface);
            colourRow("Keys", "c_key", KeyboardTheme.named("gboard_dark").key);
            colourRow("Accent (enter, caps lock)", "c_accent", KeyboardTheme.named("gboard_dark").accent);
            colourRow("Letters", "c_text", KeyboardTheme.named("gboard_dark").text);
        }

        ui.category("Size");
        ui.card();
        slider("Key height", "height", 42, 66, 54, " dp");
        slider("Key spacing", "spacing", 0, 6, 3, "");
        slider("Key rounding", "radius", 2, 18, 7, "");
        slider("Letter size", "font", 16, 28, 22, "");
        ui.row("Reset to standard proportions", "Height 54, spacing 3, rounding 7", () -> {
            appearance.edit().remove("height").remove("spacing").remove("radius").remove("font").apply();
            appearancePage();
        });

        ui.category("Layout & feedback");
        ui.card();
        toggle("Number row", "A permanent row of digits above the letters", "numbers", false);
        toggle("One-handed mode", "Narrower keyboard toward your thumb", "onehand", false);
        toggle("Key press animation", null, "animations", true);
        toggle("Vibrate on keypress", null, "haptics", false);
        toggle("Sound on keypress", null, "sound", false);

        ui.category("Background");
        ui.card();
        String bg = appearance.getString("background", "transparent");
        String[] labels = {"Slightly see-through", "Solid", "Your picture"};
        String[] values = {"transparent", "solid", "image"};
        for (int i = 0; i < values.length; i++) {
            final String v = values[i];
            ui.valueRow(labels[i], null, v.equals(bg) ? "✓" : "", () -> {
                if (v.equals("image")) {
                    Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    pick.setType("image/*");
                    pick.addCategory(Intent.CATEGORY_OPENABLE);
                    startActivityForResult(pick, PICK_BACKGROUND);
                    return;
                }
                appearance.edit().putString("background", v).apply();
                appearancePage();
            });
        }
    }

    private void colourRow(String title, String key, int fallback) {
        int value = appearance.getInt(key, fallback);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.addView(ui.text(title, 16, ui.textColor));
        LinearLayout swatches = new LinearLayout(this);
        swatches.setOrientation(LinearLayout.HORIZONTAL);
        android.widget.HorizontalScrollView scroll = new android.widget.HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(swatches);
        for (int c : KeyboardTheme.PALETTE) {
            View dot = new View(this);
            android.graphics.drawable.GradientDrawable g = ui.round(c, 18);
            g.setStroke(ui.dp(c == value ? 3 : 1), c == value ? OneUi.ACCENT : ui.dividerColor);
            dot.setBackground(g);
            dot.setOnClickListener(v -> {
                appearance.edit().putInt(key, c).apply();
                appearancePage();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ui.dp(36), ui.dp(36));
            lp.setMargins(ui.dp(3), ui.dp(8), ui.dp(3), ui.dp(4));
            swatches.addView(dot, lp);
        }
        row.addView(scroll);
        ui.custom(row);
    }

    // ----- Clipboard & voice ------------------------------------------------------------------

    private void clipboardPage() {
        ui.clear();
        ui.header("Clipboard & voice", null);
        ui.card();
        toggle("Clipboard history", "Keep text you copy for 24 hours; pinned items stay. Copies that apps mark as sensitive (passwords, codes) are never saved.",
                "clipboard", true);
        ui.row("Clear clipboard history", "Including pinned items", () -> {
            ClipboardHistory.clearAll(this);
            Toast.makeText(this, "Clipboard history cleared", Toast.LENGTH_SHORT).show();
        });
        ui.note("Open it with 📋 on the keyboard. Tap an item to paste it; long-press to pin or unpin.");
        ui.category("Voice typing");
        ui.card();
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        ui.valueRow("Microphone", "Needed for 🎤 voice typing in English and Japanese", mic ? "Allowed ✓" : "Allow", this::requestMicrophone);
        ui.note("Voice typing uses your phone's speech recognition service (usually Google's). Depending on the phone it may send audio to that service; offline speech packs can be installed in Android's settings.");
    }

    private void requestMicrophone() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Microphone already allowed", Toast.LENGTH_SHORT).show();
            return;
        }
        requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, MIC_REQUEST);
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == NOTIFY_REQUEST) {
            boolean ok = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
            if (!ok) Toast.makeText(this, "Notifications are off for KotoKey, so reminders can't show", Toast.LENGTH_LONG).show();
            return;
        }
        if (request != MIC_REQUEST) return;
        boolean ok = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        Toast.makeText(this, ok ? "Voice typing is ready: tap 🎤 on the keyboard" : "Microphone not allowed", Toast.LENGTH_SHORT).show();
        if (current != null) current.run();
    }

    // ----- About ------------------------------------------------------------------------------

    private void aboutPage() {
        ui.clear();
        String version = "";
        try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) {}
        ui.header("About KotoKey", "Version " + version);
        ui.category("Privacy");
        ui.card();
        ui.note("No ads, no analytics, no accounts. Typing, autocorrect, kana–kanji conversion, dictionaries, translation and Smart mode all run on your phone. "
                + "The app uses the internet only to download translation models and dictionary packs you choose"
                + (BuildConfig.GITHUB_UPDATES ? ", and to check GitHub for updates (you can turn that off). " : ", and for Google Play subscriptions (which never see what you type). ")
                + "Nothing is learned from password fields or from fields that ask keyboards not to learn (such as incognito tabs). "
                + "Your typing history, flashcards and clipboard history stay on this phone.");
        ui.row("Privacy policy", null, () -> openUrl(Premium.PRIVACY_URL));
        ui.row("Forget my typing history", "Learned words, next-word predictions and conversion choices", () ->
                new AlertDialog.Builder(this).setMessage("Forget what KotoKey has learned from your typing?")
                        .setPositiveButton("Forget", (d, w) -> {
                            AdaptiveLearning.clear(this);
                            getSharedPreferences("personal_dictionary", MODE_PRIVATE).edit().clear().apply();
                            JapaneseEngine.clearChoices(this);
                            JapaneseEngine.clearSeen(this);
                            Toast.makeText(this, "Typing history cleared", Toast.LENGTH_SHORT).show();
                        }).setNegativeButton("Cancel", null).show());
        if (BuildConfig.GITHUB_UPDATES) {
        ui.category("Updates");
        ui.card();
        TextView[] upd = new TextView[1];
        upd[0] = ui.valueRow("Check for updates", "Looks for a newer build on KotoKey's GitHub Releases", "Check", () -> {
            upd[0].setText("…");
            UpdateCheck.check(this, (newer, name, url, error) -> {
                upd[0].setText(newer ? "Get it" : error != null ? "Retry" : "Latest ✓");
                if (newer) offerUpdate(name, url);
                else Toast.makeText(this, error != null ? error : "You have the latest version", Toast.LENGTH_SHORT).show();
            });
        });
        ui.switchRow("Check automatically", "Once a day when you open KotoKey settings", UpdateCheck.autoEnabled(this), on -> UpdateCheck.setAuto(this, on));
        ui.row("Download page", UpdateCheck.RELEASES.replace("https://", ""), () -> openUrl(UpdateCheck.RELEASES));
        ui.note("New versions install over this one without uninstalling: your settings, models, packs and flashcards are kept.");
        }

        ui.category("Help");
        ui.card();
        int crashes = CrashLog.count(this), problems = CrashLog.eventCount(this);
        ui.row("Copy diagnostics", "Phone model, KotoKey version, model status, recent problems and crashes. Nothing you typed. Paste it to whoever is helping you", () -> {
            copy("KotoKey diagnostics", CrashLog.report(this));
            Toast.makeText(this, "Diagnostics copied", Toast.LENGTH_SHORT).show();
        });
        ui.row("Report a problem", "Copies the same diagnostics, then opens GitHub", () -> {
            copy("KotoKey report", CrashLog.report(this));
            Toast.makeText(this, "Details copied: paste them into the report", Toast.LENGTH_LONG).show();
            openUrl("https://github.com/jakerja24-bit/Kotokey/issues/new");
        });
        String summary = crashes == 0 && problems == 0 ? "Nothing recorded"
                : crashes + (crashes == 1 ? " crash" : " crashes") + " · " + problems + (problems == 1 ? " problem" : " problems");
        ui.valueRow("Problem log", summary, crashes + problems == 0 ? "" : "View", crashes + problems == 0 ? null : () -> {
            String text = CrashLog.report(this);
            if (text.length() > 8000) text = "…" + text.substring(text.length() - 8000);
            new AlertDialog.Builder(this).setTitle("Problem log")
                    .setMessage(text)
                    .setPositiveButton("Copy", (d, w) -> { copy("KotoKey diagnostics", CrashLog.report(this)); Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show(); })
                    .setNeutralButton("Clear", (d, w) -> { CrashLog.clear(this); aboutPage(); })
                    .setNegativeButton("Close", null).show();
        });
        ui.category("Credits");
        ui.card();
        ui.note("English word list: wordfreq (CC BY-SA 4.0) filtered with SCOWL. Japanese: JMdict, JMnedict and KANJIDIC2 © EDRDG (CC BY-SA 4.0). "
                + "Conversion costs: Mozc open-source dictionary (BSD) based on IPAdic © NAIST. Translation: Google ML Kit on-device translation. "
                + "Full notices are in THIRD_PARTY_NOTICES.md in the source repository.");
    }

    // ----- Helpers ----------------------------------------------------------------------------

    /** Main page: make it obvious when the on-device AI translator can be switched on. */
    private void smartBanner() {
        int st = Smart.status();
        if (!Smart.enabled(this) || st == SmartModel.AVAILABLE || st == Smart.UNKNOWN) return;
        ui.card();
        if (st == SmartModel.DOWNLOADABLE || st == SmartModel.DOWNLOADING)
            ui.valueRow("✨ Turn on AI translations", "Your phone supports the free on-device AI. Download it once for much more natural Japanese.",
                    st == SmartModel.DOWNLOADING ? "…" : "Set up", () -> page(this::smartPage, true));
        else
            ui.valueRow("AI translations unavailable", "This phone doesn't have Gemini Nano, so translations use the basic offline translator (⇄ Basic).",
                    "Details", () -> page(this::smartPage, true));
    }

    /** A banner on the main page when a newer build is out. */
    private void updateBanner() {
        if (!BuildConfig.GITHUB_UPDATES) return;    // the Play build is updated by Google Play
        android.content.SharedPreferences u = getSharedPreferences("update_check", MODE_PRIVATE);
        String name = u.getString("newer_name", "");
        if (!name.isEmpty() && u.getLong("newer_code", 0) > CrashLog.versionCode(this)) {
            ui.card();
            ui.valueRow("Update available", name, "Get it", () -> openUrl(u.getString("newer_url", UpdateCheck.DOWNLOAD)));
        }
    }

    private void offerUpdate(String name, String url) {
        new AlertDialog.Builder(this).setTitle("Update available")
                .setMessage(name + "\n\nDownload the APK and open it to install over this version. Your data is kept.")
                .setPositiveButton("Download", (d, w) -> openUrl(url))
                .setNegativeButton("Later", null).show();
    }

    private void openUrl(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (Exception e) { Toast.makeText(this, "No browser found", Toast.LENGTH_SHORT).show(); }
    }

    private void copy(String label, String text) {
        android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm == null) return;
        android.content.ClipData clip = android.content.ClipData.newPlainText(label, text);
        // Keep the report out of KotoKey's own clipboard history.
        if (android.os.Build.VERSION.SDK_INT >= 24) {
            android.os.PersistableBundle extras = new android.os.PersistableBundle();
            extras.putBoolean("android.content.extra.IS_SENSITIVE", true);
            clip.getDescription().setExtras(extras);
        }
        cm.setPrimaryClip(clip);
    }

    private void toggle(String title, String summary, String key, boolean def) {
        ui.switchRow(title, summary, appearance.getBoolean(key, def), on -> appearance.edit().putBoolean(key, on).apply());
    }

    private void slider(String title, String key, int min, int max, int def, String unit) {
        ui.slider(title, min, max, appearance.getInt(key, def), unit, v -> appearance.edit().putInt(key, v).apply());
    }

    private boolean isEnabled() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm == null) return false;
        for (InputMethodInfo info : imm.getEnabledInputMethodList())
            if (info.getPackageName().equals(getPackageName())) return true;
        return false;
    }

    private boolean isDefault() {
        String id = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        return id != null && id.startsWith(getPackageName() + "/");
    }

    private boolean modelsReady() {
        return getSharedPreferences(TranslationModels.PREFS, MODE_PRIVATE).getBoolean(TranslationModels.READY, false);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if ((request == EXPORT_BACKUP || request == IMPORT_BACKUP) && result == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                if (request == EXPORT_BACKUP) {
                    try (java.io.OutputStream out = getContentResolver().openOutputStream(uri, "wt")) { Backup.export(this, out); }
                    Toast.makeText(this, "Backup saved ✓", Toast.LENGTH_SHORT).show();
                } else {
                    new AlertDialog.Builder(this).setTitle("Restore this backup?")
                            .setMessage("Your flashcards, learned words and settings on this phone will be replaced.")
                            .setPositiveButton("Restore", (d, w) -> {
                                try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
                                    String summary = Backup.restore(this, in);
                                    new AlertDialog.Builder(this).setTitle("Restored ✓")
                                            .setMessage(summary + "\n\nSwitch to another keyboard and back (or restart the phone) so the keyboard picks it up.")
                                            .setPositiveButton("OK", null).show();
                                } catch (Exception e) {
                                    Toast.makeText(this, "Couldn't restore: " + e.getMessage(), Toast.LENGTH_LONG).show();
                                }
                            }).setNegativeButton("Cancel", null).show();
                }
            } catch (Exception e) {
                Toast.makeText(this, "Backup failed: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
            return;
        }
        if (request == PICK_BACKGROUND && result == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try { getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
            catch (Exception ignored) {}
            appearance.edit().putString("image_path", uri.toString()).putString("background", "image").apply();
            if (current != null) current.run();
        }
    }

    private void downloadModels() {
        setStatus("Downloading English → Japanese model…");
        getSharedPreferences(TranslationModels.PREFS, MODE_PRIVATE).edit().putBoolean(TranslationModels.READY, false).apply();
        closeTranslators();
        enJa = TranslationModels.create(true);
        jaEn = TranslationModels.create(false);
        DownloadConditions conditions = new DownloadConditions.Builder().requireWifi().build();
        enJa.downloadModelIfNeeded(conditions)
                .addOnSuccessListener(ignored -> {
                    setStatus("Downloading Japanese → English model…");
                    jaEn.downloadModelIfNeeded(conditions)
                            .addOnSuccessListener(done -> {
                                getSharedPreferences(TranslationModels.PREFS, MODE_PRIVATE)
                                        .edit().putBoolean(TranslationModels.READY, true).apply();
                                setStatus("Models downloaded ✓ You can translate now.");
                                closeTranslators();
                            })
                            .addOnFailureListener(error -> failDownload(error.getLocalizedMessage()));
                })
                .addOnFailureListener(error -> failDownload(error.getLocalizedMessage()));
    }

    private void setStatus(String s) {
        if (modelStatus != null) modelStatus.setText(s);
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private void failDownload(String reason) {
        setStatus("Download failed. Check your Wi-Fi and retry. " + (reason == null ? "" : reason));
        closeTranslators();
    }

    private void closeTranslators() {
        if (enJa != null) { enJa.close(); enJa = null; }
        if (jaEn != null) { jaEn.close(); jaEn = null; }
    }

    @Override protected void onDestroy() {
        closeTranslators();
        super.onDestroy();
    }
}
