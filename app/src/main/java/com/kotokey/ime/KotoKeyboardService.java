package com.kotokey.ime;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.AudioManager;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.Toast;
import android.view.inputmethod.InputMethodManager;
import android.text.TextUtils;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.inputmethodservice.InputMethodService;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.mlkit.nl.translate.Translator;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A real Android InputMethodService. No external keyboard app is required.
 * QWERTY with Gboard-style typing (glide typing, long-press accents, auto-capitalisation,
 * caps lock, double-space period, space-bar cursor, swipe-to-delete, emoji panel),
 * romanized hiragana and local translation suggestions.
 */
public final class KotoKeyboardService extends InputMethodService implements KeyboardSurface.Listener {
    private static final int BACKGROUND = 0xff202734;
    private static final int KEY_BACKGROUND = 0xff475364;
    private static final int SPECIAL_BACKGROUND = 0xff354152;
    private static final int ACCENT_BACKGROUND = 0xff3473d9;
    private static final int TEXT = 0xfff6f8fc;
    private static final int LONG_PRESS_MS = 300;
    private static final int DOUBLE_TAP_MS = 400;
    private static final int DOUBLE_SPACE_MS = 700;
    /** Single-character ids that are function keys, not characters to type. */
    private static final Set<String> FUNCTION_KEYS = new HashSet<>(Arrays.asList("⇧", "⌫", "↵", "☺", "▴", "◂", "▸"));
    private static final String SMART_PUNCTUATION = ".,!?;:";

    private static final String APPEARANCE = "appearance";
    private SharedPreferences appearance;
    private boolean translationEnabled = true;
    private boolean oneHanded = false;
    private boolean numberRow = false;
    private boolean haptics = false;
    private boolean sound = false;
    private boolean popups = true;
    private boolean symbolsOnHold = true;
    private boolean glideTyping = true;
    private boolean glideTrail = true;
    private boolean autoCorrect = true;
    private boolean autoCap = true;
    private boolean doubleSpacePeriod = true;
    private boolean gestures = true;
    private boolean lightKeys = false;
    private int keyHeight = 49;
    private int gap = 2;
    private int radius = 6;
    private int fontSize = 22;
    private int keyColor = KEY_BACKGROUND;
    private int surfaceColor = BACKGROUND;
    private int specialColor = SPECIAL_BACKGROUND;
    private int accentColor = ACCENT_BACKGROUND;
    private int keyText = TEXT;
    private int accentText = TEXT;
    /** Text and icons in the suggestion strip (dark on light themes). */
    private int stripText = 0xffd6e2f2;
    private int stripDivider = 0x33ffffff;
    private boolean animations = true;
    private boolean clipboardHistory = true;
    /** Japanese 12-key flick layout instead of romaji QWERTY. */
    private boolean flickLayout;
    private boolean jaPredict = true;
    /** Candidate panel: the part (文節) of the conversion being edited, or -1. */
    private int segFocus = -1;
    /** The last Japanese word committed, for next-word suggestions (cleared once the text moves on). */
    private String jaPrevSurface = "";
    private KanaKanjiConverter.Segment jaPrevSegment;

    /** Flick keys: centre, ← left, ↑ up, → right, ↓ down. */
    private static final java.util.Map<String, String[]> FLICK = new java.util.HashMap<>();
    static {
        String[][] rows = {
            {"あ", "あ", "い", "う", "え", "お"}, {"か", "か", "き", "く", "け", "こ"}, {"さ", "さ", "し", "す", "せ", "そ"},
            {"た", "た", "ち", "つ", "て", "と"}, {"な", "な", "に", "ぬ", "ね", "の"}, {"は", "は", "ひ", "ふ", "へ", "ほ"},
            {"ま", "ま", "み", "む", "め", "も"}, {"や", "や", "「", "ゆ", "」", "よ"}, {"ら", "ら", "り", "る", "れ", "ろ"},
            {"わ", "わ", "を", "ん", "ー", ""}, {"、", "、", "。", "？", "！", "…"},
        };
        for (String[] r : rows) FLICK.put(r[0], java.util.Arrays.copyOfRange(r, 1, r.length));
    }

