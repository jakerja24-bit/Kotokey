package com.kotokey.ime;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.Switch;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;
import android.net.Uri;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.google.mlkit.common.model.DownloadConditions;
import com.google.mlkit.nl.translate.Translator;

/** The app's only Activity: guided setup, language model download, and a text box to test the IME. */
public final class MainActivity extends Activity {
    private LinearLayout root;
    private LinearLayout page;
    private TextView modelStatus;
    private Button downloadButton;
    private Translator enJa, jaEn;
    private static final int PICK_BACKGROUND = 72;
    private SharedPreferences appearance;

    private int dp(float v) { return (int)(getResources().getDisplayMetrics().density * v + .5f); }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        appearance = getSharedPreferences("appearance", MODE_PRIVATE);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(0xff101116);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(18), dp(34), dp(18), dp(32));
        scroll.addView(root);
        page = root;
        setContentView(scroll);

        title("KotoKey", 36, Color.WHITE);
        title("English ↔ 日本語", 18, 0xffa7b9ff);
        paragraph("A system-wide Android keyboard with live on-device translation. Install it as your everyday keyboard and type in almost any app.");
        section("Step 1 — Enable the keyboard");
        button("Enable KotoKey in Android settings", () ->
                startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        section("Step 2 — Make it your default");
        button("Choose KotoKey", () -> {
            InputMethodManager imm = (InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showInputMethodPicker();
        });
        section("Step 3 — Download translation languages");
        paragraph("Downloads English/Japanese ML Kit language models over Wi-Fi once. Translations run on your phone afterward. Model files are larger than this app.");
        modelStatus = text(15, 0xffbde7c6);
        downloadButton = button("Download English and Japanese models", this::downloadModels);
        SharedPreferences prefs = getSharedPreferences(TranslationModels.PREFS, MODE_PRIVATE);
        modelStatus.setText(prefs.getBoolean(TranslationModels.READY, false)
                ? "Models downloaded ✓" : "Translation models not downloaded yet");

        section("Translate received messages — v0.4");
        paragraph("1. Select text in a messaging app, then choose KotoKey from the Android Translate / Process text menu (only in apps that allow text selection).");
        button("Translate clipboard now", () -> {
            android.content.ClipboardManager cb=(android.content.ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
            android.content.ClipData clip=cb==null?null:cb.getPrimaryClip();
            if(clip==null || clip.getItemCount()==0) { android.widget.Toast.makeText(this,"Copy a message first",android.widget.Toast.LENGTH_SHORT).show(); return; }
            CharSequence value=clip.getItemAt(0).coerceToText(this);
            Intent i=new Intent(this,TranslateActivity.class);
            i.putExtra("source_text",value.toString()); startActivity(i);
        });
        paragraph("2. Copy a message, then tap Translate clipboard now. Android restricts background clipboard reading, so this requires a tap.");
        button("Enable optional floating translation bubble", () ->
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        paragraph("3. In Accessibility settings, enable KotoKey floating translator. Tap its bubble to translate text exposed by the current app. This reads accessible on-screen text, not images; some apps hide their text. Only enable if you trust KotoKey with screen accessibility access.");
        section("Keyboard appearance & typing");
        paragraph("Changes apply the next time the keyboard opens. Translation model downloads are retained when updating the app.");
        toggle("KotoKey Modern theme (off = Gboard Classic)", "modern", false);
        toggle("Light keys (off = dark keys)", "light", false);
        toggle("Translation toolbar", "translation", true);
        toggle("Permanent number row", "numbers", false);
        toggle("Key vibration", "haptics", false);
        toggle("Key sounds", "sound", false);
        toggle("Key popups", "popups", true);
        toggle("Long-press for numbers & symbols", "longpress", true);
        toggle("One-handed keyboard", "onehand", false);
        section("Gboard-style typing");
        toggle("Glide typing (slide across letters)", "glide", true);
        toggle("Show glide trail", "glidetrail", true);
        toggle("Auto-correction", "autocorrect", true);
        toggle("Auto-capitalization", "autocap", true);
        toggle("Double-tap space types a period", "doublespace", true);
        toggle("Space-bar cursor control & swipe-left delete", "gestures", true);
        paragraph("Tips: double-tap ⇧ for caps lock. Long-press a letter for accents (é, ñ, ü…). Slide on the space bar to move the cursor; slide left from ⌫ to delete whole words. Long-press a suggestion to remove it. ☺ opens emoji; long-press ☺ or the space bar for Android's keyboard picker.");
        section("Keyboard background");
        choice("background", new String[] {"Transparent", "Solid", "Custom image"},
                new String[] {"transparent", "solid", "image"});
        button("Choose background image", () -> {
            Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            pick.setType("image/*");
            pick.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(pick, PICK_BACKGROUND);
        });
        slider("Key height · Gboard default 54", "height", 42, 66, 54);
        slider("Key spacing · Gboard default 3", "spacing", 0, 6, 3);
        slider("Key rounding", "radius", 2, 18, 7);
        slider("Letter size", "font", 16, 28, 22);
        button("Reset size & spacing to Gboard proportions", () -> {
            appearance.edit().remove("height").remove("spacing").remove("radius").remove("font").apply();
            recreate();
        });
        paragraph("Touch zones learn where your fingers land on each key as you type words correctly, so the keyboard gets more accurate for you over time.");
        button("Reset touch calibration", () -> {
            getSharedPreferences("touch_model_v1", MODE_PRIVATE).edit().clear().apply();
            android.widget.Toast.makeText(this, "Touch calibration reset", android.widget.Toast.LENGTH_SHORT).show();
        });

        section("Try the keyboard");
        EditText trial = new EditText(this);
        trial.setTextColor(Color.WHITE);
        trial.setHintTextColor(0xff9eabbc);
        trial.setTextSize(17);
        trial.setSingleLine(false);
        trial.setMinLines(3);
        trial.setHint("Tap here and try typing…");
        trial.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        trial.setBackground(round(0xff33353d, 16));
        trial.setPadding(dp(14), dp(12), dp(14), dp(12));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, dp(108));
        tp.setMargins(0, dp(8), 0, dp(16)); root.addView(trial, tp);

        section("What works in this version");
        paragraph("English QWERTY with Gboard proportions, adaptive touch zones that learn your typing, a 38,000-word dictionary, glide typing, Gboard-style 3-slot suggestions and touch-aware autocorrect (tap the left word to keep what you typed), auto-capitalization, caps lock, double-space period, long-press accents and symbols, space-bar cursor and swipe-to-delete, built-in emoji panel, two symbol pages, romanized Japanese → hiragana, password-safe typing, live EN↔JA translation, and tap-to-replace translated text.");
        paragraph("Not yet included: voice typing, clipboard history, kanji conversion, and per-word grammar explanations. Glide typing and autocorrect use an offline dictionary and your own typing history, so they are good but not Gboard's cloud-trained model. Japanese mode produces hiragana, not kanji.");
        section("Privacy");
        paragraph("No ads or analytics. Translation runs on-device after the ML Kit models download. The app requests internet access to download those language models. Do not use an untested keyboard for sensitive data until you trust it.");
    }

    private void toggle(String label, String key, boolean defaultValue) {
        Switch sw = new Switch(this);
        sw.setText(label); sw.setTextSize(15); sw.setTextColor(Color.WHITE);
        sw.setPadding(dp(4), dp(10), dp(4), dp(10));
        sw.setChecked(appearance.getBoolean(key, defaultValue));
        sw.setOnCheckedChangeListener((button, checked) -> appearance.edit().putBoolean(key, checked).apply());
        root.addView(sw);
    }

    private void slider(String label, String key, int min, int max, int defaultValue) {
        TextView caption = text(15, 0xffd4dce9);
        int value = appearance.getInt(key, defaultValue);
        caption.setText(label + ": " + value);
        SeekBar bar = new SeekBar(this);
        bar.setMax(max - min); bar.setProgress(value - min);
        root.addView(bar);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int progress, boolean user) {
                int v = min + progress; caption.setText(label + ": " + v);
                if (user) appearance.edit().putInt(key, v).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar b) {}
            @Override public void onStopTrackingTouch(SeekBar b) {}
        });
    }

    private void choice(String key, String[] labels, String[] values) {
        Spinner spinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels);
        spinner.setAdapter(adapter);
        String selected = appearance.getString(key, values[0]);
        for (int i = 0; i < values.length; i++) if (values[i].equals(selected)) spinner.setSelection(i);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                appearance.edit().putString(key, values[position]).apply();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        root.addView(spinner);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == PICK_BACKGROUND && result == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try { getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
            catch (Exception ignored) {}
            appearance.edit().putString("image_path", uri.toString()).putString("background", "image").apply();
        }
    }

    private void downloadModels() {
        downloadButton.setEnabled(false);
        getSharedPreferences(TranslationModels.PREFS, MODE_PRIVATE)
                .edit().putBoolean(TranslationModels.READY, false).apply();
        modelStatus.setText("Downloading English → Japanese model…");
        enJa = TranslationModels.create(true);
        jaEn = TranslationModels.create(false);
        DownloadConditions conditions = new DownloadConditions.Builder().requireWifi().build();
        enJa.downloadModelIfNeeded(conditions)
                .addOnSuccessListener(ignored -> {
                    modelStatus.setText("Downloading Japanese → English model…");
                    jaEn.downloadModelIfNeeded(conditions)
                            .addOnSuccessListener(done -> {
                                if (modelStatus != null) modelStatus.setText("Models downloaded ✓ You can translate now.");
                                getSharedPreferences(TranslationModels.PREFS, MODE_PRIVATE)
                                        .edit().putBoolean(TranslationModels.READY, true).apply();
                                downloadButton.setEnabled(true);
                                closeTranslators();
                            })
                            .addOnFailureListener(error -> failDownload(error.getLocalizedMessage()));
                })
                .addOnFailureListener(error -> failDownload(error.getLocalizedMessage()));
    }

    private void failDownload(String reason) {
        modelStatus.setText("Download failed. Check your Wi-Fi and retry. " + (reason == null ? "" : reason));
        downloadButton.setEnabled(true);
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

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private void title(String s, int size, int color) {
        TextView t = text(size, color);
        t.setText(s);
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setPadding(0, 0, 0, dp(12));
    }

    private void section(String s) {
        // One UI-inspired grouped settings cards; controls stay in the main app,
        // not on the keyboard itself.
        root = page;
        TextView heading = text(15, 0xffaab8f4);
        heading.setText(s);
        heading.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        heading.setPadding(dp(6), dp(20), 0, dp(10));
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(10), dp(16), dp(12));
        card.setBackground(round(0xff24252c, 22));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, 0, 0, dp(6));
        page.addView(card, lp);
        root = card;
    }

    private void paragraph(String s) {
        TextView t = text(15, 0xffc4cfdd);
        t.setText(s);
        t.setLineSpacing(dp(3), 1f);
        t.setPadding(0, dp(6), 0, dp(12));
    }

    private TextView text(int size, int color) {
        TextView t = new TextView(this);
        t.setTextSize(size);
        t.setTextColor(color);
        root.addView(t);
        return t;
    }

    private Button button(String label, Runnable click) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(Color.WHITE);
        b.setBackground(round(0xff465bc7, 17));
        b.setOnClickListener(v -> click.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(50));
        p.setMargins(0, dp(6), 0, dp(7));
        root.addView(b, p);
        return b;
    }
}