    // Japanese conversion, learning mode and utilities.
    private List<KanaKanjiConverter.Candidate> jaCandidates = new ArrayList<>();
    private int jaSelected = -1;
    private boolean candidatesExpanded;
    private boolean learningMode;
    private boolean clipboardPanel;
    private LinearLayout learnPanel;
    private LinearLayout learnActions;
    private android.speech.tts.TextToSpeech tts;
    private boolean ttsReady;
    private android.speech.SpeechRecognizer recognizer;
    private boolean listening;
    private android.content.ClipboardManager.OnPrimaryClipChangedListener clipListener;
    private PopupWindow keyPopup;
    private PopupWindow altPopup;
    private LinearLayout toolsRow;
    private LinearLayout root;
    private KeyboardSurface keysContainer;
    private LinearLayout suggestionsContainer;
    private TextView translateView;
    private TextView directionView;
    private TextView explanationView;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable pendingTranslate;
    private Translator enToJa;
    private Translator jaToEn;
    private long requestVersion;
    private boolean japaneseInput;
    private boolean shift;
    private boolean capsLock;
    private long lastShiftTap;
    private boolean symbols;
    private boolean symbolsPage2;
    private boolean emoji;
    private int emojiCategory = 1;
    private boolean numberField;
    private boolean privateField;
    private boolean explaining;
    private String romaji = "";
    private String latestSourceRaw = "";
    private String latestSourceTrim = "";
    private String latestTranslation = "";
    /** The translation bar shows Smart mode's (on-device AI) version. */
    private boolean smartTranslation;
    private AudioManager audio;
    /** Backspace held: this many single-letter repeats (see TypingText.backspaceRepeatDelay) before whole words. */
    static final int WORD_REPEAT_AFTER = 45;
    /** Backspace slide-to-select starts after this many dp. */
    static final int SWIPE_START_DP = 40;
    /** Smart mode for the current translation: "" idle, "…" waiting, otherwise why it failed. */
    private String smartState = "";
    /** The downloadable natural-translation model: "" idle, "…" working, otherwise why it failed. */
    private String naturalState = "";
    /** The translation bar shows the natural-translation model's version. */
    private boolean naturalTranslation;
    private NaturalModel.Client natural;
    private Runnable pendingNatural;
    /** AI translations already made, by style + English text, so they survive the round trip. */
    private final java.util.Map<String, String> aiTranslations = new java.util.LinkedHashMap<String, String>(32, .75f, true) {
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, String> e) { return size() > 40; }
    };

    // Gboard-style typing state.
    private final List<KeyView> letterKeys = new ArrayList<>();
    private KeyView shiftKey;
    private List<String> altOptions = new ArrayList<>();
    private int altIndex;
    private int altLeft;
    private int altCell;
    private LinearLayout altRow;
    private final List<KeyView> allKeys = new ArrayList<>();
    private final TouchModel touchModel = new TouchModel();
    private int calibratedWords;
    /** Where each letter of the word being typed was touched (surface coordinates). */
    private final List<float[]> wordTaps = new ArrayList<>();
    private final StringBuilder wordTapLetters = new StringBuilder();
    private KeyView lastTouchKey;
    private float lastTouchX, lastTouchY;
    private Autocorrect engine;
    private String decodedWord;
    private int decodedTaps = -1;
    private Autocorrect.Result decoded;
    private String glideWord = "";
    private List<String> glideAlternatives = new ArrayList<>();
    /** After a glide, the next tapped letter starts a new word with a space, as in Gboard. */
    private boolean phantomSpace;
    /** The space before the cursor was inserted by the keyboard (suggestion pick), not typed. */
    private boolean autoSpace;
    private long lastSpaceTime;
    private boolean shiftHeld;
    private boolean typedWhileShiftHeld;
    private long lastKeyTime;

    private int dp(float value) { return (int)(value * getResources().getDisplayMetrics().density + .5f); }

    /** A key that can also draw its long-press hint (digit or symbol) in the corner. */
    @android.annotation.SuppressLint("AppCompatCustomView")   // the keyboard doesn't use AppCompat
    static final class KeyView extends TextView {
        String id = "";
        String hint;
        /** Touch logic for this key; called by KeyboardSurface (or directly in the emoji panel). */
        View.OnTouchListener handler;
        boolean isLetter() { return id.length() == 1 && id.charAt(0) >= 'a' && id.charAt(0) <= 'z'; }
        boolean isCharacter() { return id.length() == 1 && !FUNCTION_KEYS.contains(id); }
        private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        KeyView(Context context) { super(context); }
        static boolean animate = true;
        @Override public void setPressed(boolean pressed) {
            boolean was = isPressed();
            super.setPressed(pressed);
            if (!animate || was == pressed) return;
            animate().cancel();
            animate().scaleX(pressed ? 0.93f : 1f).scaleY(pressed ? 0.93f : 1f)
                    .setDuration(pressed ? 45 : 110).start();
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (hint == null) return;
            hintPaint.setColor(getCurrentTextColor());
            hintPaint.setAlpha(140);
            hintPaint.setTextSize(getTextSize() * 0.46f);
            hintPaint.setTextAlign(Paint.Align.RIGHT);
            float pad = getResources().getDisplayMetrics().density * 5.5f;
            canvas.drawText(hint, getWidth() - pad, pad + hintPaint.getTextSize(), hintPaint);
        }
    }

    @Override public void onCreate() {
        super.onCreate();
        // Gemini Nano answers only the app on screen, so ✨ opens an invisible screen for a moment.
        // Android hides the keyboard when that happens; bring it back once the screen closes.
        SmartActivity.closedListener = this::bringKeyboardBack;
        CrashLog.install(this);
        // Re-check Premium with Google Play twice a day at most. Only the product type is sent.
        PlayBilling.refreshIfStale(this);
        appearance = getSharedPreferences(APPEARANCE, MODE_PRIVATE);
        loadAppearance();
        WordSuggestions.initialize(this);
        JapaneseEngine.warmUp(this);
        touchModel.load(this);
        watchClipboard();
        enToJa = TranslationModels.create(true);
        jaToEn = TranslationModels.create(false);
        Smart.refresh(this, null);
    }

    private void loadAppearance() {
        if (appearance == null) return;
        translationEnabled = appearance.getBoolean("translation", true);
        oneHanded = appearance.getBoolean("onehand", false);
        numberRow = appearance.getBoolean("numbers", false);
        haptics = appearance.getBoolean("haptics", false);
        sound = appearance.getBoolean("sound", false);
        popups = appearance.getBoolean("popups", true);
        symbolsOnHold = appearance.getBoolean("longpress", true);
        glideTyping = appearance.getBoolean("glide", true);
        glideTrail = appearance.getBoolean("glidetrail", true);
        autoCorrect = appearance.getBoolean("autocorrect", true);
        autoCap = appearance.getBoolean("autocap", true);
        doubleSpacePeriod = appearance.getBoolean("doublespace", true);
        gestures = appearance.getBoolean("gestures", true);
        // Defaults follow Gboard's phone proportions: ~54dp rows, ~6dp between keys.
        keyHeight = appearance.getInt("height", 54);
        gap = appearance.getInt("spacing", 3);
        radius = appearance.getInt("radius", 7);
        fontSize = appearance.getInt("font", 22);
        learningMode = appearance.getBoolean("learning_mode", false);
        animations = appearance.getBoolean("animations", true);
        KeyView.animate = animations;
        clipboardHistory = appearance.getBoolean("clipboard", true);
        flickLayout = "flick".equals(appearance.getString("ja_layout", "qwerty"));
        jaPredict = appearance.getBoolean("ja_predict", true);
        applyTheme(KeyboardTheme.resolve(appearance, Premium.themeAllowed(this, KeyboardTheme.selected(appearance))));
    }

    private void applyTheme(KeyboardTheme t) {
        lightKeys = t.light;
        surfaceColor = t.surface;
        keyColor = t.key;
        specialColor = t.special;
        accentColor = t.accent;
        keyText = t.text;
        accentText = t.accentText;
        stripText = t.light ? 0xff3c4043 : 0xffd6e2f2;
        stripDivider = t.light ? 0x33000000 : 0x33ffffff;
    }

    @Override public void onDestroy() {
        SmartActivity.closedListener = null;
        stopWatchdog();
        decoder.shutdownNow();
        destroyKeyPopup();
        requestVersion++;
        if (pendingTranslate != null) handler.removeCallbacks(pendingTranslate);
        if (pendingNatural != null) handler.removeCallbacks(pendingNatural);
        if (natural != null) natural.close();
        dismissKeyPopup();
        dismissAlternates();
        if (enToJa != null) enToJa.close();
        if (jaToEn != null) jaToEn.close();
        stopVoice();
        if (tts != null) { tts.shutdown(); tts = null; }
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null && clipListener != null) cm.removePrimaryClipChangedListener(clipListener);
        } catch (Exception ignored) {}
        super.onDestroy();
    }

    @Override public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info, restarting);
        romaji = "";
        jaCandidates = new ArrayList<>();
        jaSelected = -1;
        candidatesExpanded = false;
        clipboardPanel = false;
        shift = false;
        capsLock = false;
        symbols = false;
        symbolsPage2 = false;
        emoji = false;
        clearGlide();
        clearTaps();
        phantomSpace = false;
        autoSpace = false;
        lastSpaceTime = 0;
        latestSourceRaw = "";
        latestSourceTrim = "";
        latestTranslation = "";
        requestVersion++;
        if (pendingTranslate != null) handler.removeCallbacks(pendingTranslate);
        int inputType = info == null ? InputType.TYPE_CLASS_TEXT : info.inputType;
        int clazz = inputType & InputType.TYPE_MASK_CLASS;
        int variation = inputType & InputType.TYPE_MASK_VARIATION;
        numberField = clazz == InputType.TYPE_CLASS_NUMBER || clazz == InputType.TYPE_CLASS_PHONE
                || clazz == InputType.TYPE_CLASS_DATETIME;
        privateField = (clazz == InputType.TYPE_CLASS_TEXT
                && (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD))
                || (clazz == InputType.TYPE_CLASS_NUMBER
                && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        // Incognito tabs and other fields that ask keyboards not to learn: nothing is saved.
        boolean noLearning = info != null && (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0;
        TypingPrivacy.setPaused(privateField || noLearning);
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        startWatchdog();
        touchModel.load(this);
        Smart.refreshIfStale(this);
        engine = null;
        if (root != null) {
            loadAppearance();
            applyAppearance();
            rebuildKeys();
            updateAutoShift();
            renderSuggestions();
            updateTranslationBar();
            queueTranslation();
        }
    }

    @Override public void onFinishInputView(boolean finishingInput) {
        stopWatchdog();
        touchModel.save(this);
        stopVoice();
        destroyKeyPopup();
        dismissAlternates();
        super.onFinishInputView(finishingInput);
    }

    @Override public void onUpdateSelection(int oldSelStart, int oldSelEnd, int newSelStart, int newSelEnd,
                                            int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd);
        // Our own edits also report here a moment later; only react to the user moving the cursor.
        if (SystemClock.uptimeMillis() - lastKeyTime < 400) return;
        if (!romaji.isEmpty()) return;
        clearGlide();
        clearTaps();
        phantomSpace = false;
        autoSpace = false;
        lastAutoOriginal = "";
        lastAutoCorrected = "";
        updateAutoShift();
        renderSuggestions();
    }

    @Override public View onCreateInputView() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(3), dp(3), dp(3), dp(6));
        // Android 15+ draws the keyboard window behind the navigation bar (edge-to-edge): keep the
        // keys above it, and the keyboard's own colour underneath it.
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.navigationBars()
                        | android.view.WindowInsets.Type.displayCutout());
                v.setPadding(dp(3) + bars.left, dp(3), dp(3) + bars.right, dp(6) + bars.bottom);
                return insets;
            });
            root.requestApplyInsets();
        }
        applyAppearance();

        // One compact strip: translation preview OR word suggestions, never stacked.
        suggestionsContainer = horizontal();
        suggestionsContainer.setPadding(dp(3), dp(2), dp(3), dp(2));
        root.addView(suggestionsContainer, new LinearLayout.LayoutParams(-1, dp(46)));

        directionView = toolbarButton("EN → 日本語", stripText);
        translateView = new TextView(this);
        translateView.setTextColor(stripText);
        translateView.setTextSize(13);
        translateView.setSingleLine(true);
        translateView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        translateView.setGravity(Gravity.CENTER_VERTICAL);
        translateView.setPadding(dp(7), 0, dp(7), 0);
        translateView.setOnClickListener(v -> onTranslationTap());
        // Keep the translation bar inside the same 42dp strip as predictions.
        // The direction switch and optional explanation live in that strip too.

        // Learning / explanation panel: notes on what you type, with save, listen and fix actions.
        learnPanel = new LinearLayout(this);
        learnPanel.setOrientation(LinearLayout.VERTICAL);
        learnPanel.setPadding(dp(12), dp(8), dp(8), dp(4));
        explanationView = new TextView(this);
        explanationView.setTextSize(13);
        explanationView.setMaxLines(6);
        explanationView.setVerticalScrollBarEnabled(true);
        explanationView.setMovementMethod(new android.text.method.ScrollingMovementMethod());
        learnPanel.addView(explanationView, new LinearLayout.LayoutParams(-1, -2));
        learnActions = horizontal();
        learnActions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        learnPanel.addView(learnActions, new LinearLayout.LayoutParams(-1, dp(34)));
        LinearLayout.LayoutParams explanationLp = new LinearLayout.LayoutParams(-1, -2);
        explanationLp.setMargins(dp(3), 0, dp(3), dp(4));
        root.addView(learnPanel, explanationLp);
        learnPanel.setVisibility(View.GONE);
        styleLearnPanel();

        keysContainer = new KeyboardSurface(this);
        keysContainer.setListener(this);
        if (oneHanded) {
            keysContainer.setScaleX(.80f);
            keysContainer.setPivotX(getResources().getDisplayMetrics().widthPixels);
        } else keysContainer.setScaleX(1f);
        root.addView(keysContainer);

        rebuildKeys();
        updateAutoShift();
        renderSuggestions();
        updateTranslationBar();
        applyAppearance();
        return root;
    }

    private void applyAppearance() {
        if (root == null) return;
        if (appearance == null) return;
        loadAppearance();
        String background = appearance.getString("background", "transparent");
        if ("transparent".equals(background)) root.setBackgroundColor((surfaceColor & 0x00ffffff) | 0xe8000000);
        else if ("image".equals(background)) {
            String path = appearance.getString("image_path", "");
            try {
                java.io.InputStream stream = getContentResolver().openInputStream(android.net.Uri.parse(path));
                android.graphics.Bitmap bmp = BitmapFactory.decodeStream(stream);
                if (stream != null) stream.close();
                if (bmp != null) root.setBackground(new BitmapDrawable(getResources(), bmp));
                else root.setBackgroundColor(surfaceColor);
            } catch (Exception ignored) { root.setBackgroundColor(surfaceColor); }
        } else root.setBackgroundColor(surfaceColor);
        if (keysContainer != null) {
            keysContainer.setShowTrail(glideTrail);
            keysContainer.setTrailColor(lightKeys ? 0xc03473d9 : 0xd08ab4f8);
        }
        if (toolsRow != null) toolsRow.setVisibility(View.VISIBLE);
        if (suggestionsContainer != null) renderSuggestions();
        styleLearnPanel();
    }

    private LinearLayout horizontal() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.HORIZONTAL);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        return bg;
    }

    /** Blend toward white (dark theme) or black (light keys) for the pressed state. */
    private int pressedColor(int color) {
        int target = lightKeys ? 0xff000000 : 0xffffffff;
        float t = lightKeys ? .12f : .16f;
        int r = (int)(((color >> 16) & 0xff) * (1 - t) + ((target >> 16) & 0xff) * t);
        int g = (int)(((color >> 8) & 0xff) * (1 - t) + ((target >> 8) & 0xff) * t);
        int b = (int)((color & 0xff) * (1 - t) + (target & 0xff) * t);
        return 0xff000000 | (r << 16) | (g << 8) | b;
    }

    /** Space above and below each key's visible shape (Gboard leaves more between rows than keys). */
    private float verticalGap() { return gap * 1.5f + 0.5f; }

    private Drawable keyBackground(int color) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_pressed},
                new InsetDrawable(round(pressedColor(color), radius), dp(gap), dp(verticalGap()), dp(gap), dp(verticalGap())));
        states.addState(new int[] {},
                new InsetDrawable(round(color, radius), dp(gap), dp(verticalGap()), dp(gap), dp(verticalGap())));
        return states;
    }

    private TextView toolbarButton(String title, int color) {
        TextView view = new TextView(this);
        view.setText(title);
        view.setTextSize(13);
        view.setTextColor(color);
        view.setGravity(Gravity.CENTER);
        return view;
    }

    private void rebuildKeys() {
        if (keysContainer == null) return;
        dismissKeyPopup();
        dismissAlternates();
        keysContainer.removeAllViews();
        letterKeys.clear();
        allKeys.clear();
        engine = null;
        decoded = null;
        shiftKey = null;
        if (directionView != null) directionView.setText(japaneseInput ? "日本語 → EN" : "EN → 日本語");
        if (clipboardPanel && !numberField) { buildClipboardPanel(); return; }
        if (candidatesExpanded && japaneseInput && !romaji.isEmpty()) { buildCandidatePanel(); return; }
        if (emoji && !numberField) { buildEmojiPanel(); return; }
        if (japaneseInput && flickLayout && !numberField && !symbols) { buildFlickKeys(); return; }
        if (numberRow && !numberField && !symbols) {
            keyRow(new String[] {"1","2","3","4","5","6","7","8","9","0"}, null, 0, 0.8f);
        }
        if (numberField) {
            keyRow(new String[] {"1", "2", "3"}, new float[] {1,1,1});
            keyRow(new String[] {"4", "5", "6"}, new float[] {1,1,1});
            keyRow(new String[] {"7", "8", "9"}, new float[] {1,1,1});
            keyRow(new String[] {"-", "0", "."}, new float[] {1,1,1});
            keyRow(new String[] {"⌫", "space", "↵"}, new float[] {1,2,1});
            return;
        }
        if (symbols && symbolsPage2) {
            keyRow(new String[] {"~","`","|","•","√","π","÷","×","¶","∆"}, null);
            keyRow(new String[] {"£","¢","€","¥","^","°","=","{","}","\\"}, null);
            keyRow(new String[] {"?123","%","©","✓","[","]","<",">","⌫"},
                    new float[] {1.5f,1,1,1,1,1,1,1,1.5f});
            keyRow(new String[] {"ABC", "🌐", ",", "space", ".", "↵"},
                    new float[] {1.5f, 1, 1, 4, 1, 1.5f});
            return;
        }
        if (symbols) {
            keyRow(new String[] {"1","2","3","4","5","6","7","8","9","0"}, null);
            keyRow(new String[] {"@","#","$","_","&","-","+","(",")","/"}, null);
            keyRow(new String[] {"=\\<","*","\"","'",":",";","!","?","⌫"},
                    new float[] {1.5f,1,1,1,1,1,1,1,1.5f});
            keyRow(new String[] {"ABC", "🌐", ",", "space", ".", "↵"},
                    new float[] {1.5f, 1, 1, 4, 1, 1.5f});
            return;
        }
        keyRow(new String[] {"q","w","e","r","t","y","u","i","o","p"}, null);
        keyRow(new String[] {"a","s","d","f","g","h","j","k","l"}, null);
        keyRow(new String[] {"⇧","z","x","c","v","b","n","m","⌫"},
                new float[] {1.5f,1,1,1,1,1,1,1,1.5f});
        keyRow(new String[] {"?123", ",", "☺", "space", ".", "↵"},
                new float[] {1.5f,1,1,4,1,1.5f});
        refreshShiftState();
    }

    private boolean isLetterId(String id) {
        return id.length() == 1 && id.charAt(0) >= 'a' && id.charAt(0) <= 'z';
    }

    private boolean isCharacterKey(String id) {
        return id.length() == 1 && !FUNCTION_KEYS.contains(id);
    }

    private boolean upperCase() { return (shift || capsLock) && !japaneseInput; }

    private void keyRow(String[] keys, float[] widths) {
        // Gboard indents the middle letter row by half a key on each side.
        boolean homeRow = !symbols && !numberField && keys.length == 9 && keys[0].equals("a");
        keyRow(keys, widths, homeRow ? 0.5f : 0, 1f);
    }

    /** @param indent blank space at each end, in key widths (touches there go to the nearest key). */
    private void keyRow(String[] keys, float[] widths, float indent, float heightScale) {
        LinearLayout row = horizontal();
        row.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, (int) (dp(keyHeight) * heightScale));
        keysContainer.addView(row, rowParams);
        if (indent > 0) row.addView(new View(this), new LinearLayout.LayoutParams(0, -1, indent));
        int textColor = keyText;
        for (int i = 0; i < keys.length; i++) {
            final String id = keys[i];
            float weight = widths == null ? 1f : widths[i];
            final KeyView key = new KeyView(this);
            key.id = id;
            String label = id;
            if (isLetterId(id) && upperCase()) label = id.toUpperCase(Locale.ROOT);
            if (id.equals("space")) label = japaneseInput ? "スペース" : "English";
            if (id.equals("🌐")) label = japaneseInput ? "かな" : "EN";
            if (id.equals("↵")) label = enterLabel();
            if (id.startsWith("flick:")) label = id.substring(6);
            key.setText(label);
            key.setTextColor(id.equals("↵") ? accentText : textColor);
            if (id.equals("space")) key.setTextColor((textColor & 0x00ffffff) | 0x80000000);
            key.setTextSize(id.equals("space") ? 12 : id.length() > 2 || label.length() > 2 ? 14 : fontSize);
            key.setGravity(Gravity.CENTER);
            key.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
            boolean special = id.equals("⇧") || id.equals("⌫") || id.equals("?123")
                    || id.equals("ABC") || id.equals("🌐") || id.equals("=\\<")
                    || id.equals("◂") || id.equals("▸") || id.equals("゛小") || (flickLayout && japaneseInput && id.equals("☺"));
            int bg = id.equals("↵") ? accentColor : special ? specialColor : keyColor;
            if (!special && !id.equals("↵")) bg = keyColor;
            key.setBackground(keyBackground(bg));
            // Keep the whole weighted cell tappable; only the drawable has a small inset.
            key.setPadding(0, 0, 0, 0);
            LinearLayout.LayoutParams keyLp = new LinearLayout.LayoutParams(0, -1, weight);
            keyLp.setMargins(0, 0, 0, 0);
            row.addView(key, keyLp);

            if (isLetterId(id)) {
                letterKeys.add(key);
                if (symbolsOnHold) key.hint = KeyAlternates.hint(id);
            }
            if (id.equals("⇧")) shiftKey = key;

            if (id.equals("⌫")) key.handler = backspaceTouch();
            else if (id.equals("space")) key.handler = spaceTouch();
            else if (id.startsWith("flick:")) key.handler = flickTouch(key);
            else if (isCharacterKey(id)) key.handler = characterTouch(key);
            else {
                key.handler = functionTouch(id);
            }
            key.setOnTouchListener(key.handler);
            allKeys.add(key);
        }
        if (indent > 0) row.addView(new View(this), new LinearLayout.LayoutParams(0, -1, indent));
    }

    private String enterLabel() {
        EditorInfo info = getCurrentInputEditorInfo();
        int action = info == null ? EditorInfo.IME_ACTION_NONE : (info.imeOptions & EditorInfo.IME_MASK_ACTION);
        if (info != null && (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) return "↵";
        switch (action) {
            case EditorInfo.IME_ACTION_SEARCH: return "🔍";
            case EditorInfo.IME_ACTION_SEND: return "➤";
            case EditorInfo.IME_ACTION_GO: return "→";
            case EditorInfo.IME_ACTION_NEXT: return "⇥";
            case EditorInfo.IME_ACTION_DONE: return "✓";
            default: return "↵";
        }
    }

    // ----- Shift / caps lock / auto-capitalisation -------------------------------------------

    private void refreshShiftState() {
        boolean upper = upperCase();
        for (KeyView key : letterKeys) {
            String label = upper ? key.id.toUpperCase(Locale.ROOT) : key.id;
            if (!label.contentEquals(key.getText())) key.setText(label);
        }
        if (shiftKey != null) {
            shiftKey.setText(capsLock ? "⇪" : shift ? "⬆" : "⇧");
            shiftKey.setBackground(keyBackground(capsLock ? accentColor : specialColor));
            shiftKey.setTextColor(capsLock ? accentText : keyText);
        }
    }

    private void onShiftKey() {
        long now = SystemClock.uptimeMillis();
        if (capsLock) { capsLock = false; shift = false; }
        else if (shift && now - lastShiftTap < DOUBLE_TAP_MS) { capsLock = true; shift = true; }
        else shift = !shift;
        lastShiftTap = now;
        refreshShiftState();
    }

    /** Which capitalisation the editor asked for (sentence-start capitals by default for chat fields). */
    private int capsModeFlags() {
        EditorInfo info = getCurrentInputEditorInfo();
        if (info == null) return 0;
        int type = info.inputType;
        if ((type & InputType.TYPE_MASK_CLASS) != InputType.TYPE_CLASS_TEXT) return 0;
        int flags = type & (InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
                | InputType.TYPE_TEXT_FLAG_CAP_WORDS | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        if (flags == 0) {
            int variation = type & InputType.TYPE_MASK_VARIATION;
            if (variation == InputType.TYPE_TEXT_VARIATION_NORMAL
                    || variation == InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE
                    || variation == InputType.TYPE_TEXT_VARIATION_LONG_MESSAGE
                    || variation == InputType.TYPE_TEXT_VARIATION_EMAIL_SUBJECT)
                flags = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
        }
        return flags;
    }

    private void updateAutoShift() {
        if (capsLock || shiftHeld) return;
        boolean want = false;
        if (autoCap && !japaneseInput && !symbols && !emoji && !numberField && !privateField) {
            InputConnection ic = getCurrentInputConnection();
            int flags = capsModeFlags();
            // InputType cap flags share their values with TextUtils.CAP_MODE_*.
            if (ic != null && flags != 0) want = ic.getCursorCapsMode(flags) != 0;
        }
        if (want != shift) { shift = want; refreshShiftState(); }
    }

    // ----- Flick (12-key) Japanese -----------------------------------------------------------

    private void buildFlickKeys() {
        float[] w = {1.15f, 1, 1, 1, 1.15f};
        float h = numberRow ? 1.2f : 1.08f;
        keyRow(new String[] {"?123", "flick:あ", "flick:か", "flick:さ", "⌫"}, w, 0, h);
        keyRow(new String[] {"☺", "flick:た", "flick:な", "flick:は", "space"}, w, 0, h);
        keyRow(new String[] {"🌐", "flick:ま", "flick:や", "flick:ら", "↵"}, w, 0, h);
        keyRow(new String[] {"◂", "゛小", "flick:わ", "flick:、", "▸"}, w, 0, h);
    }

    /** Tap for the key's kana, or flick ← ↑ → ↓ for the rest of its row (か: き く け こ). */
    private View.OnTouchListener flickTouch(KeyView key) {
        final String[] chars = FLICK.get(key.id.substring(6));
        return new View.OnTouchListener() {
            private float startX, startY;
            private int dir;
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = e.getRawX(); startY = e.getRawY(); dir = 0;
                        v.setPressed(true);
                        feedback();
                        showFlickPopup(key, chars, 0);
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        int d = flickDirection(e.getRawX() - startX, e.getRawY() - startY);
                        if (d != dir && d < chars.length && !chars[d].isEmpty()) { dir = d; showFlickPopup(key, chars, d); }
                        return true;
                    }
                    case MotionEvent.ACTION_UP: {
                        v.setPressed(false);
                        dismissKeyPopup();
                        int d = flickDirection(e.getRawX() - startX, e.getRawY() - startY);
                        String ch = d < chars.length && !chars[d].isEmpty() ? chars[d] : chars[0];
                        typeFlick(ch);
                        return true;
                    }
                    case MotionEvent.ACTION_CANCEL:
                        v.setPressed(false);
                        dismissKeyPopup();
                        return true;
                }
                return true;
            }
        };
    }

    private void showFlickPopup(KeyView key, String[] chars, int dir) {
        if (!popups) return;
        showKeyPopup(key, chars[dir]);
    }

    /** 0 = tap, 1 = left, 2 = up, 3 = right, 4 = down. */
    private int flickDirection(float dx, float dy) {
        float t = dp(20);
        if (Math.abs(dx) < t && Math.abs(dy) < t) return 0;
        if (Math.abs(dx) > Math.abs(dy)) return dx < 0 ? 1 : 3;
        return dy < 0 ? 2 : 4;
    }

    private void typeFlick(String ch) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        lastKeyTime = SystemClock.uptimeMillis();
        clearGlide();
        if (Kana.isHiragana(ch.charAt(0))) {
            typeRomaji(ic, ch);   // kana joins the composition, then converts like romaji input
            queueTranslation();
        } else press(ch);
    }

    /** ゛小: か → が, は → ば → ぱ, つ → っ → づ, や → ゃ on the last kana being composed. */
    private void cycleKanaMark() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || romaji.isEmpty()) return;
        char next = Kana.cycleMark(romaji.charAt(romaji.length() - 1));
        if (next == 0) return;
        romaji = romaji.substring(0, romaji.length() - 1) + next;
        refreshJapaneseCandidates();
        ic.setComposingText(RomajiKana.convert(romaji, false), 1);
        if (candidatesExpanded) rebuildKeys();
        renderSuggestions();
        showComposingNotes();
        queueTranslation();
    }

    // ----- Touch handling --------------------------------------------------------------------

    /** Letters, digits and punctuation: preview on press, accent popup on long-press, type on release. */
    private View.OnTouchListener characterTouch(KeyView key) {
        final String id = key.id;
        return new View.OnTouchListener() {
            private boolean longShown;
            private final Runnable longPress = () -> {
                if (numberField) return;
                boolean letter = id.charAt(0) >= 'a' && id.charAt(0) <= 'z';
                List<String> options = KeyAlternates.forKey(id, symbolsOnHold && letter,
                        !(japaneseInput && letter), upperCase());
                if (options.isEmpty()) return;
                longShown = true;
                dismissKeyPopup();
                feedback();
                showAlternates(key, options);
            };
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        longShown = false;
                        v.setPressed(true);
                        feedback();
                        if (popups && Character.isLetterOrDigit(id.charAt(0))) showKeyPopup(key, key.getText().toString());
                        handler.postDelayed(longPress, LONG_PRESS_MS);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (longShown) moveAlternateSelection(e.getRawX());
                        return true;
                    case MotionEvent.ACTION_UP:
                        handler.removeCallbacks(longPress);
                        v.setPressed(false);
                        dismissKeyPopup();
                        if (longShown) {
                            String pick = altIndex >= 0 && altIndex < altOptions.size() ? altOptions.get(altIndex) : null;
                            dismissAlternates();
                            if (pick != null) press(pick);
                        } else press(id);
                        longShown = false;
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        // Also sent when the finger turns into a glide gesture.
                        handler.removeCallbacks(longPress);
                        v.setPressed(false);
                        dismissKeyPopup();
                        dismissAlternates();
                        longShown = false;
                        return true;
                }
                return true;
            }
        };
    }

    /** Shift, ?123, ABC, emoji, globe, enter: act on release; ☺ and 🌐 long-press open the keyboard picker. */
    private View.OnTouchListener functionTouch(String id) {
        boolean picker = id.equals("☺") || id.equals("🌐");
        boolean isShift = id.equals("⇧");
        return new View.OnTouchListener() {
            private boolean longFired;
            private final Runnable longPress = () -> { longFired = true; feedback(); showInputMethodPicker(); };
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        v.setPressed(true);
                        longFired = false;
                        feedback();
                        if (picker) handler.postDelayed(longPress, 450);
                        if (isShift) {
                            // Shift acts on touch-down, so it can be held while tapping letters.
                            press(id);
                            shiftHeld = true;
                            typedWhileShiftHeld = false;
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        v.setPressed(false);
                        handler.removeCallbacks(longPress);
                        if (isShift) releaseShift();
                        else if (!longFired) press(id);
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        v.setPressed(false);
                        handler.removeCallbacks(longPress);
                        if (isShift) releaseShift();
                        return true;
                }
                return true;
            }
        };
    }

    /** Letting go of a held shift after typing with it ends the capitals (shift chording). */
    private void releaseShift() {
        shiftHeld = false;
        if (typedWhileShiftHeld && !capsLock) {
            shift = false;
            refreshShiftState();
            updateAutoShift();
        }
        typedWhileShiftHeld = false;
    }

    /** Hold to repeat (speeding up to whole words); slide left to select words, release to delete them. */
    private View.OnTouchListener backspaceTouch() {
        return new View.OnTouchListener() {
            private final Handler repeatHandler = new Handler(Looper.getMainLooper());
            private boolean repeating, swiping, selectionShown;
            private int repeats;
            private float downX;
            private int origin = -1;
            private int deleteLength;
            private final Runnable repeat = new Runnable() {
                @Override public void run() {
                    if (!repeating) return;
                    repeats++;
                    // Letters for about 3 seconds, then whole words (it used to switch after 1.6 s).
                    if (repeats == WORD_REPEAT_AFTER + 1)
                        CrashLog.event(KotoKeyboardService.this, "backspace", "held 3 s: now deleting whole words");
                    if (repeats > WORD_REPEAT_AFTER) deleteWordBefore(); else backspace();
                    renderSuggestions(); queueTranslation();
                    repeatHandler.postDelayed(this, TypingText.backspaceRepeatDelay(repeats, WORD_REPEAT_AFTER));
                }
            };
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        v.setPressed(true);
                        repeating = true; swiping = false; selectionShown = false;
                        repeats = 0; deleteLength = 0; downX = e.getRawX();
                        feedback();
                        repeatHandler.postDelayed(repeat, TypingText.BACKSPACE_HOLD_MS);
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float pulled = downX - e.getRawX();
                        // A deliberate slide only: a tap that drifts left must not select a word.
                        if (gestures && !swiping && repeats == 0 && pulled > dp(SWIPE_START_DP)) {
                            swiping = true;
                            repeating = false;
                            repeatHandler.removeCallbacks(repeat);
                            finishRomaji();
                            origin = cursorPosition();
                        }
                        if (swiping) {
                            int words = TypingText.backspaceSwipeWords(pulled / getResources().getDisplayMetrics().density);
                            InputConnection ic = getCurrentInputConnection();
                            if (ic == null) return true;
                            CharSequence before = ic.getTextBeforeCursor(400, 0);
                            int length = before == null ? 0 : TypingText.wordsBackLength(before.toString(), words);
                            if (length != deleteLength) {
                                deleteLength = length;
                                if (origin >= 0) {
                                    ic.setSelection(origin - length, origin);
                                    selectionShown = true;
                                }
                                feedback();
                            }
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                        v.setPressed(false);
                        repeating = false; repeatHandler.removeCallbacks(repeat);
                        lastKeyTime = SystemClock.uptimeMillis();
                        if (swiping) {
                            InputConnection ic = getCurrentInputConnection();
                            if (ic != null) {
                                ic.beginBatchEdit();
                                if (selectionShown) ic.setSelection(origin, origin);
                                if (deleteLength > 0) {
                                    ic.deleteSurroundingText(deleteLength, 0);
                                    CrashLog.event(KotoKeyboardService.this, "backspace", "slide deleted " + deleteLength + " characters");
                                }
                                clearTaps();
                                ic.endBatchEdit();
                            }
                            clearGlide();
                        } else if (repeats == 0) backspace();
                        // Slid a little but selected nothing: it was a tap.
                        if (swiping && deleteLength == 0) backspace();
                        swiping = false;
                        updateAutoShift();
                        renderSuggestions(); queueTranslation();
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        v.setPressed(false);
                        repeating = false; repeatHandler.removeCallbacks(repeat);
                        if (swiping && selectionShown) {
                            InputConnection ic = getCurrentInputConnection();
                            if (ic != null) ic.setSelection(origin, origin);
                        }
                        swiping = false;
                        return true;
                }
                return true;
            }
        };
    }

    /** Tap for space; slide along the space bar to move the cursor; long-press for the keyboard picker. */
    private View.OnTouchListener spaceTouch() {
        return new View.OnTouchListener() {
            private float downX, stepX;
            private boolean moved, longFired;
            private final Runnable longPress = () -> {
                if (moved) return;
                longFired = true;
                feedback();
                showInputMethodPicker();
            };
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        v.setPressed(true);
                        downX = stepX = e.getRawX();
                        moved = false; longFired = false;
                        feedback();
                        handler.postDelayed(longPress, 550);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        if (!gestures || longFired) return true;
                        if (!moved && Math.abs(e.getRawX() - downX) > dp(16)) {
                            moved = true;
                            stepX = e.getRawX();
                            handler.removeCallbacks(longPress);
                            finishRomaji();
                        }
                        if (moved) {
                            int steps = (int)((e.getRawX() - stepX) / dp(10));
                            if (steps != 0) {
                                moveCursor(steps);
                                stepX += steps * dp(10);
                            }
                        }
                        return true;
                    case MotionEvent.ACTION_UP:
                        v.setPressed(false);
                        handler.removeCallbacks(longPress);
                        if (!moved && !longFired) press("space");
                        else { updateAutoShift(); renderSuggestions(); queueTranslation(); }
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        v.setPressed(false);
                        handler.removeCallbacks(longPress);
                        return true;
                }
                return true;
            }
        };
    }

    private void moveCursor(int steps) {
        clearTaps();
        lastKeyTime = SystemClock.uptimeMillis();
        clearGlide();
        phantomSpace = false;
        autoSpace = false;
        lastAutoOriginal = "";
        lastAutoCorrected = "";
        int code = steps < 0 ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT;
        for (int i = 0; i < Math.abs(steps); i++) sendDownUpKeyEvents(code);
    }

    private int cursorPosition() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return -1;
        try {
            android.view.inputmethod.ExtractedText text =
                    ic.getExtractedText(new android.view.inputmethod.ExtractedTextRequest(), 0);
            if (text == null || text.selectionStart < 0) return -1;
            if (text.selectionStart != text.selectionEnd) return -1;
            return text.startOffset + text.selectionStart;
        } catch (Exception e) { return -1; }
    }

    private void deleteWordBefore() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        if (!romaji.isEmpty()) { backspace(); return; }
        CharSequence before = ic.getTextBeforeCursor(200, 0);
        if (before == null) return;
        int length = TypingText.wordsBackLength(before.toString(), 1);
        if (length > 0) ic.deleteSurroundingText(length, 0);
        clearGlide();
        clearTaps();
    }

    // ----- Popups ----------------------------------------------------------------------------

    /**
     * The letter preview above the finger. One window is made once and moved from key to key:
     * adding and removing a window on every press was the slowest part of a keystroke.
     */
    private TextView keyPreview;
    private int keyPreviewColor;

    private void showKeyPopup(View anchor, String label) {
        if (anchor.getWindowToken() == null) return;
        int x = (anchor.getWidth() - dp(49)) / 2, y = -dp(112);
        try {
            if (keyPopup == null || keyPreview == null || keyPreviewColor != keyColor) {
                destroyKeyPopup();
                keyPreview = toolbarButton(label, keyText);
                keyPreview.setTextSize(27);
                keyPreview.setBackground(round(pressedColor(keyColor), 9));
                keyPreviewColor = keyColor;
                keyPopup = new PopupWindow(keyPreview, dp(49), dp(58), false);
                keyPopup.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));
                keyPopup.setOutsideTouchable(false);
                keyPopup.setTouchable(false);
                keyPopup.setAnimationStyle(0);
            }
            keyPreview.setText(label);
            keyPreview.setVisibility(View.VISIBLE);
            if (keyPopup.isShowing()) keyPopup.update(anchor, x, y, dp(49), dp(58));
            else keyPopup.showAsDropDown(anchor, x, y);
        } catch (Exception e) {
            destroyKeyPopup();
        }
    }

    /** Hide the preview (the window stays, invisible, for the next key). */
    private void dismissKeyPopup() {
        if (keyPreview != null) keyPreview.setVisibility(View.INVISIBLE);
    }

    private void destroyKeyPopup() {
        if (keyPopup != null) { try { keyPopup.dismiss(); } catch (Exception ignored) {} keyPopup = null; }
        keyPreview = null;
    }

    /** Gboard-style long-press bar. Slide along it and release to pick; the first option is preselected. */
    private void showAlternates(View anchor, List<String> options) {
        dismissAlternates();
        altOptions = options;
        altIndex = 0;
        altCell = dp(36);
        altRow = horizontal();
        altRow.setPadding(dp(3), dp(3), dp(3), dp(3));
        altRow.setBackground(round(pressedColor(keyColor), 10));
        for (String option : options) {
            TextView cell = toolbarButton(option, keyText);
            cell.setTextSize(21);
            altRow.addView(cell, new LinearLayout.LayoutParams(altCell, -1));
        }
        int width = altCell * options.size() + dp(6);
        int height = dp(52);
        int[] location = new int[2];
        anchor.getLocationOnScreen(location);
        int screenWidth = getResources().getDisplayMetrics().widthPixels;
        int left = location[0] + anchor.getWidth() / 2 - altCell / 2 - dp(3);
        left = Math.max(0, Math.min(left, screenWidth - width));
        altLeft = left + dp(3);
        altPopup = new PopupWindow(altRow, width, height, false);
        altPopup.setTouchable(false);
        altPopup.setBackgroundDrawable(null);
        try { altPopup.showAsDropDown(anchor, left - location[0], -(anchor.getHeight() + height + dp(4))); }
        catch (Exception ignored) { altPopup = null; }
        highlightAlternate();
    }

    private void moveAlternateSelection(float rawX) {
        if (altPopup == null || altOptions.isEmpty()) return;
        int index = (int) Math.floor((rawX - altLeft) / altCell);
        index = Math.max(0, Math.min(altOptions.size() - 1, index));
        if (index != altIndex) { altIndex = index; highlightAlternate(); }
    }

    private void highlightAlternate() {
        if (altRow == null) return;
        for (int i = 0; i < altRow.getChildCount(); i++) {
            TextView cell = (TextView) altRow.getChildAt(i);
            boolean selected = i == altIndex;
            cell.setBackground(selected ? round(accentColor, 8) : null);
            cell.setTextColor(selected ? accentText : keyText);
        }
    }

    private void dismissAlternates() {
        if (altPopup != null) { altPopup.dismiss(); altPopup = null; }
        altRow = null;
    }

    private void showInputMethodPicker() {
        InputMethodManager imm = (InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.showInputMethodPicker();
    }

    // ----- Emoji panel -----------------------------------------------------------------------

    private void buildEmojiPanel() {
        int rows = numberRow ? 5 : 4;
        int total = rows * dp(keyHeight);
        int tabsHeight = dp(36);
        int bottomHeight = dp(keyHeight);

        LinearLayout tabs = horizontal();
        for (int i = 0; i < EmojiData.TABS.length; i++) {
            final int category = i;
            TextView tab = toolbarButton(EmojiData.TABS[i], keyText);
            tab.setTextSize(17);
            if (i == emojiCategory) tab.setBackground(round(keyColor, 8));
            tab.setOnClickListener(v -> { feedback(); emojiCategory = category; rebuildKeys(); });
            tabs.addView(tab, new LinearLayout.LayoutParams(0, -1, 1));
        }
        keysContainer.addView(tabs, new LinearLayout.LayoutParams(-1, tabsHeight));

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(grid, new ScrollView.LayoutParams(-1, -2));
        String[] list = emojiCategory == 0 ? recentEmoji() : EmojiData.CATEGORIES[emojiCategory];
        if (list.length == 0) {
            TextView empty = toolbarButton("Emoji you use will appear here", stripText);
            grid.addView(empty, new LinearLayout.LayoutParams(-1, dp(80)));
        }
        int perRow = 8;
        for (int start = 0; start < list.length; start += perRow) {
            LinearLayout row = horizontal();
            for (int i = start; i < start + perRow; i++) {
                if (i >= list.length) { row.addView(new View(this), new LinearLayout.LayoutParams(0, -1, 1)); continue; }
                final String value = list[i];
                TextView cell = toolbarButton(value, keyText);
                cell.setTextSize(25);
                cell.setOnClickListener(v -> { feedback(); typeEmoji(value); });
                row.addView(cell, new LinearLayout.LayoutParams(0, -1, 1));
            }
            grid.addView(row, new LinearLayout.LayoutParams(-1, dp(46)));
        }
        keysContainer.addView(scroll, new LinearLayout.LayoutParams(-1, Math.max(dp(80), total - tabsHeight - bottomHeight)));
        keyRow(new String[] {"ABC", "🌐", "space", "⌫"}, new float[] {1.4f, 1.2f, 5f, 1.4f});
    }

    private void typeEmoji(String value) {
        clearTaps();
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        lastKeyTime = SystemClock.uptimeMillis();
        finishRomaji();
        clearGlide();
        phantomSpace = false;
        autoSpace = false;
        ic.commitText(value, 1);
        rememberEmoji(value);
        renderSuggestions();
        queueTranslation();
    }

    private String[] recentEmoji() {
        String stored = getSharedPreferences("emoji", MODE_PRIVATE).getString("recent", "");
        if (stored.isEmpty()) return new String[0];
        return stored.split("\n");
    }

    private void rememberEmoji(String value) {
        List<String> recent = new ArrayList<>(Arrays.asList(recentEmoji()));
        recent.remove(value);
        recent.add(0, value);
        while (recent.size() > 32) recent.remove(recent.size() - 1);
        getSharedPreferences("emoji", MODE_PRIVATE).edit().putString("recent", TextUtils.join("\n", recent)).apply();
    }

    // ----- Glide typing ----------------------------------------------------------------------

    @Override public boolean glideStartAllowed(KeyView key) {
        if (!glideTyping || japaneseInput || symbols || emoji || numberField || privateField) return false;
        return altPopup == null && key.isLetter();
    }

    /** Panels with scrolling lists (emoji, clipboard, all candidates) take touches themselves. */
    @Override public boolean centralTouch() {
        return !emoji && !clipboardPanel && !(candidatesExpanded && japaneseInput && !romaji.isEmpty());
    }

    @Override public boolean isHolding(KeyView key) { return altPopup != null; }

    @Override public void onKeyTouchPoint(KeyView key, float x, float y) {
        lastTouchKey = key;
        lastTouchX = x;
        lastTouchY = y;
    }

    /** Centre of a key in surface coordinates, shifted by where this user habitually touches it. */
    private float[] keyCenter(KeyView key, boolean calibrated) {
        View row = (View) key.getParent();
        float cx = row.getLeft() + key.getLeft() + key.getWidth() / 2f;
        float cy = row.getTop() + key.getTop() + key.getHeight() / 2f;
        if (calibrated && key.isLetter()) {
            cx += touchModel.offsetX(key.id.charAt(0)) * key.getWidth();
            cy += touchModel.offsetY(key.id.charAt(0)) * key.getHeight();
        }
        return new float[] {cx, cy};
    }

    /**
     * Touch zones: the key whose (personally calibrated) centre is closest, measured in key
     * sizes, so gaps, indents and edges all belong to a key. When a touch lands right on the line
     * between two letters, the one that continues a real word wins, like Gboard.
     */
    @Override public KeyView keyAt(float x, float y) {
        KeyView best = null, second = null;
        double bestScore = Double.MAX_VALUE, secondScore = Double.MAX_VALUE;
        for (KeyView key : allKeys) {
            if (key.getParent() == null || key.getWidth() == 0) continue;
            float[] c = keyCenter(key, true);
            double score = Math.max(Math.abs(x - c[0]) / (key.getWidth() / 2f), Math.abs(y - c[1]) / (key.getHeight() / 2f));
            if (score < bestScore) { second = best; secondScore = bestScore; best = key; bestScore = score; }
            else if (score < secondScore) { second = key; secondScore = score; }
        }
        if (best != null && second != null && best.isLetter() && second.isLetter() && !japaneseInput
                && bestScore > 0.6 && secondScore - bestScore < 0.25 && autoCorrect && !privateField) {
            String prefix = phantomSpace ? "" : Lexicon.keyOf(currentEnglishWord());
            if (!prefix.isEmpty()) {
                Lexicon lexicon = WordSuggestions.lexicon();
                if (!lexicon.hasPrefix(prefix + best.id) && lexicon.hasPrefix(prefix + second.id)) return second;
            }
        }
        return best;
    }

    private KeyView letterKeyAt(float x, float y) {
        KeyView key = keyAt(x, y);
        return key != null && key.isLetter() ? key : null;
    }

    @Override public boolean glideStillAllowed() { return altPopup == null; }

    @Override public float glideThreshold() {
        float width = averageKeyWidth();
        // A full key width: fast, sloppy taps slide a little and must stay taps, not glides.
        return Math.max(dp(22), width * 1.0f);
    }


    private float averageKeyHeight() {
        if (letterKeys.isEmpty()) return dp(keyHeight);
        float total = 0;
        for (KeyView key : letterKeys) total += key.getHeight();
        return Math.max(1f, total / letterKeys.size());
    }

    /** Autocorrect working on this keyboard's real geometry and the user's calibration. */
    private Autocorrect engine() {
        if (engine != null) return engine;
        boolean laidOut = !letterKeys.isEmpty() && letterKeys.get(0).getWidth() > 0;
        if (!laidOut) return Autocorrect.withDefaultLayout(WordSuggestions.lexicon());
        Map<Character, float[]> centers = new HashMap<>();
        for (KeyView key : letterKeys) centers.put(key.id.charAt(0), keyCenter(key, true));
        engine = new Autocorrect(WordSuggestions.lexicon(), centers, averageKeyWidth(), averageKeyHeight());
        return engine;
    }

    private float averageKeyWidth() {
        if (letterKeys.isEmpty()) return dp(36);
        float total = 0;
        for (KeyView key : letterKeys) total += key.getWidth();
        return Math.max(1f, total / letterKeys.size());
    }

    @Override public void onGlide(List<float[]> path) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || letterKeys.isEmpty()) return;
        lastKeyTime = SystemClock.uptimeMillis();
        Map<Character, float[]> centers = new HashMap<>();
        for (KeyView key : letterKeys) centers.put(key.id.charAt(0), keyCenter(key, true));
        clearTaps();
        GestureTyping decoder = new GestureTyping(centers, averageKeyWidth());
        List<String> words = decoder.decode(path, WordSuggestions.lexicon(), previousCompletedWord,
                AdaptiveLearning.history(this), 4);
        if (words.isEmpty()) {
            // Probably a sloppy tap that slid a little: type the key it started on.
            KeyView start = path.isEmpty() ? null : letterKeyAt(path.get(0)[0], path.get(0)[1]);
            if (start != null && GestureTyping.length(path) < averageKeyWidth() * 1.5f) press(start.id);
            return;
        }

        List<String> cased = new ArrayList<>();
        for (String w : words) {
            String c = capsLock ? w.toUpperCase(Locale.ROOT)
                    : shift ? Character.toUpperCase(w.charAt(0)) + w.substring(1) : w;
            if (!cased.contains(c)) cased.add(c);
        }
        String word = cased.get(0);
        finishRomaji();
        lastAutoOriginal = "";
        lastAutoCorrected = "";
        ic.beginBatchEdit();
        if (needsSpaceBeforeWord(ic)) ic.commitText(" ", 1);
        ic.commitText(word, 1);
        ic.endBatchEdit();
        AdaptiveLearning.observe(this, previousCompletedWord, word);
        previousCompletedWord = word;
        glideWord = word;
        glideAlternatives = cased;
        phantomSpace = true;
        autoSpace = false;
        if (shift && !capsLock) { shift = false; refreshShiftState(); }
        renderSuggestions();
        queueTranslation();
        updateAutoShift();
    }

    /** True when the character before the cursor would run straight into a new word. */
    private boolean needsSpaceBeforeWord(InputConnection ic) {
        CharSequence before = ic.getTextBeforeCursor(1, 0);
        if (before == null || before.length() == 0) return false;
        char c = before.charAt(0);
        return Character.isLetterOrDigit(c) || ".,!?;:)]}\"…".indexOf(c) >= 0;
    }

    private void replaceGlideWord(String replacement) {
        clearTaps();
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || glideWord.isEmpty()) return;
        lastKeyTime = SystemClock.uptimeMillis();
        CharSequence before = ic.getTextBeforeCursor(glideWord.length(), 0);
        if (before == null || !before.toString().equals(glideWord)) { clearGlide(); renderSuggestions(); return; }
        ic.beginBatchEdit();
        ic.deleteSurroundingText(glideWord.length(), 0);
        ic.commitText(replacement, 1);
        ic.endBatchEdit();
        AdaptiveLearning.observe(this, "", replacement);
        previousCompletedWord = replacement;
        glideWord = replacement;
        renderSuggestions();
        queueTranslation();
    }

    private void clearGlide() {
        glideWord = "";
        glideAlternatives = new ArrayList<>();
    }

    private boolean glideActive() {
        if (glideWord.isEmpty() || glideAlternatives.isEmpty()) return false;
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return false;
        CharSequence before = ic.getTextBeforeCursor(glideWord.length(), 0);
        return before != null && before.toString().equals(glideWord);
    }

    // ----- Feedback --------------------------------------------------------------------------

    private void feedback() {
        if (haptics) {
            try { performHapticFeedbackSafe(); } catch (Exception ignored) {}
        }
        if (sound) {
            try {
                if (audio == null) audio = (AudioManager) getSystemService(AUDIO_SERVICE);
                audio.playSoundEffect(AudioManager.FX_KEY_CLICK, 0.35f);
            }
            catch (Exception ignored) {}
        }
    }

    private void performHapticFeedbackSafe() {
        if (root != null) root.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
    }

    // ----- Typing ----------------------------------------------------------------------------

    private void press(String id) {
        long start = SystemClock.uptimeMillis();
        pressNow(id);
        long ms = SystemClock.uptimeMillis() - start;
        if (ms >= SLOW_MS) CrashLog.event(this, "slow key", keyKind(id) + " took " + ms + " ms");
    }

    /** Slower than this (ms) is written to the diagnostics log. */
    private static final long SLOW_MS = 150;

    /** What kind of key, for the diagnostics log: never the letter itself. */
    private static String keyKind(String id) {
        if (id.length() == 1 && Character.isLetterOrDigit(id.charAt(0))) return "letter";
        switch (id) {
            case "space": return "space";
            case "⌫": return "backspace";
            case "↵": return "enter";
            case "⇧": return "shift";
            case "🌐": return "language";
            default: return "key";
        }
    }

    private void pressNow(String id) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        long now = SystemClock.uptimeMillis();
        lastKeyTime = now;
        boolean wasPhantom = phantomSpace;
        boolean wasAutoSpace = autoSpace;
        phantomSpace = false;
        if (!id.equals("⌫")) clearGlide();
        if (!id.equals("space")) lastSpaceTime = 0;
        switch (id) {
            case "🌐": changeLanguage(); return;
            case "▴": candidatesExpanded = false; segFocus = -1; rebuildKeys(); renderSuggestions(); return;
            case "゛小": cycleKanaMark(); return;
            case "◂":
                if (romaji.isEmpty()) moveCursor(-1);
                return;
            case "▸":
                // Like Gboard's flick →: confirm what's being composed, otherwise move right.
                if (!romaji.isEmpty()) { finishRomaji(); renderSuggestions(); queueTranslation(); }
                else moveCursor(1);
                return;
            case "☺":
                finishRomaji();
                clipboardPanel = false;
                emoji = true;
                if (recentEmoji().length == 0 && emojiCategory == 0) emojiCategory = 1;
                rebuildKeys();
                renderSuggestions();
                return;
            case "?123": finishRomaji(); clipboardPanel = false; symbols = true; symbolsPage2 = false; emoji = false; rebuildKeys(); renderSuggestions(); return;
            case "=\\<": symbolsPage2 = true; rebuildKeys(); return;
            case "ABC":
                finishRomaji(); symbols = false; symbolsPage2 = false; emoji = false; clipboardPanel = false;
                rebuildKeys(); updateAutoShift(); renderSuggestions(); return;
            case "⇧": onShiftKey(); return;
            case "⌫": autoSpace = false; backspace(); break;
            case "space":
                autoSpace = false;
                if (japaneseInput && !symbols && !numberField) {
                    if (!romaji.isEmpty() && !jaCandidates.isEmpty()) {
                        // Space converts: each press moves to the next candidate, as in Japanese keyboards.
                        selectJapaneseCandidate((jaSelected + 1) % jaCandidates.size());
                        break;
                    }
                    finishRomaji(); ic.commitText(" ", 1);
                } else {
                    CharSequence lastTwo = ic.getTextBeforeCursor(2, 0);
                    if (doubleSpacePeriod && !privateField && !numberField && now - lastSpaceTime < DOUBLE_SPACE_MS
                            && lastTwo != null && lastTwo.length() == 2 && lastTwo.charAt(1) == ' '
                            && (Character.isLetterOrDigit(lastTwo.charAt(0)) || ")\"'".indexOf(lastTwo.charAt(0)) >= 0)) {
                        // Double-tap space: "word " becomes "word. "
                        ic.beginBatchEdit();
                        ic.deleteSurroundingText(1, 0);
                        ic.commitText(". ", 1);
                        ic.endBatchEdit();
                        lastSpaceTime = 0;
                        lastAutoOriginal = "";
                        lastAutoCorrected = "";
                        break;
                    }
                    lastAutoOriginal = "";
                    lastAutoCorrected = "";
                    String typed = currentEnglishWord();
                    List<float[]> taps = tapsFor(typed);
                    autoCorrectLastWord();
                    CharSequence trailing = ic.getTextBeforeCursor(1, 0);
                    // Don't double up after a space the keyboard inserted itself (suggestion pick).
                    if (!(wasAutoSpace && trailing != null && trailing.toString().endsWith(" ")))
                        ic.commitText(" ", 1);
                    lastSpaceTime = now;
                    if (!typed.isEmpty()) {
                        // After "its fine" → "it's fine", the word just typed is the last one.
                        String last = lastAutoCorrected.substring(lastAutoCorrected.lastIndexOf(' ') + 1);
                        String corrected = last.isEmpty() ? typed : last;
                        boolean kept = corrected.equals(typed);
                        // A new word (a name, slang) joins the dictionary the second time it's typed,
                        // so one-off typos don't get learned.
                        if (kept && !WordSuggestions.isKnown(typed) && AdaptiveLearning.count(this, typed) >= 1)
                            learnWord(typed);
                        if (kept && taps != null && WordSuggestions.isKnown(typed)) calibrate(typed, taps);
                        AdaptiveLearning.observe(this, previousCompletedWord, corrected);
                        previousCompletedWord = corrected;
                    }
                    clearTaps();
                }
                break;
            case "↵":
                autoSpace = false;
                lastAutoOriginal = "";
                lastAutoCorrected = "";
                if (japaneseInput && !romaji.isEmpty()) {
                    // Enter confirms what's being composed (the highlighted conversion or the kana).
                    finishRomaji();
                    renderSuggestions();
                    queueTranslation();
                    return;
                }
                finishRomaji();
                EditorInfo info = getCurrentInputEditorInfo();
                int action = info == null ? EditorInfo.IME_ACTION_NONE : (info.imeOptions & EditorInfo.IME_MASK_ACTION);
                boolean noEnterAction = info != null && (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
                if (!noEnterAction && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
                    if (!ic.performEditorAction(action)) ic.commitText("\n", 1);
                } else ic.commitText("\n", 1);
                previousCompletedWord = "";
                clearTaps();
                break;
            default:
                autoSpace = false;
                lastAutoOriginal = "";
                lastAutoCorrected = "";
                if (japaneseInput && !symbols && !numberField && id.length() == 1
                        && id.charAt(0) >= 'a' && id.charAt(0) <= 'z') {
                    typeRomaji(ic, id);
                } else {
                    finishRomaji();
                    String str = id;
                    if (japaneseInput && !symbols && !numberField && id.equals(".")) str = "。";
                    if (japaneseInput && !symbols && !numberField && id.equals(",")) str = "、";
                    boolean letter = str.length() == 1 && Character.isLetter(str.charAt(0));
                    if (upperCase() && letter) {
                        str = str.toUpperCase(Locale.ROOT);
                        if (shiftHeld) typedWhileShiftHeld = true;
                        else if (!capsLock) { shift = false; refreshShiftState(); }
                    }
                    boolean englishText = !japaneseInput && !numberField && !privateField;
                    if (englishText && wasPhantom && (letter || Character.isDigit(str.charAt(0)))) {
                        // Tapping after a glided word starts a new word.
                        ic.commitText(" ", 1);
                        clearTaps();
                    }
                    if (englishText && isLetterId(id)) recordTap(id);
                    else if (!id.equals("'")) clearTaps();
                    if (englishText && wasAutoSpace && str.length() == 1 && SMART_PUNCTUATION.indexOf(str.charAt(0)) >= 0) {
                        CharSequence trailing = ic.getTextBeforeCursor(1, 0);
                        if (trailing != null && trailing.toString().equals(" ")) {
                            // "word ." -> "word. " after a suggestion added the space.
                            ic.beginBatchEdit();
                            ic.deleteSurroundingText(1, 0);
                            ic.commitText(str + " ", 1);
                            ic.endBatchEdit();
                            autoSpace = true;
                            break;
                        }
                    }
                    ic.commitText(str, 1);
                }
        }
        // Only what the next key needs happens now (Shift for the next letter); the suggestion
        // strip and translation follow a moment later, once per burst of fast typing.
        updateAutoShift();
        scheduleRefresh();
    }

    private final Runnable refreshAfterKeys = () -> {
        long start = SystemClock.uptimeMillis();
        renderSuggestions();
        queueTranslation();
        long ms = SystemClock.uptimeMillis() - start;
        if (ms >= SLOW_MS) CrashLog.event(this, "slow key", "suggestion bar took " + ms + " ms");
    };

    // ----- Freeze watch: notes in the diagnostics log when the keyboard stops responding ------

    private volatile boolean watching;
    private Thread watchdog;

    private void startWatchdog() {
        if (watching) return;
        watching = true;
        final Thread main = android.os.Looper.getMainLooper().getThread();
        watchdog = new Thread(() -> {
            final java.util.concurrent.atomic.AtomicLong ran = new java.util.concurrent.atomic.AtomicLong();
            while (watching) {
                long sent = SystemClock.uptimeMillis();
                ran.set(0);
                handler.post(() -> ran.set(SystemClock.uptimeMillis()));
                try { Thread.sleep(1000); } catch (InterruptedException e) { return; }
                if (ran.get() != 0) continue;
                // Still busy: note where (code locations only), then how long it lasted.
                StringBuilder where = new StringBuilder();
                try {
                    Thread.sleep(1000);
                    if (ran.get() != 0) continue;
                    int n = 0;
                    for (StackTraceElement e : main.getStackTrace()) {
                        if (!e.getClassName().startsWith("com.kotokey")) continue;
                        where.append(n == 0 ? " in " : " ← ").append(e.getClassName().replace("com.kotokey.ime.", ""))
                                .append('.').append(e.getMethodName()).append(':').append(e.getLineNumber());
                        if (++n == 4) break;
                    }
                    while (ran.get() == 0 && watching) Thread.sleep(100);
                } catch (InterruptedException e) { return; }
                long stall = (ran.get() == 0 ? SystemClock.uptimeMillis() : ran.get()) - sent;
                CrashLog.event(this, "freeze", String.format(Locale.US,
                        "keyboard didn't respond for %.1f s%s", stall / 1000.0, where));
            }
        }, "kotokey-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    private void stopWatchdog() {
        watching = false;
        if (watchdog != null) watchdog.interrupt();
        watchdog = null;
    }

    private void scheduleRefresh() {
        handler.removeCallbacks(refreshAfterKeys);
        handler.post(refreshAfterKeys);
    }

    private void clearTaps() {
        wordTaps.clear();
        wordTapLetters.setLength(0);
        decoded = null;
        lastTouchKey = null;
    }

    /** Remember where this letter was touched, for the spatial autocorrect model. */
    private void recordTap(String letter) {
        float[] point = null;
        if (lastTouchKey != null && lastTouchKey.id.equals(letter)) point = new float[] {lastTouchX, lastTouchY};
        else for (KeyView key : letterKeys) if (key.id.equals(letter) && key.getWidth() > 0) point = keyCenter(key, false);
        lastTouchKey = null;
        decoded = null;
        if (point == null) { clearTaps(); return; }
        wordTaps.add(point);
        wordTapLetters.append(letter);
    }

    /** Touch points for this word, or null when they no longer match the text (cursor moved, edits). */
    private List<float[]> tapsFor(String word) {
        String key = Lexicon.keyOf(word);
        if (!key.isEmpty() && key.contentEquals(wordTapLetters)) return new ArrayList<>(wordTaps);
        return null;
    }

    /** After deleting, keep the touch points of the letters still there. */
    private void syncTapsAfterDelete() {
        String key = Lexicon.keyOf(currentEnglishWord());
        if (wordTapLetters.length() > key.length() && wordTapLetters.toString().startsWith(key)) {
            wordTapLetters.setLength(key.length());
            while (wordTaps.size() > key.length()) wordTaps.remove(wordTaps.size() - 1);
            decoded = null;
        } else if (!key.contentEquals(wordTapLetters)) clearTaps();
    }

    private final java.util.concurrent.ExecutorService decoder = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "kotokey-autocorrect");
        t.setDaemon(true);
        return t;
    });
    private String decodingWord;
    private int decodingTaps = -2;
    private List<String> lastStripOptions = new ArrayList<>();

    /**
     * For the suggestion strip: the decode of {@code word} if it's ready, else null after starting
     * it on a background thread (the strip redraws when it's done). Space still decodes
     * synchronously through {@link #decodeCurrent}, so corrections never depend on timing.
     */
    private Autocorrect.Result decodeForStrip(String word) {
        List<float[]> taps = tapsFor(word);
        int count = taps == null ? -1 : taps.size();
        if (decoded != null && word.equals(decodedWord) && count == decodedTaps) return decoded;
        if (word.equals(decodingWord) && count == decodingTaps) return null;
        decodingWord = word;
        decodingTaps = count;
        final Autocorrect eng = engine();
        final String prev = previousCompletedWord;
        final Autocorrect.History history = AdaptiveLearning.history(this);
        try {
            decoder.execute(() -> {
                Autocorrect.Result result;
                try { result = eng.decode(word, taps, prev, history); }
                catch (RuntimeException e) { result = null; }   // dictionary changed mid-search: skip
                final Autocorrect.Result done = result;
                handler.post(() -> {
                    if (word.equals(decodingWord) && count == decodingTaps) { decodingWord = null; decodingTaps = -2; }
                    if (done == null) return;
                    List<float[]> now = tapsFor(word);
                    if (!word.equals(currentEnglishWord()) || (now == null ? -1 : now.size()) != count) return;
                    decoded = done; decodedWord = word; decodedTaps = count;
                    renderSuggestions();
                });
            });
        } catch (java.util.concurrent.RejectedExecutionException e) {
            decodingWord = null;
            return decodeCurrent(word);
        }
        return null;
    }

    private Autocorrect.Result decodeCurrent(String word) {
        List<float[]> taps = tapsFor(word);
        int count = taps == null ? -1 : taps.size();
        if (decoded != null && word.equals(decodedWord) && count == decodedTaps) return decoded;
        decoded = engine().decode(word, taps, previousCompletedWord, AdaptiveLearning.history(this));
        decodedWord = word;
        decodedTaps = count;
        return decoded;
    }

    /** Learn where this user's finger lands on each key, from a word typed correctly. */
    private void calibrate(String word, List<float[]> taps) {
        String key = Lexicon.keyOf(word);
        for (int i = 0; i < key.length() && i < taps.size(); i++) {
            for (KeyView k : letterKeys) {
                if (k.id.charAt(0) != key.charAt(i) || k.getWidth() == 0) continue;
                float[] center = keyCenter(k, false);
                touchModel.learn(key.charAt(i), (taps.get(i)[0] - center[0]) / k.getWidth(),
                        (taps.get(i)[1] - center[1]) / k.getHeight());
            }
        }
        if (++calibratedWords % 10 == 0) {
            touchModel.save(this);
            engine = null; // pick up the new touch centres
        }
    }

    private void learnWord(String word) {
        WordSuggestions.learn(this, word);
        decoded = null;
    }

    private void changeLanguage() {
        clearTaps();
        finishRomaji();
        japaneseInput = !japaneseInput;
        if (japaneseInput) JapaneseEngine.warmUp(this);
        clipboardPanel = false;
        candidatesExpanded = false;
        jaCandidates = new ArrayList<>();
        jaSelected = -1;
        shift = false;
        capsLock = false;
        symbols = false;
        symbolsPage2 = false;
        emoji = false;
        clearGlide();
        latestTranslation = "";
        latestSourceRaw = "";
        requestVersion++;
        rebuildKeys();
        updateAutoShift();
        renderSuggestions();
        queueTranslation();
    }

    private void finishRomaji() {
        if (romaji.isEmpty()) return;
        KanaKanjiConverter.Candidate chosen = currentCandidate();
        if (chosen != null) { commitJapanese(chosen, false); return; }
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.commitText(RomajiKana.convert(romaji, true), 1);
        romaji = "";
        jaCandidates = new ArrayList<>();
        jaSelected = -1;
        if (candidatesExpanded) { candidatesExpanded = false; rebuildKeys(); }
    }

    private String lastAutoOriginal = "";
    private String previousCompletedWord = "";
    private String lastAutoCorrected = "";
    /** {typed, fixed} when the last space also fixed the word before ("its fine" → "it's fine"). */
    private String[] lastContraction;

    private void backspace() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        lastKeyTime = SystemClock.uptimeMillis();
        if (romaji.isEmpty()) {
            CharSequence selected = ic.getSelectedText(0);
            if (selected != null && selected.length() > 0) {
                if (selected.length() > 1)
                    CrashLog.event(this, "backspace", "deleted selected text (" + selected.length() + " characters)");
                ic.commitText("", 1);
                clearGlide();
                lastAutoOriginal = "";
                lastAutoCorrected = "";
                return;
            }
        }
        if (!lastAutoCorrected.isEmpty() && romaji.isEmpty()) {
            CharSequence before = ic.getTextBeforeCursor(lastAutoCorrected.length() + 1, 0);
            if (before != null && before.toString().equals(lastAutoCorrected + " ")) {
                CrashLog.event(this, "backspace", "undid an autocorrection");
                ic.beginBatchEdit();
                ic.deleteSurroundingText(lastAutoCorrected.length() + 1, 0);
                ic.commitText(lastAutoOriginal, 1);
                ic.endBatchEdit();
                if (lastContraction != null && lastAutoOriginal.startsWith(lastContraction[0] + " ")) AdaptiveLearning.reject(this, lastContraction[0], lastContraction[1]);
                else AdaptiveLearning.reject(this, lastAutoOriginal, lastAutoCorrected);
                lastContraction = null;
                decoded = null;
                lastAutoOriginal = "";
                lastAutoCorrected = "";
                return;
            }
        }
        lastAutoOriginal = "";
        lastAutoCorrected = "";
        // Backspace after a glided word removes one letter, like after a typed one. (It used to
        // remove the whole word, like Gboard; fixing one wrong letter then meant retyping it all.)
        // To swap the whole word, tap one of the alternatives on the strip before deleting.
        clearGlide();
        if (!romaji.isEmpty() && jaSelected >= 0) {
            // Undo the conversion choice first, back to the kana.
            jaSelected = -1;
            ic.setComposingText(RomajiKana.convert(romaji, false), 1);
            renderSuggestions();
            showComposingNotes();
            return;
        }
        if (!romaji.isEmpty()) {
            romaji = romaji.substring(0, romaji.length() - 1);
            refreshJapaneseCandidates();
            if (romaji.isEmpty()) {
                ic.setComposingText("", 1);
                ic.finishComposingText();
                if (candidatesExpanded) { candidatesExpanded = false; rebuildKeys(); }
                if (learningMode) showPanel(false);
            } else {
                ic.setComposingText(RomajiKana.convert(romaji, false), 1);
                if (candidatesExpanded) rebuildKeys();
                showComposingNotes();
            }
        } else {
            if (!ic.deleteSurroundingTextInCodePoints(1, 0)) sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
        }
        syncTapsAfterDelete();
    }

    private String currentEnglishWord() {
        if (privateField || japaneseInput) return "";
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return "";
        CharSequence raw = ic.getTextBeforeCursor(40, 0);
        if (raw == null) return "";
        String s = raw.toString();
        int i = s.length();
        while (i > 0 && (Character.isLetter(s.charAt(i - 1)) || s.charAt(i - 1) == '\'')) i--;
        return s.substring(i);
    }

    /** The correction space would apply, or null. */
    private String pendingCorrection(String typed) { return pendingCorrection(typed, null, true); }

    /** @param ready a decode of {@code typed} already done, or null; {@code mayDecode} false: don't search now. */
    private String pendingCorrection(String typed, Autocorrect.Result ready, boolean mayDecode) {
        if (!autoCorrect || privateField || japaneseInput || symbols || typed.isEmpty() || !correctableField()) return null;
        if (!typed.equals("i") && afterHandleOrNumber(typed)) return null;
        if (Contractions.keepsTyped(previousCompletedWord, typed) || WordSuggestions.slang(typed)) return null;
        String fix = typed.equals("i") ? "I" : Contractions.alone(previousCompletedWord, typed);
        if (fix == null) fix = WordSuggestions.knownTypo(typed);
        if (fix == null) {
            Autocorrect.Result result = ready != null ? ready : mayDecode ? decodeCurrent(typed) : null;
            if (result != null && result.correction != null) fix = Autocorrect.display(result.correction.word);
        }
        if (fix == null || fix.equals(typed)) return null;
        if (AdaptiveLearning.rejected(this, typed, fix)) return null;
        return WordSuggestions.matchCase(fix, typed);
    }

    /** No autocorrect in email, web address or search-filter fields. */
    private boolean correctableField() {
        EditorInfo info = getCurrentInputEditorInfo();
        if (info == null) return true;
        int variation = info.inputType & InputType.TYPE_MASK_VARIATION;
        return variation != InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                && variation != InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
                && variation != InputType.TYPE_TEXT_VARIATION_URI
                && variation != InputType.TYPE_TEXT_VARIATION_FILTER;
    }

    /** "@name", "#tag", "file_name", "abc123" and paths are left alone. */
    private boolean afterHandleOrNumber(String word) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return false;
        CharSequence before = ic.getTextBeforeCursor(word.length() + 1, 0);
        if (before == null || before.length() <= word.length()) return false;
        char c = before.charAt(0);
        return Character.isDigit(c) || "@#/_\\:.".indexOf(c) >= 0;
    }

    private void autoCorrectLastWord() {
        lastContraction = null;
        String old = currentEnglishWord();
        String corrected = pendingCorrection(old);
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        String word = corrected == null ? old : corrected;
        // "its fine" → "it's fine": the word before this one, now that we know what follows it.
        String[] fixBefore = contractionBefore(ic, old, word);
        if (fixBefore != null) {
            String original = fixBefore[0] + " " + old, replaced = fixBefore[1] + " " + word;
            ic.beginBatchEdit();
            ic.deleteSurroundingText(original.length(), 0);
            ic.commitText(replaced, 1);
            ic.endBatchEdit();
            lastAutoOriginal = original;
            lastAutoCorrected = replaced;
            lastContraction = fixBefore;
            return;
        }
        if (corrected == null) return;
        ic.beginBatchEdit();
        ic.deleteSurroundingText(old.length(), 0);
        ic.commitText(corrected, 1);
        ic.endBatchEdit();
        lastAutoOriginal = old;
        lastAutoCorrected = corrected;
    }

    /** The {typed, fixed} word before {@code current} when it's a missing apostrophe, or null. */
    private String[] contractionBefore(InputConnection ic, String current, String next) {
        if (!autoCorrect || privateField || japaneseInput || symbols || current.isEmpty() || !correctableField()) return null;
        CharSequence raw = ic.getTextBeforeCursor(60, 0);
        if (raw == null) return null;
        String s = raw.toString();
        if (!s.endsWith(current)) return null;
        s = s.substring(0, s.length() - current.length());
        if (!s.endsWith(" ") || s.endsWith("  ")) return null;
        s = s.substring(0, s.length() - 1);
        int i = s.length();
        while (i > 0 && Character.isLetter(s.charAt(i - 1))) i--;
        String word = s.substring(i);
        if (word.isEmpty() || (i > 0 && s.charAt(i - 1) == '\'')) return null;
        // The word before it, or "" at the start of a sentence.
        String rest = s.substring(0, i);
        String before = "";
        int j = rest.length();
        while (j > 0 && rest.charAt(j - 1) == ' ') j--;
        if (j > 0 && Character.isLetter(rest.charAt(j - 1))) {
            int k = j;
            while (k > 0 && (Character.isLetter(rest.charAt(k - 1)) || rest.charAt(k - 1) == '\'')) k--;
            before = rest.substring(k, j);
        } else if (j > 0 && ".!?\n".indexOf(rest.charAt(j - 1)) < 0) {
            return null;    // after a comma, a number or a symbol: not sure, leave it
        }
        String fix = Contractions.beforeNext(before, word, next);
        if (fix == null || fix.equals(word) || AdaptiveLearning.rejected(this, word, fix)) return null;
        return new String[] {word, fix};
    }

    // ----- Suggestion strip ------------------------------------------------------------------

    private static String matchCase(String candidate, String typed, boolean capitalize) {
        if (candidate.isEmpty()) return candidate;
        if (typed.length() > 1 && typed.equals(typed.toUpperCase(Locale.ROOT))
                && !typed.equals(typed.toLowerCase(Locale.ROOT)))
            return candidate.toUpperCase(Locale.ROOT);
        if (capitalize || (!typed.isEmpty() && Character.isUpperCase(typed.charAt(0))))
            return Character.toUpperCase(candidate.charAt(0)) + candidate.substring(1);
        return candidate;
    }

    private void renderSuggestions() {
        if (suggestionsContainer == null) return;
        suggestionsContainer.removeAllViews();
        if (listening) {
            suggestionLabel("🎤 Listening… tap to stop", this::toggleVoice);
            return;
        }
        if (japaneseInput && !romaji.isEmpty() && !privateField) {
            renderJapaneseCandidates();
            return;
        }
        TextView swap = toolbarButton("⇄", stripText);
        suggestionsContainer.addView(swap, new LinearLayout.LayoutParams(dp(36), -1));
        swap.setOnClickListener(v -> changeLanguage());
        boolean english = !japaneseInput && !privateField && !numberField && !emoji;

        // 1. Right after a glide: the other likely words, tap to swap.
        if (english && glideActive()) {
            List<String> others = new ArrayList<>(glideAlternatives);
            others.remove(glideWord);
            String[] slots = {others.size() > 0 ? others.get(0) : null, glideWord,
                    others.size() > 1 ? others.get(1) : null};
            for (int i = 0; i < 3; i++) {
                final String s = slots[i];
                if (i > 0) divider();
                suggestionSlot(s, i == 1, s == null || i == 1 ? null : () -> replaceGlideWord(s), null);
            }
            return;
        }

        // 2. Mid-word: Gboard's three slots. Middle = what space will commit.
        String prefix = english ? currentEnglishWord() : "";
        if (english && !prefix.isEmpty()) {
            Autocorrect.Result ready = decodeForStrip(prefix);
            String correction = pendingCorrection(prefix, ready, false);
            List<String> options = new ArrayList<>();
            if (ready != null) {
                // Same ranking as autocorrect: touch points, word frequency, your history.
                for (Autocorrect.Candidate c : ready.candidates) {
                    if (options.size() >= 4) break;
                    addCandidate(options, WordSuggestions.matchCase(Autocorrect.display(c.word), prefix), prefix, correction);
                }
                lastStripOptions = new ArrayList<>(options);
            } else {
                // Still searching (a few ms): keep the earlier suggestions that still fit.
                for (String o : lastStripOptions)
                    if (o.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT)) && !o.equalsIgnoreCase(prefix))
                        addCandidate(options, WordSuggestions.matchCase(o, prefix), prefix, correction);
            }
            boolean known = WordSuggestions.isKnown(prefix) || prefix.length() == 1;
            String literal = known ? prefix : "“" + prefix + "”";
            String middle = correction != null ? correction : (options.isEmpty() ? null : options.remove(0));
            String right = options.isEmpty() ? null : options.get(0);
            suggestionSlot(literal, false, () -> applyLiteral(prefix), null);
            divider();
            final String m = middle;
            suggestionSlot(m, correction != null, m == null ? null : () -> applySuggestion(m), m);
            divider();
            final String r = right;
            suggestionSlot(r, false, r == null ? null : () -> applySuggestion(r), r);
            return;
        }

        // 3. Between words: the live translation (tap to replace), as before.
        if (translationEnabled && !privateField && !numberField && !latestTranslation.isEmpty()) {
            if (translateView.getParent() instanceof android.view.ViewGroup)
                ((android.view.ViewGroup) translateView.getParent()).removeView(translateView);
            suggestionsContainer.addView(translateView, new LinearLayout.LayoutParams(0, -1, 1));
            if (!japaneseInput && !smartTranslation && !naturalTranslation && !naturalState.equals("…")
                    && (NaturalModel.ready(this) || Smart.ready(this))) {
                TextView ai = toolbarButton("✨", stripText);
                ai.setTextSize(16);
                ai.setOnClickListener(v -> { feedback(); requestAiTranslation(); });
                suggestionsContainer.addView(ai, new LinearLayout.LayoutParams(dp(36), -1));
            }
            TextView explain = toolbarButton("?", stripText);
            suggestionsContainer.addView(explain, new LinearLayout.LayoutParams(dp(32), -1));
            explain.setOnClickListener(v -> toggleExplanation());
            return;
        }
        if (privateField || numberField) {
            suggestionLabel("Private input", null);
            return;
        }
        if (japaneseInput) {
            suggestionsContainer.addView(learnButton(), new LinearLayout.LayoutParams(dp(36), -1));
            List<String> next = jaPredict && !symbols ? JapanesePredictor.predict(this, jaPrevSegment, predictionContext(), 4)
                    : new ArrayList<>();
            if (!next.isEmpty()) {
                for (int i = 0; i < next.size(); i++) {
                    final String w = next.get(i);
                    if (i > 0) divider();
                    suggestionSlot(w, false, () -> applyPrediction(w), null);
                }
            } else {
                String hint = flickLayout ? "Tap or flick かな" : "Romaji → かな";
                suggestionLabel(JapaneseEngine.dictionaryIfReady() == null ? hint : hint + "・漢字", null);
            }
            addUtilityIcons();
            return;
        }
        if (emoji) {
            suggestionLabel("Emoji · long-press ☺ for other keyboards", null);
            return;
        }

        // 4. Next-word predictions.
        suggestionsContainer.addView(learnButton(), new LinearLayout.LayoutParams(dp(36), -1));
        boolean capitalize = shift && !capsLock;
        List<String> options = new ArrayList<>();
        for (String s : AdaptiveLearning.predict(this, previousCompletedWord, "", 3))
            addCandidate(options, matchCase(s, "", capitalize), "", null);
        String[] fallback = capitalize ? new String[] {"I", "Thanks", "Hi"} : new String[] {"the", "to", "and"};
        for (String s : fallback) addCandidate(options, s, "", null);
        // Middle slot holds the strongest guess, as in Gboard.
        String[] slots = {options.size() > 1 ? options.get(1) : null, options.size() > 0 ? options.get(0) : null,
                options.size() > 2 ? options.get(2) : null};
        for (int i = 0; i < 3; i++) {
            final String s = slots[i];
            if (i > 0) divider();
            suggestionSlot(s, false, s == null ? null : () -> applySuggestion(s), s);
        }
        addUtilityIcons();
    }

    private static void addCandidate(List<String> options, String candidate, String typed, String correction) {
        if (candidate == null || candidate.isEmpty()) return;
        if (candidate.equalsIgnoreCase(typed)) return;
        if (correction != null && candidate.equalsIgnoreCase(correction)) return;
        for (String existing : options) if (existing.equalsIgnoreCase(candidate)) return;
        options.add(candidate);
    }

    private void divider() {
        View line = new View(this);
        line.setBackgroundColor(stripDivider);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(1), dp(20));
        suggestionsContainer.addView(line, lp);
    }

    /** @param forgettable a learned word that long-press can remove from predictions. */
    private void suggestionSlot(String text, boolean bold, Runnable action, String forgettable) {
        TextView view = new TextView(this);
        view.setText(text == null ? "" : text);
        view.setTextColor(stripText);
        view.setTextSize(15);
        view.setGravity(Gravity.CENTER);
        view.setMaxLines(1);
        view.setEllipsize(TextUtils.TruncateAt.END);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1);
        suggestionsContainer.addView(view, params);
        if (action != null) view.setOnClickListener(v -> { feedback(); action.run(); });
        if (forgettable != null) view.setOnLongClickListener(v -> {
            WordSuggestions.forget(this, forgettable);
            AdaptiveLearning.forget(this, forgettable);
            decoded = null;
            Toast.makeText(this, "Removed “" + forgettable + "” from suggestions", Toast.LENGTH_SHORT).show();
            renderSuggestions();
            return true;
        });
    }

    private void suggestionLabel(String text, Runnable action) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(stripText);
        view.setTextSize(13);
        view.setGravity(Gravity.CENTER);
        view.setMaxLines(1);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1);
        suggestionsContainer.addView(view, params);
        if (action != null) view.setOnClickListener(v -> action.run());
    }

    /** Keep exactly what was typed (tapping the left slot), and stop correcting it. */
    private void applyLiteral(String typed) {
        clearTaps();
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || typed.isEmpty()) return;
        lastKeyTime = SystemClock.uptimeMillis();
        ic.commitText(" ", 1);
        learnWord(typed);
        AdaptiveLearning.observe(this, previousCompletedWord, typed);
        previousCompletedWord = typed;
        lastAutoOriginal = "";
        lastAutoCorrected = "";
        autoSpace = true;
        renderSuggestions();
        queueTranslation();
        updateAutoShift();
    }

    private void applySuggestion(String candidate) {
        clearTaps();
        String old = currentEnglishWord();
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        lastKeyTime = SystemClock.uptimeMillis();
        clearGlide();
        phantomSpace = false;
        if (old.isEmpty()) {
            ic.beginBatchEdit();
            if (needsSpaceBeforeWord(ic)) ic.commitText(" ", 1);
            ic.commitText(candidate + " ", 1);
            ic.endBatchEdit();
            AdaptiveLearning.observe(this, previousCompletedWord, candidate);
            previousCompletedWord = candidate;
            autoSpace = true;
            if (shift && !capsLock) shift = false;
            renderSuggestions(); queueTranslation(); updateAutoShift(); refreshShiftState(); return;
        }
        AdaptiveLearning.observe(this, previousCompletedWord, candidate);
        previousCompletedWord = candidate;
        ic.beginBatchEdit();
        ic.deleteSurroundingText(old.length(), 0);
        ic.commitText(candidate + " ", 1);
        ic.endBatchEdit();
        if (!candidate.equalsIgnoreCase(old)) {
            lastAutoOriginal = old;
            lastAutoCorrected = candidate;
        }
        autoSpace = true;
        renderSuggestions();
        queueTranslation();
        updateAutoShift();
    }

    // ----- Translation (unchanged behaviour) -------------------------------------------------

    private boolean modelsReady() {
        return getSharedPreferences(TranslationModels.PREFS, MODE_PRIVATE)
                .getBoolean(TranslationModels.READY, false);
    }

    private void updateTranslationBar() {
        if (translateView == null) return;
        if (!translationEnabled) { renderSuggestions(); return; }
        if (privateField || numberField) translateView.setText("🔒 Translation disabled in this field");
        else if (!modelsReady()) translateView.setText("↓ Open KotoKey Setup to download translation models");
        else if (!latestTranslation.isEmpty()) translateView.setText(translationLabel() + latestTranslation + "    ↳ tap to replace");
        else translateView.setText(japaneseInput ? "Type Japanese to see English here…" : "Type English to see Japanese here…");
        renderSuggestions();
    }

    /** Which engine made the translation: ✨ AI (on-device Gemini Nano) or ⇄ Basic (offline translator). */
    private String translationLabel() {
        if (smartTranslation) return "✨ AI · ";
        if (naturalTranslation) return "✨ Natural · ";
        if (naturalState.equals("…")) return "✨ … · ⇄ ";
        if (!naturalState.isEmpty()) return "⇄ Basic (✨ " + naturalState + ") · ";
        if (japaneseInput) return "⇄ ";
        if (smartState.equals("…")) return "✨ AI thinking… · ⇄ ";
        if (!smartState.isEmpty()) return "⇄ Basic (✨ failed: " + smartState + ") · ";
        return "⇄ Basic · ";
    }

    private String activePhraseRaw() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return "";
        CharSequence context = ic.getTextBeforeCursor(TranslationText.MAX_CHARS + 200, 0);
        if (context == null) return "";
        return TranslationText.activePhrase(context.toString());
    }

    private void queueTranslation() {
        requestVersion++;
        long version = requestVersion;
        if (pendingTranslate != null) handler.removeCallbacks(pendingTranslate);
        // Keep the previous preview visible until the next translation is ready.
        updateTranslationBar();
        if (!translationEnabled || privateField || numberField || !modelsReady()) return;
        String sourceRaw = activePhraseRaw();
        String source = sourceRaw.trim();
        if (!TranslationText.worthTranslating(source)) return;
        pendingTranslate = () -> {
            if (version != requestVersion || privateField || !modelsReady()) return;
            // Do not replace a useful preview with a flashing loading message.
            Translator translator = japaneseInput ? jaToEn : enToJa;
            if (translator == null) return;
            // The whole message in one piece, so the translation keeps its full context.
            boolean toJapanese = !japaneseInput;
            TranslationModels.translateMessage(this, translator, source, toJapanese, (result, finished) -> {
                if (version != requestVersion || translateView == null) return;
                if (result == null) {
                    translateView.setText("Translation unavailable. Open Setup and check the models.");
                    return;
                }
                String ai = toJapanese ? aiTranslations.get(aiKey(source)) : null;
                String nat = aiTranslations.get(naturalKey(source, toJapanese));
                latestTranslation = ai != null ? ai : nat != null ? nat : finished;
                smartTranslation = ai != null;
                naturalTranslation = ai == null && nat != null;
                naturalState = "";
                if (ai == null && nat == null) scheduleNatural(source, toJapanese, version, 700);
                if (!source.equals(aiPending)) smartState = "";   // keep "thinking…" while the AI works on this text
                latestBasic = result;
                latestSourceRaw = sourceRaw;
                latestSourceTrim = source;
                updateTranslationBar();
                if (explaining) updateExplanation();
            });
        };
        // Long messages wait a little longer for a typing pause before translating everything again.
        handler.postDelayed(pendingTranslate, Math.min(600, 170 + source.length() / 3));
    }

    private String latestBasic = "";
    /** English text the AI is translating right now ("" when idle). */
    private String aiPending = "";

    private String aiKey(String english) { return JapaneseStyle.current(this) + "\n" + english; }

    /** Try the prompt formats in order; the next one only if the model's answer was rejected. */
    private void askNatural(TranslationPrompt tp, java.util.List<String> formats, int i, String source,
                            boolean toJapanese, String style, String key, long version) {
        String prompt = tp.build(formats.get(i), source, style, toJapanese);
        natural.generate(prompt, (text, error, info) -> {
            String clean = error == null ? TranslationPrompt.clean(text, source, toJapanese) : null;
            // Why an answer was thrown out, for the problem log (never the text itself).
            String why = error != null ? null : clean == null ? "failed the cleanup checks" : null;
            if (tp.copiedExample(clean, source)) {
                why = TranslationPrompt.inventsNumbers(clean, source) ? "added a number the message didn't have"
                        : "copied a prompt example";
                clean = null;
            }
            if (why != null) CrashLog.event(this, "natural", "format " + formats.get(i) + " answer rejected: " + why
                    + " (message " + source.length() + " characters" + (info == null ? "" : ", " + info) + ")");
            if (clean != null && toJapanese) clean = JapaneseStyle.noFeminineText(clean, style);
            if (clean == null && error == null && i + 1 < formats.size() && version == requestVersion) {
                askNatural(tp, formats, i + 1, source, toJapanese, style, key, version);
                return;
            }
            CrashLog.setStatus(this, "Last natural translation", error != null ? "failed" + (info == null ? "" : " · " + info)
                    : (clean != null ? "ok · " : "unusable answer · ") + info);
            if (clean != null) aiTranslations.put(key, clean);
            else Smart.noteError(this, "natural translation", error != null ? error : "unusable answer (" + (text == null ? 0 : text.length()) + " characters)");
            if (version != requestVersion || smartTranslation) return;
            if (clean != null) {
                latestTranslation = clean;
                naturalTranslation = true;
                naturalState = "";
            } else {
                naturalState = error != null && error.contains("memory") ? "not enough memory"
                        : error != null ? "model error" : "unclear answer";
            }
            renderSuggestions();
            updateTranslationBar();
        });
    }

    private void bringKeyboardBack() {
        // Focus returns to the chat app a moment after the invisible screen closes; ask twice.
        for (long delay : new long[] {150, 600}) {
            handler.postDelayed(() -> {
                if (isInputViewShown()) return;
                try {
                    if (android.os.Build.VERSION.SDK_INT >= 28) requestShowSelf(0);
                    else {
                        android.view.inputmethod.InputMethodManager imm =
                                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                        android.os.IBinder token = getWindow() != null && getWindow().getWindow() != null
                                ? getWindow().getWindow().getAttributes().token : null;
                        if (imm != null && token != null) imm.showSoftInputFromInputMethod(token, 0);
                    }
                } catch (RuntimeException ignored) {}
            }, delay);
        }
    }

    private String naturalKey(String source, boolean toJapanese) {
        return "natural\n" + (toJapanese ? JapaneseStyle.current(this) : "en") + "\n" + source;
    }

    /**
     * After a typing pause, ask the downloaded natural-translation model (if installed) for a
     * better translation of the whole message. The basic one stays on screen until it answers;
     * if it fails or the text changed meanwhile, nothing is replaced.
     */
    private void scheduleNatural(String source, boolean toJapanese, long version, long delayMs) {
        if (pendingNatural != null) handler.removeCallbacks(pendingNatural);
        if (!NaturalModel.ready(this) || privateField) return;
        // One- or two-character messages (草, ok, 👍) gain nothing from the model, which guesses at them.
        if (source.replaceAll("[\\p{So}\\p{Sk}\\x{FE0F}\\x{200D}\\s\\p{P}]", "").length() < 3) return;
        pendingNatural = () -> {
            if (version != requestVersion || privateField) return;
            if (natural == null) natural = new NaturalModel.Client(this);
            final String key = naturalKey(source, toJapanese);
            final String style = JapaneseStyle.current(this);
            final TranslationPrompt tp;
            final java.util.List<String> formats;
            try {
                tp = TranslationPrompt.get(this);
                formats = tp.policy(toJapanese);
            } catch (RuntimeException e) {
                naturalState = "prompt missing"; updateTranslationBar(); return;
            }
            naturalState = "…";
            updateTranslationBar();
            askNatural(tp, formats, 0, source, toJapanese, style, key, version);
        };
        handler.postDelayed(pendingNatural, delayMs);
    }

    /**
     * ✨ on the translation bar: ask the on-device AI for a natural translation. Android lets it
     * answer only the foreground app, so this goes through a moment-long invisible screen.
     */
    private void requestAiTranslation() {
        if (japaneseInput || latestSourceTrim.isEmpty() || privateField) return;
        final String english = latestSourceTrim, draft = latestBasic.isEmpty() ? latestTranslation : latestBasic;
        String cached = aiTranslations.get(aiKey(english));
        if (cached != null) { latestTranslation = cached; smartTranslation = true; renderSuggestions(); updateTranslationBar(); return; }
        // The downloaded natural model runs inside the keyboard, so nothing leaves the screen.
        if (NaturalModel.ready(this)) {
            scheduleNatural(english, true, requestVersion, 0);
            renderSuggestions();
            return;
        }
        if (!aiPending.isEmpty()) return;
        aiPending = english;
        smartState = "…";
        updateTranslationBar();
        final String style = JapaneseStyle.current(this);
        SmartActivity.start(this, done -> Smart.restyle(english, draft, style, new SmartCallback() {
            @Override public void onResult(String text) {
                aiTranslations.put(style + "\n" + english, text);
                done.run();
                aiPending = "";
                smartState = "";
                if (english.equals(latestSourceTrim) && !japaneseInput) {
                    latestTranslation = text;
                    smartTranslation = true;
                }
                renderSuggestions();
                updateTranslationBar();
            }
            @Override public void onError(String message) {
                done.run();
                aiPending = "";
                Smart.noteError(KotoKeyboardService.this, "translate", message);
                smartState = Smart.shortReason(message);
                updateTranslationBar();
            }
        }));
    }

    private void onTranslationTap() {
        clearTaps();
        if (!modelsReady()) { openSetup(); return; }
        if (privateField || numberField || latestTranslation.isEmpty() || latestSourceRaw.isEmpty()) return;
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        CharSequence before = ic.getTextBeforeCursor(latestSourceRaw.length() + 10, 0);
        if (before == null || !before.toString().endsWith(latestSourceRaw)) {
            queueTranslation(); return;
        }
        lastKeyTime = SystemClock.uptimeMillis();
        finishRomaji();
        clearGlide();
        // InputConnection length is in UTF-16 code units for deleteSurroundingText.
        ic.beginBatchEdit();
        ic.deleteSurroundingText(latestSourceRaw.length(), 0);
        ic.commitText(latestTranslation, 1);
        ic.endBatchEdit();
        renderSuggestions();
        queueTranslation();
    }

    private void toggleExplanation() {
        explaining = !explaining;
        if (learnPanel == null) return;
        showPanel(explaining);
        if (explaining) updateExplanation();
    }

    /** Notes for the current translation: a direct tip if there is one, then word by word. */
    private void updateExplanation() {
        if (explanationView == null) return;
        JapaneseDictionary dict = JapaneseEngine.dictionaryIfReady();
        String japanese = japaneseInput ? latestSourceTrim : latestTranslation;
        StringBuilder b = new StringBuilder();
        String tip = GrammarTips.explain(latestSourceTrim, latestTranslation);
        if (!tip.startsWith("Detailed grammar notes aren't included")) b.append(tip);
        if (dict != null && japanese != null && Kana.isJapanese(japanese)) {
            String words = JapaneseExplainer.explainText(japanese, dict);
            if (!words.isEmpty()) { if (b.length() > 0) b.append("\n\n"); b.append(words); }
        }
        if (b.length() == 0) b.append(tip);
        explanationView.setText(b.toString());
        explanationView.scrollTo(0, 0);
        clearPanelActions();
        if (japanese != null && Kana.isJapanese(japanese)) {
            panelAction("🔊 Listen", () -> speak(japanese));
            panelAction("＋ Save words", () -> saveMessageWords(japanese));
            if (Smart.ready(this)) {
                String english = japaneseInput ? latestTranslation : latestSourceTrim;
                panelAction("✨ Explain", () -> smartExplain(japanese, english));
            }
        }
        panelAction("✕", () -> { explaining = false; showPanel(false); });
    }

    /** Smart mode's teacher-style explanation in the learning panel. */
    private static final String FREE_CARDS_FULL = "Free plan: " + Premium.FREE_CARD_LIMIT
            + " flashcards (yours all stay). KotoKey Premium makes it unlimited.";

    /** Shown in the learning panel, only when a Premium feature is tapped. Never a popup. */
    private void premiumNote(String what) {
        if (explanationView == null) return;
        explanationView.setText("✨ " + what + " is part of KotoKey Premium. Open the KotoKey app → Premium to see what's included. Typing and the translation bar stay free.");
        explanationView.scrollTo(0, 0);
    }

    private void smartExplain(String japanese, String english) {
        if (!Premium.grammarAllowed(this)) { premiumNote("Grammar explanation"); return; }
        if (explanationView == null) return;
        explanationView.setText("✨ Thinking…");
        SmartActivity.start(this, done -> Smart.explain(japanese, english, new SmartCallback() {
            @Override public void onResult(String text) {
                done.run();
                if (explanationView == null) return;
                explanationView.setText("✨ " + japanese + "\n" + text);
                explanationView.scrollTo(0, 0);
            }
            @Override public void onError(String message) {
                done.run();
                Smart.noteError(KotoKeyboardService.this, "explain", message);
                if (explanationView != null) explanationView.setText("✨ Couldn't explain right now (" + Smart.shortReason(message) + ")");
            }
        }));
    }

    /** Smart mode: check the Japanese just typed and offer the corrected version. */
    private void smartCheck(String japanese) {
        if (!Premium.grammarAllowed(this)) { premiumNote("Sentence checking"); return; }
        if (explanationView == null) return;
        explanationView.setText("✨ Checking " + japanese + "…");
        SmartActivity.start(this, done -> Smart.correct(japanese, new SmartCallback() {
            @Override public void onResult(String text) {
                done.run();
                if (explanationView == null) return;
                explanationView.setText("✨ " + text);
                explanationView.scrollTo(0, 0);
                clearPanelActions();
                String better = null;
                for (String line : text.split("\n")) if (line.trim().startsWith("Better:")) better = Smart.cleanJapanese(line.trim().substring(7));
                if (better != null && !better.equals(japanese)) {
                    final String fix = better;
                    panelAction("✎ Use it", () -> replaceBefore(japanese, fix));
                }
                panelAction("🔊", () -> speak(japanese));
                panelAction("✕", () -> showPanel(false));
            }
            @Override public void onError(String message) {
                done.run();
                Smart.noteError(KotoKeyboardService.this, "check", message);
                if (explanationView != null) explanationView.setText("✨ Couldn't check right now (" + Smart.shortReason(message) + ")");
            }
        }));
    }

    private void replaceBefore(String old, String replacement) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        CharSequence before = ic.getTextBeforeCursor(old.length(), 0);
        if (before == null || !before.toString().equals(old)) {
            Toast.makeText(this, "The text changed; copy the suggestion instead", Toast.LENGTH_SHORT).show();
            return;
        }
        lastKeyTime = SystemClock.uptimeMillis();
        ic.beginBatchEdit();
        ic.deleteSurroundingText(old.length(), 0);
        ic.commitText(replacement, 1);
        ic.endBatchEdit();
        showPanel(false);
        queueTranslation();
    }

    /** "Save words": every dictionary word in a message becomes a flashcard and joins the daily review. */
    private void saveMessageWords(String japanese) {
        JapaneseDictionary dict = JapaneseEngine.dictionaryIfReady();
        if (dict == null) return;
        KanjiDictionary k = JapaneseEngine.kanjiIfReady();
        int added = 0, found = 0;
        for (JapaneseExplainer.Piece p : JapaneseExplainer.breakdown(japanese, dict)) {
            if (p.match == null) continue;
            JapaneseDictionary.Entry e = p.match.entry;
            if (e.hasPos("prt") || e.hasPos("cop") || e.hasPos("aux") || e.hasPos("auxv")) continue;
            if (!Kana.hasKanji(e.surface) && e.reading.length() < 2) continue;
            found++;
            String gloss = JapaneseExplainer.shortGloss(e.gloss);
            if (!privateField) JapaneseEngine.recordUse(this, e.surface, e.reading, gloss);
            if (StudyStore.get(this).add(new Srs.Card("word", e.surface, e.reading, gloss,
                    k == null ? 0 : k.wordLevel(e.surface), "message", StudyStore.today()))) added++;
        }
        Toast.makeText(this, found == 0 ? "No dictionary words found" : added == 0 ? (StudyStore.get(this).full() ? FREE_CARDS_FULL : "Already in your flashcards")
                : "Saved " + added + " word" + (added == 1 ? "" : "s") + " to your flashcards", Toast.LENGTH_SHORT).show();
    }

    // ----- Learning mode ---------------------------------------------------------------------

    private void showPanel(boolean show) {
        if (learnPanel != null) learnPanel.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void styleLearnPanel() {
        if (learnPanel == null) return;
        learnPanel.setBackground(round(lightKeys ? 0xffdfe6f2 : 0xff2b3445, 10));
        explanationView.setTextColor(lightKeys ? 0xff1d2733 : 0xffd6e8ff);
    }

    private void clearPanelActions() { if (learnActions != null) learnActions.removeAllViews(); }

    private void panelAction(String label, Runnable action) {
        if (learnActions == null) return;
        TextView v = toolbarButton(label, lightKeys ? 0xff1a56b8 : 0xff9cc2ff);
        v.setTextSize(13);
        v.setPadding(dp(10), 0, dp(10), 0);
        v.setOnClickListener(x -> { feedback(); action.run(); });
        learnActions.addView(v, new LinearLayout.LayoutParams(-2, -1));
    }

    private void toggleLearningMode() {
        learningMode = !learningMode;
        appearance.edit().putBoolean("learning_mode", learningMode).apply();
        if (learningMode) {
            explanationView.setText("学 Learning mode is on. Type Japanese in romaji to see readings, meanings and grammar "
                    + "for each word; switch to English to see your translations broken down word by word. "
                    + "Save words as flashcards with ★. Long-press 学 for lessons, flashcards and progress.");
            clearPanelActions();
            panelAction("Open lessons", this::openLearn);
            panelAction("✕", () -> showPanel(false));
            showPanel(true);
        } else {
            showPanel(false);
        }
        renderSuggestions();
    }

    private void openLearn() {
        Intent intent = new Intent(this, LearnActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
    }

    private TextView learnButton() {
        TextView lesson = toolbarButton("学", learningMode ? accentText : stripText);
        lesson.setTextSize(15);
        if (learningMode) lesson.setBackground(round(accentColor, 8));
        lesson.setOnClickListener(v -> { feedback(); toggleLearningMode(); });
        lesson.setOnLongClickListener(v -> { openLearn(); return true; });
        return lesson;
    }

    /** While composing in learning mode: romaji, kana and what the highlighted conversion means. */
    private void showComposingNotes() {
        if (!learningMode || privateField || learnPanel == null) return;
        JapaneseDictionary dict = JapaneseEngine.dictionaryIfReady();
        String kana = lookupKana();
        StringBuilder b = new StringBuilder();
        String kanaNow = RomajiKana.convert(romaji, false);
        if (kanaNow.equals(romaji)) b.append(kanaNow).append("  (").append(Kana.toRomaji(kanaNow)).append(")");
        else b.append(romaji).append(" → ").append(kanaNow);
        KanaKanjiConverter.Candidate c = currentCandidate();
        if (c == null) c = bestConversion();
        if (c != null && dict != null) {
            String notes = JapaneseExplainer.explainCandidate(c, dict);
            if (!notes.isEmpty()) b.append("\n").append(notes);
        } else if (dict == null) b.append("\nLoading the dictionary…");
        explanationView.setText(b.toString());
        explanationView.scrollTo(0, 0);
        clearPanelActions();
        final KanaKanjiConverter.Candidate shown = c;
        if (shown != null) addSaveAction(shown);
        if (!kana.isEmpty()) panelAction("🔊", () -> speak(kana));
        showPanel(true);
    }

    /** After committing Japanese in learning mode: explain it and check for common mistakes. */
    private void showCommittedNotes(KanaKanjiConverter.Candidate c) {
        if (!learningMode || privateField || learnPanel == null) return;
        JapaneseDictionary dict = JapaneseEngine.dictionaryIfReady();
        InputConnection ic = getCurrentInputConnection();
        CharSequence before = ic == null ? null : ic.getTextBeforeCursor(40, 0);
        JapaneseExplainer.Issue issue = JapaneseExplainer.check(before == null ? "" : before.toString());
        StringBuilder b = new StringBuilder();
        if (issue != null) b.append("✎ ").append(issue.wrong).append(" → ").append(issue.right).append("\n").append(issue.note);
        if (c != null && dict != null) {
            String notes = JapaneseExplainer.explainCandidate(c, dict);
            if (!notes.isEmpty()) { if (b.length() > 0) b.append("\n\n"); b.append(notes); }
        }
        String sentence = lastJapaneseSentence(before == null ? "" : before.toString());
        boolean smart = Smart.ready(this) && sentence.length() >= 3;
        if (b.length() == 0 && !smart) { showPanel(false); return; }
        if (b.length() == 0) b.append(sentence);
        explanationView.setText(b.toString());
        explanationView.scrollTo(0, 0);
        clearPanelActions();
        if (issue != null) panelAction("✎ Fix", () -> applyFix(issue));
        if (smart) panelAction("✨ Check", () -> smartCheck(sentence));
        if (c != null) addSaveAction(c);
        if (c != null) panelAction("🔊", () -> speak(c.text));
        panelAction("✕", () -> showPanel(false));
        showPanel(true);
    }

    /** The Japanese sentence that ends at the cursor (after the last 。！？ or line break). */
    private static String lastJapaneseSentence(String before) {
        int start = 0;
        for (int i = before.length() - 2; i >= 0; i--) {
            if ("。！？!?\n".indexOf(before.charAt(i)) >= 0) { start = i + 1; break; }
        }
        String s = before.substring(start).trim();
        return Kana.isJapanese(s) ? s : "";
    }

    private void applyFix(JapaneseExplainer.Issue issue) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        CharSequence before = ic.getTextBeforeCursor(issue.wrong.length(), 0);
        if (before == null || !before.toString().equals(issue.wrong)) return;
        lastKeyTime = SystemClock.uptimeMillis();
        ic.beginBatchEdit();
        ic.deleteSurroundingText(issue.wrong.length(), 0);
        ic.commitText(issue.right, 1);
        ic.endBatchEdit();
        showPanel(false);
        queueTranslation();
    }

    /** ★ saves the candidate's main dictionary word as a flashcard. */
    private void addSaveAction(KanaKanjiConverter.Candidate c) {
        JapaneseDictionary.Entry word = mainWord(c);
        if (word == null) return;
        boolean saved = StudyStore.get(this).has("word", word.surface);
        panelAction(saved ? "★ Saved" : "☆ Save " + word.surface, () -> {
            KanjiDictionary k = JapaneseEngine.kanjiIfReady();
            int level = k == null ? 0 : k.wordLevel(word.surface);
            boolean added = StudyStore.get(this).add(new Srs.Card("word", word.surface, word.reading,
                    JapaneseExplainer.shortGloss(word.gloss), level, "saved", StudyStore.today()));
            Toast.makeText(this, added ? "Saved " + word.surface + " to your flashcards"
                            : StudyStore.get(this).full() ? FREE_CARDS_FULL : "Already in your flashcards",
                    Toast.LENGTH_SHORT).show();
        });
    }

    /** The content word of a candidate (skipping particles), for saving and recording. */
    private static JapaneseDictionary.Entry mainWord(KanaKanjiConverter.Candidate c) {
        if (c.entry != null) return c.entry;
        if (c.segments == null) return null;
        JapaneseDictionary.Entry best = null;
        for (KanaKanjiConverter.Segment s : c.segments) {
            if (s.entry == null || s.entry.hasPos("prt") || s.entry.hasPos("cop") || s.entry.hasPos("aux")) continue;
            if (best == null || s.reading.length() > best.reading.length()) best = s.entry;
        }
        return best;
    }

    private void speak(String text) {
        if (text == null || text.isEmpty()) return;
        if (tts == null) {
            tts = new android.speech.tts.TextToSpeech(this, status -> {
                ttsReady = status == android.speech.tts.TextToSpeech.SUCCESS;
                if (ttsReady) {
                    int r = tts.setLanguage(Locale.JAPAN);
                    if (r == android.speech.tts.TextToSpeech.LANG_MISSING_DATA || r == android.speech.tts.TextToSpeech.LANG_NOT_SUPPORTED) {
                        Toast.makeText(this, "Install Japanese voice data in Android's text-to-speech settings", Toast.LENGTH_LONG).show();
                        return;
                    }
                    tts.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "koto");
                } else Toast.makeText(this, "Text-to-speech isn't available", Toast.LENGTH_SHORT).show();
            });
            return;
        }
        if (ttsReady) tts.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "koto");
    }

    // ----- Japanese conversion ---------------------------------------------------------------

    /** The kana typed so far, with a trailing unfinished consonant left off (for lookups). */
    private String lookupKana() {
        String k = RomajiKana.convert(romaji, true);
        int end = k.length();
        while (end > 0 && k.charAt(end - 1) < 0x80) end--;
        return k.substring(0, end);
    }

    private void refreshJapaneseCandidates() {
        jaSelected = -1;
        segFocus = -1;
        String kana = lookupKana();
        JapaneseDictionary dict = JapaneseEngine.dictionaryIfReady();
        if (kana.isEmpty()) { jaCandidates = new ArrayList<>(); return; }
        if (dict == null) {
            JapaneseEngine.warmUp(this);
            jaCandidates = new ArrayList<>();
            return;
        }
        try {
            jaCandidates = new ArrayList<>(KanaKanjiConverter.candidates(dict, kana, 48));
        } catch (RuntimeException e) {
            jaCandidates = new ArrayList<>();
        }
    }

    private KanaKanjiConverter.Candidate currentCandidate() {
        return jaSelected >= 0 && jaSelected < jaCandidates.size() ? jaCandidates.get(jaSelected) : null;
    }

    private KanaKanjiConverter.Candidate bestConversion() {
        for (KanaKanjiConverter.Candidate c : jaCandidates) if (!"kana".equals(c.kind)) return c;
        return null;
    }

    /** Space while composing: step through the candidates, showing each in the text. */
    private void selectJapaneseCandidate(int index) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null || jaCandidates.isEmpty()) return;
        jaSelected = index;
        ic.setComposingText(jaCandidates.get(index).text, 1);
        lastKeyTime = SystemClock.uptimeMillis();
        if (candidatesExpanded) rebuildKeys();
        renderSuggestions();
        showComposingNotes();
    }

    /** Type romaji letter in Japanese mode. */
    private void typeRomaji(InputConnection ic, String letter) {
        if (jaSelected >= 0) {
            // A letter after choosing a conversion: keep that choice and start the next word.
            KanaKanjiConverter.Candidate chosen = currentCandidate();
            if (chosen != null) commitJapanese(chosen, false);
        }
        romaji += letter;
        refreshJapaneseCandidates();
        ic.setComposingText(RomajiKana.convert(romaji, false), 1);
        if (candidatesExpanded) rebuildKeys();
        renderSuggestions();
        showComposingNotes();
    }

    /** Put a conversion in the text and learn from it. */
    private void commitJapanese(KanaKanjiConverter.Candidate c, boolean refresh) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        lastKeyTime = SystemClock.uptimeMillis();
        ic.commitText(c.text, 1);
        learnFromJapanese(c);
        rememberForPrediction(c);
        romaji = "";
        jaCandidates = new ArrayList<>();
        jaSelected = -1;
        segFocus = -1;
        if (candidatesExpanded) { candidatesExpanded = false; rebuildKeys(); }
        if (refresh) {
            renderSuggestions();
            queueTranslation();
            showCommittedNotes(c);
        }
    }

    /** Next-word suggestions: learn the word pairs and remember where the sentence got to. */
    private void rememberForPrediction(KanaKanjiConverter.Candidate c) {
        if (privateField || !jaPredict) { jaPrevSurface = ""; jaPrevSegment = null; return; }
        String before = predictionContext();
        List<KanaKanjiConverter.Segment> segs = c.segments;
        if (segs == null || segs.isEmpty()) {
            JapaneseDictionary.Entry e = c.entry;
            segs = new ArrayList<>();
            segs.add(new KanaKanjiConverter.Segment(c.reading == null ? c.text : c.reading, c.text, "plain", e));
        }
        JapanesePredictor.learnSegments(this, segs, before.isEmpty() ? null : before);
        jaPrevSegment = segs.get(segs.size() - 1);
        jaPrevSurface = jaPrevSegment.surface;
    }

    /** The previous word if the text still ends with it (the cursor hasn't moved away). */
    private String predictionContext() {
        if (jaPrevSurface.isEmpty()) return "";
        InputConnection ic = getCurrentInputConnection();
        CharSequence before = ic == null ? null : ic.getTextBeforeCursor(jaPrevSurface.length(), 0);
        if (before == null || !before.toString().endsWith(jaPrevSurface)) { jaPrevSurface = ""; jaPrevSegment = null; return ""; }
        return jaPrevSurface;
    }

    private void applyPrediction(String word) {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        lastKeyTime = SystemClock.uptimeMillis();
        String prev = predictionContext();
        ic.commitText(word, 1);
        if (!privateField && !prev.isEmpty()) JapanesePredictor.learn(this, prev, word);
        jaPrevSurface = word;
        jaPrevSegment = null;
        renderSuggestions();
        queueTranslation();
    }

    private void learnFromJapanese(KanaKanjiConverter.Candidate c) {
        if (privateField || c.segments == null) return;
        for (KanaKanjiConverter.Segment s : c.segments) {
            if (s.entry == null) continue;
            if (!s.surface.equals(s.reading)) JapaneseEngine.learnChoice(this, s.reading, s.surface);
            boolean content = !(s.entry.hasPos("prt") || s.entry.hasPos("cop") || s.entry.hasPos("aux") || s.entry.hasPos("auxv"));
            if (content && (Kana.hasKanji(s.surface) || s.reading.length() >= 3))
                JapaneseEngine.recordUse(this, s.entry.surface, s.entry.reading, JapaneseExplainer.shortGloss(s.entry.gloss));
        }
    }

    private void renderJapaneseCandidates() {
        suggestionsContainer.addView(learnButton(), new LinearLayout.LayoutParams(dp(36), -1));
        android.widget.HorizontalScrollView scroll = new android.widget.HorizontalScrollView(this);
        scroll.setHorizontalScrollBarEnabled(false);
        LinearLayout row = horizontal();
        scroll.addView(row, new android.widget.HorizontalScrollView.LayoutParams(-2, -1));
        suggestionsContainer.addView(scroll, new LinearLayout.LayoutParams(0, -1, 1));
        if (jaCandidates.isEmpty()) {
            String kana = RomajiKana.convert(romaji, false);
            TextView hint = toolbarButton(JapaneseEngine.dictionaryIfReady() == null ? kana + "  · loading dictionary…" : kana, stripText);
            hint.setPadding(dp(10), 0, dp(10), 0);
            row.addView(hint, new LinearLayout.LayoutParams(-2, -1));
            return;
        }
        View selectedView = null;
        int limit = Math.min(jaCandidates.size(), 24);
        for (int i = 0; i < limit; i++) {
            final KanaKanjiConverter.Candidate c = jaCandidates.get(i);
            TextView cell = candidateCell(c, i == jaSelected || (jaSelected < 0 && i == 0));
            if (i == jaSelected) selectedView = cell;
            row.addView(cell, new LinearLayout.LayoutParams(-2, -1));
        }
        TextView more = toolbarButton(candidatesExpanded ? "▴" : "▾", stripText);
        more.setTextSize(16);
        more.setOnClickListener(v -> { feedback(); candidatesExpanded = !candidatesExpanded; rebuildKeys(); renderSuggestions(); });
        suggestionsContainer.addView(more, new LinearLayout.LayoutParams(dp(36), -1));
        if (selectedView != null) {
            final View target = selectedView;
            scroll.post(() -> scroll.smoothScrollTo(Math.max(0, target.getLeft() - dp(48)), 0));
        }
    }

    private TextView candidateCell(KanaKanjiConverter.Candidate c, boolean highlighted) {
        TextView cell = new TextView(this);
        cell.setText(c.text);
        cell.setTextSize(17);
        cell.setTextColor(stripText);
        cell.setGravity(Gravity.CENTER);
        cell.setSingleLine(true);
        cell.setPadding(dp(12), 0, dp(12), 0);
        if (highlighted) {
            cell.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            if (jaSelected >= 0) cell.setBackground(round(pressedColor(surfaceColor), 8));
        }
        cell.setOnClickListener(v -> { feedback(); commitJapanese(c, true); });
        cell.setOnLongClickListener(v -> {
            // Long-press: explain this candidate without choosing it.
            JapaneseDictionary dict = JapaneseEngine.dictionaryIfReady();
            if (dict == null || learnPanel == null) return true;
            explanationView.setText(JapaneseExplainer.explainCandidate(c, dict));
            explanationView.scrollTo(0, 0);
            clearPanelActions();
            addSaveAction(c);
            panelAction("🔊", () -> speak(c.reading));
            panelAction("✕", () -> showPanel(false));
            showPanel(true);
            return true;
        });
        return cell;
    }

    /** The conversion shown in the text: the chosen candidate, else the best one. */
    private KanaKanjiConverter.Candidate shownConversion() {
        KanaKanjiConverter.Candidate c = currentCandidate();
        return c != null ? c : bestConversion();
    }

    /**
     * Segment editing (文節): a row with each part of the conversion. Tap a part to choose
     * another word for just that part; ◂ ▸ move its boundary to take one kana less or more.
     */
    private void buildSegmentBar(KanaKanjiConverter.Candidate base) {
        LinearLayout bar = horizontal();
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = horizontal();
        hs.addView(chips, new android.widget.HorizontalScrollView.LayoutParams(-2, -1));
        for (int i = 0; i < base.segments.size(); i++) {
            final int index = i;
            KanaKanjiConverter.Segment seg = base.segments.get(i);
            TextView chip = new TextView(this);
            chip.setText(seg.surface);
            chip.setTextSize(17);
            chip.setSingleLine(true);
            chip.setGravity(Gravity.CENTER);
            chip.setTextColor(i == segFocus ? accentText : keyText);
            chip.setPadding(dp(12), 0, dp(12), 0);
            chip.setBackground(keyBackground(i == segFocus ? accentColor : specialColor));
            chip.setOnClickListener(v -> { feedback(); segFocus = segFocus == index ? -1 : index; rebuildKeys(); });
            chips.addView(chip, new LinearLayout.LayoutParams(-2, -1));
        }
        bar.addView(hs, new LinearLayout.LayoutParams(0, -1, 1));
        if (segFocus >= 0) {
            TextView shorter = toolbarButton("◂", keyText);
            shorter.setTextSize(18);
            shorter.setOnClickListener(v -> { feedback(); resizeSegment(base, segFocus, -1); });
            TextView longer = toolbarButton("▸", keyText);
            longer.setTextSize(18);
            longer.setOnClickListener(v -> { feedback(); resizeSegment(base, segFocus, 1); });
            bar.addView(shorter, new LinearLayout.LayoutParams(dp(44), -1));
            bar.addView(longer, new LinearLayout.LayoutParams(dp(44), -1));
        }
        keysContainer.addView(bar, new LinearLayout.LayoutParams(-1, dp(keyHeight) * 4 / 5));
    }

    /** Put an edited conversion first in the list and show it in the text. */
    private void useEditedConversion(List<KanaKanjiConverter.Segment> segs) {
        StringBuilder text = new StringBuilder(), reading = new StringBuilder();
        for (KanaKanjiConverter.Segment sg : segs) { text.append(sg.surface); reading.append(sg.reading); }
        KanaKanjiConverter.Candidate edited = new KanaKanjiConverter.Candidate(text.toString(), segs, "convert", null, reading.toString());
        for (int i = jaCandidates.size() - 1; i >= 0; i--) if (jaCandidates.get(i).text.equals(edited.text)) jaCandidates.remove(i);
        jaCandidates.add(0, edited);
        jaSelected = 0;
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.setComposingText(edited.text, 1);
        lastKeyTime = SystemClock.uptimeMillis();
        rebuildKeys();
        renderSuggestions();
        showComposingNotes();
    }

    /** Best single conversion of a kana run, as one segment. */
    private KanaKanjiConverter.Segment convertPart(String kana) {
        JapaneseDictionary dict = JapaneseEngine.dictionaryIfReady();
        if (dict != null) {
            try {
                for (KanaKanjiConverter.Candidate c : KanaKanjiConverter.candidates(dict, kana, 6)) {
                    if ("kana".equals(c.kind)) continue;
                    JapaneseDictionary.Entry e = c.entry;
                    if (e == null && c.segments != null && c.segments.size() == 1) e = c.segments.get(0).entry;
                    return new KanaKanjiConverter.Segment(kana, c.text, "plain", e);
                }
            } catch (RuntimeException ignored) {}
        }
        return new KanaKanjiConverter.Segment(kana, kana, "plain", null);
    }

    /** Move the boundary after segment {@code i}: delta −1 gives a kana to the next part, +1 takes one. */
    private void resizeSegment(KanaKanjiConverter.Candidate base, int i, int delta) {
        List<KanaKanjiConverter.Segment> segs = new ArrayList<>(base.segments);
        String here = segs.get(i).reading;
        String next = i + 1 < segs.size() ? segs.get(i + 1).reading : "";
        if (delta < 0) {
            if (here.length() <= 1) return;
            next = here.charAt(here.length() - 1) + next;
            here = here.substring(0, here.length() - 1);
        } else {
            if (next.isEmpty()) return;
            here = here + next.charAt(0);
            next = next.substring(1);
        }
        segs.set(i, convertPart(here));
        if (i + 1 < segs.size()) {
            if (next.isEmpty()) segs.remove(i + 1);
            else segs.set(i + 1, convertPart(next));
        } else if (!next.isEmpty()) segs.add(convertPart(next));
        useEditedConversion(segs);
    }

    /** Alternatives for one segment, in place of the full candidate grid. */
    private void buildSegmentChoices(KanaKanjiConverter.Candidate base, LinearLayout grid) {
        KanaKanjiConverter.Segment seg = base.segments.get(segFocus);
        List<String> seen = new ArrayList<>();
        List<KanaKanjiConverter.Segment> options = new ArrayList<>();
        JapaneseDictionary dict = JapaneseEngine.dictionaryIfReady();
        if (dict != null) {
            try {
                for (KanaKanjiConverter.Candidate c : KanaKanjiConverter.candidates(dict, seg.reading, 32)) {
                    if (seen.contains(c.text) || "predict".equals(c.kind) || c.reading != null && !c.reading.equals(seg.reading)) continue;
                    seen.add(c.text);
                    JapaneseDictionary.Entry e = c.entry;
                    if (e == null && c.segments != null && c.segments.size() == 1) e = c.segments.get(0).entry;
                    options.add(new KanaKanjiConverter.Segment(seg.reading, c.text, "plain", e));
                }
            } catch (RuntimeException ignored) {}
        }
        String hira = seg.reading, kata = Kana.toKatakana(seg.reading);
        if (!seen.contains(hira)) { seen.add(hira); options.add(new KanaKanjiConverter.Segment(seg.reading, hira, "plain", null)); }
        if (!seen.contains(kata)) options.add(new KanaKanjiConverter.Segment(seg.reading, kata, "plain", null));
        int perRow = 4;
        for (int start = 0; start < options.size(); start += perRow) {
            LinearLayout row = horizontal();
            for (int i = start; i < start + perRow; i++) {
                if (i >= options.size()) { row.addView(new View(this), new LinearLayout.LayoutParams(0, -1, 1)); continue; }
                KanaKanjiConverter.Segment option = options.get(i);
                TextView cell = new TextView(this);
                cell.setText(option.surface);
                cell.setTextSize(17);
                cell.setSingleLine(true);
                cell.setEllipsize(TextUtils.TruncateAt.END);
                cell.setGravity(Gravity.CENTER);
                boolean current = option.surface.equals(seg.surface);
                cell.setTextColor(keyText);
                cell.setTypeface(Typeface.DEFAULT, current ? Typeface.BOLD : Typeface.NORMAL);
                cell.setBackground(keyBackground(current ? pressedColor(keyColor) : keyColor));
                cell.setOnClickListener(v -> {
                    feedback();
                    List<KanaKanjiConverter.Segment> segs = new ArrayList<>(base.segments);
                    segs.set(segFocus, option);
                    useEditedConversion(segs);
                });
                cell.setOnLongClickListener(v -> {
                    JapaneseDictionary d = JapaneseEngine.dictionaryIfReady();
                    if (d == null || learnPanel == null || option.entry == null) return true;
                    explanationView.setText(option.surface + "  " + option.reading + "  (" + Kana.toRomaji(option.reading) + ")\n"
                            + JapaneseExplainer.shortGloss(option.entry.gloss));
                    clearPanelActions();
                    panelAction("🔊", () -> speak(option.reading));
                    panelAction("✕", () -> showPanel(false));
                    showPanel(true);
                    return true;
                });
                row.addView(cell, new LinearLayout.LayoutParams(0, -1, 1));
            }
            grid.addView(row, new LinearLayout.LayoutParams(-1, dp(keyHeight)));
        }
    }

    /** All candidates in a grid in place of the keys (the ▾ button). */
    private void buildCandidatePanel() {
        int rows = numberRow ? 5 : 4;
        int total = rows * dp(keyHeight);
        KanaKanjiConverter.Candidate base = shownConversion();
        boolean segmented = base != null && base.segments != null && base.segments.size() >= 2;
        if (!segmented) segFocus = -1;
        if (segFocus >= (segmented ? base.segments.size() : 0)) segFocus = -1;
        if (segmented) {
            buildSegmentBar(base);
            total -= dp(keyHeight) * 4 / 5;
        }
        ScrollView scroll = new ScrollView(this);
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(grid, new ScrollView.LayoutParams(-1, -2));
        int perRow = 4;
        if (segFocus >= 0) buildSegmentChoices(base, grid);
        else for (int start = 0; start < jaCandidates.size(); start += perRow) {
            LinearLayout row = horizontal();
            for (int i = start; i < start + perRow; i++) {
                if (i >= jaCandidates.size()) { row.addView(new View(this), new LinearLayout.LayoutParams(0, -1, 1)); continue; }
                KanaKanjiConverter.Candidate c = jaCandidates.get(i);
                TextView cell = candidateCell(c, i == jaSelected);
                cell.setTextColor(keyText);
                cell.setBackground(keyBackground(i == jaSelected ? pressedColor(keyColor) : keyColor));
                cell.setEllipsize(TextUtils.TruncateAt.END);
                row.addView(cell, new LinearLayout.LayoutParams(0, -1, 1));
            }
            grid.addView(row, new LinearLayout.LayoutParams(-1, dp(keyHeight)));
        }
        keysContainer.addView(scroll, new LinearLayout.LayoutParams(-1, Math.max(dp(80), total - dp(keyHeight))));
        keyRow(new String[] {"▴", "space", "⌫", "↵"}, new float[] {1.4f, 4f, 1.4f, 1.4f});
    }

    // ----- Clipboard -------------------------------------------------------------------------

    private void watchClipboard() {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm == null) return;
            clipListener = () -> {
                try {
                    if (!clipboardHistory) return;
                    android.content.ClipData clip = cm.getPrimaryClip();
                    if (clip == null || clip.getItemCount() == 0) return;
                    android.content.ClipDescription d = clip.getDescription();
                    // Apps mark copied passwords and codes as sensitive: never keep those.
                    if (d != null && d.getExtras() != null
                            && d.getExtras().getBoolean("android.content.extra.IS_SENSITIVE", false)) return;
                    CharSequence text = clip.getItemAt(0).coerceToText(this);
                    if (text == null) return;
                    ClipboardHistory.add(this, text.toString());
                    if (clipboardPanel) rebuildKeys();
                } catch (Exception ignored) {
                    // Android only lets the active keyboard read the clipboard; ignore otherwise.
                }
            };
            cm.addPrimaryClipChangedListener(clipListener);
        } catch (Exception ignored) {}
    }

    private void openClipboard() {
        finishRomaji();
        clipboardPanel = !clipboardPanel;
        emoji = false;
        symbols = false;
        rebuildKeys();
        renderSuggestions();
    }

    private void buildClipboardPanel() {
        int rows = numberRow ? 5 : 4;
        int total = rows * dp(keyHeight);
        LinearLayout header = horizontal();
        TextView title = toolbarButton("📋  Clipboard", keyText);
        title.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        title.setPadding(dp(10), 0, 0, 0);
        header.addView(title, new LinearLayout.LayoutParams(0, -1, 1));
        TextView clear = toolbarButton("Clear", keyText);
        clear.setPadding(dp(14), 0, dp(14), 0);
        clear.setOnClickListener(v -> { feedback(); ClipboardHistory.clearUnpinned(this); rebuildKeys(); });
        header.addView(clear, new LinearLayout.LayoutParams(-2, -1));
        keysContainer.addView(header, new LinearLayout.LayoutParams(-1, dp(36)));

        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list, new ScrollView.LayoutParams(-1, -2));
        List<ClipboardHistory.Item> items = ClipboardHistory.items(this);
        if (!clipboardHistory) {
            list.addView(toolbarButton("Clipboard history is off in KotoKey settings", stripText), new LinearLayout.LayoutParams(-1, dp(80)));
        } else if (items.isEmpty()) {
            TextView empty = toolbarButton("Text you copy appears here for 24 hours.\nLong-press an item to pin it.", stripText);
            list.addView(empty, new LinearLayout.LayoutParams(-1, dp(90)));
        }
        // Pinned first, then most recent.
        List<ClipboardHistory.Item> ordered = new ArrayList<>();
        for (ClipboardHistory.Item i : items) if (i.pinned) ordered.add(i);
        for (ClipboardHistory.Item i : items) if (!i.pinned) ordered.add(i);
        for (ClipboardHistory.Item item : ordered) {
            TextView cell = new TextView(this);
            cell.setText((item.pinned ? "📌 " : "") + item.text);
            cell.setTextColor(keyText);
            cell.setTextSize(14);
            cell.setMaxLines(2);
            cell.setEllipsize(TextUtils.TruncateAt.END);
            cell.setPadding(dp(12), dp(9), dp(12), dp(9));
            cell.setBackground(round(keyColor, radius + 2));
            cell.setOnClickListener(v -> {
                feedback();
                InputConnection ic = getCurrentInputConnection();
                if (ic == null) return;
                lastKeyTime = SystemClock.uptimeMillis();
                ic.commitText(item.text, 1);
                queueTranslation();
            });
            cell.setOnLongClickListener(v -> {
                feedback();
                ClipboardHistory.togglePin(this, item.text);
                Toast.makeText(this, item.pinned ? "Unpinned" : "Pinned — kept until you unpin it", Toast.LENGTH_SHORT).show();
                rebuildKeys();
                return true;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(dp(4), dp(3), dp(4), dp(3));
            list.addView(cell, lp);
        }
        keysContainer.addView(scroll, new LinearLayout.LayoutParams(-1, Math.max(dp(80), total - dp(36) - dp(keyHeight))));
        keyRow(new String[] {"ABC", "🌐", "space", "⌫"}, new float[] {1.4f, 1.2f, 5f, 1.4f});
    }

    // ----- Voice typing ----------------------------------------------------------------------

    private void toggleVoice() {
        if (listening) { stopVoice(); renderSuggestions(); return; }
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Allow the microphone for KotoKey to use voice typing", Toast.LENGTH_LONG).show();
            Intent intent = new Intent(this, MainActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            intent.putExtra("request_microphone", true);
            startActivity(intent);
            return;
        }
        if (!android.speech.SpeechRecognizer.isRecognitionAvailable(this)) {
            Toast.makeText(this, "This phone has no speech recognition service (install or enable Google's speech services)",
                    Toast.LENGTH_LONG).show();
            return;
        }
        finishRomaji();
        recognizer = android.speech.SpeechRecognizer.createSpeechRecognizer(this);
        recognizer.setRecognitionListener(new android.speech.RecognitionListener() {
            @Override public void onReadyForSpeech(android.os.Bundle params) {}
            @Override public void onBeginningOfSpeech() {}
            @Override public void onRmsChanged(float rmsdB) {}
            @Override public void onBufferReceived(byte[] buffer) {}
            @Override public void onEndOfSpeech() {}
            @Override public void onEvent(int eventType, android.os.Bundle params) {}
            @Override public void onPartialResults(android.os.Bundle partial) {
                String text = firstResult(partial);
                InputConnection ic = getCurrentInputConnection();
                if (text != null && ic != null) ic.setComposingText(text, 1);
            }
            @Override public void onResults(android.os.Bundle results) {
                String text = firstResult(results);
                InputConnection ic = getCurrentInputConnection();
                if (ic != null) {
                    lastKeyTime = SystemClock.uptimeMillis();
                    if (text == null || text.isEmpty()) { ic.setComposingText("", 1); ic.finishComposingText(); }
                    else {
                        ic.setComposingText("", 1);
                        ic.finishComposingText();
                        boolean english = !Kana.isJapanese(text);
                        if (english && needsSpaceBeforeWord(ic)) text = " " + text;
                        ic.commitText(text, 1);
                    }
                }
                stopVoice();
                renderSuggestions();
                queueTranslation();
            }
            @Override public void onError(int error) {
                InputConnection ic = getCurrentInputConnection();
                if (ic != null) ic.finishComposingText();
                String why = error == android.speech.SpeechRecognizer.ERROR_NO_MATCH
                        || error == android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT ? "Didn't catch that"
                        : error == android.speech.SpeechRecognizer.ERROR_NETWORK
                        || error == android.speech.SpeechRecognizer.ERROR_NETWORK_TIMEOUT ? "Voice typing needs a connection or an offline speech pack"
                        : error == android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ? "Microphone permission is off"
                        : "Voice typing stopped";
                Toast.makeText(KotoKeyboardService.this, why, Toast.LENGTH_SHORT).show();
                stopVoice();
                renderSuggestions();
            }
        });
        Intent intent = new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        intent.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        intent.putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, japaneseInput ? "ja-JP" : "en-US");
        intent.putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        intent.putExtra(android.speech.RecognizerIntent.EXTRA_CALLING_PACKAGE, getPackageName());
        try {
            recognizer.startListening(intent);
            listening = true;
        } catch (Exception e) {
            stopVoice();
            Toast.makeText(this, "Couldn't start voice typing", Toast.LENGTH_SHORT).show();
        }
        renderSuggestions();
    }

    private static String firstResult(android.os.Bundle b) {
        if (b == null) return null;
        java.util.ArrayList<String> list = b.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION);
        return list == null || list.isEmpty() ? null : list.get(0);
    }

    private void stopVoice() {
        listening = false;
        if (recognizer != null) {
            try { recognizer.cancel(); recognizer.destroy(); } catch (Exception ignored) {}
            recognizer = null;
        }
    }

    /** 📋 and 🎤 at the right of the strip. */
    private void addUtilityIcons() {
        TextView clip = toolbarButton("📋", stripText);
        clip.setTextSize(15);
        clip.setOnClickListener(v -> { feedback(); openClipboard(); });
        suggestionsContainer.addView(clip, new LinearLayout.LayoutParams(dp(34), -1));
        TextView mic = toolbarButton("🎤", stripText);
        mic.setTextSize(15);
        mic.setOnClickListener(v -> { feedback(); toggleVoice(); });
        suggestionsContainer.addView(mic, new LinearLayout.LayoutParams(dp(34), -1));
    }

    private void openSetup() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
    }
}
