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
    private static final Set<String> FUNCTION_KEYS = new HashSet<>(Arrays.asList("⇧", "⌫", "↵", "☺"));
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

    // Gboard-style typing state.
    private final List<KeyView> letterKeys = new ArrayList<>();
    private KeyView shiftKey;
    private List<String> altOptions = new ArrayList<>();
    private int altIndex;
    private int altLeft;
    private int altCell;
    private LinearLayout altRow;
    private Map<String, Integer> glideDictionary;
    private String glideWord = "";
    private List<String> glideAlternatives = new ArrayList<>();
    /** After a glide, the next tapped letter starts a new word with a space, as in Gboard. */
    private boolean phantomSpace;
    /** The space before the cursor was inserted by the keyboard (suggestion pick), not typed. */
    private boolean autoSpace;
    private long lastSpaceTime;
    private long lastKeyTime;

    private int dp(float value) { return (int)(value * getResources().getDisplayMetrics().density + .5f); }

    /** A key that can also draw its long-press hint (digit or symbol) in the corner. */
    static final class KeyView extends TextView {
        String id = "";
        String hint;
        private final Paint hintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        KeyView(Context context) { super(context); }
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
        appearance = getSharedPreferences(APPEARANCE, MODE_PRIVATE);
        loadAppearance();
        WordSuggestions.initialize(this);
        enToJa = TranslationModels.create(true);
        jaToEn = TranslationModels.create(false);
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
        keyHeight = appearance.getInt("height", 48);
        gap = appearance.getInt("spacing", 1);
        radius = appearance.getInt("radius", 6);
        fontSize = appearance.getInt("font", 22);
        boolean modern = appearance.getBoolean("modern", false);
        lightKeys = appearance.getBoolean("light", false);
        surfaceColor = lightKeys ? 0xffe4e8ef : (modern ? 0xff151b2a : BACKGROUND);
        keyColor = lightKeys ? 0xfffafcff : (modern ? 0xff394c73 : KEY_BACKGROUND);
    }

    @Override public void onDestroy() {
        requestVersion++;
        if (pendingTranslate != null) handler.removeCallbacks(pendingTranslate);
        dismissKeyPopup();
        dismissAlternates();
        if (enToJa != null) enToJa.close();
        if (jaToEn != null) jaToEn.close();
        super.onDestroy();
    }

    @Override public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info, restarting);
        romaji = "";
        shift = false;
        capsLock = false;
        symbols = false;
        symbolsPage2 = false;
        emoji = false;
        clearGlide();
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
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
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
        dismissKeyPopup();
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
        applyAppearance();

        // One compact strip: translation preview OR word suggestions, never stacked.
        suggestionsContainer = horizontal();
        suggestionsContainer.setPadding(dp(3), dp(2), dp(3), dp(2));
        root.addView(suggestionsContainer, new LinearLayout.LayoutParams(-1, dp(42)));

        directionView = toolbarButton("EN → 日本語", 0xffd9e7ff);
        translateView = new TextView(this);
        translateView.setTextColor(TEXT);
        translateView.setTextSize(13);
        translateView.setSingleLine(true);
        translateView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        translateView.setGravity(Gravity.CENTER_VERTICAL);
        translateView.setPadding(dp(7), 0, dp(7), 0);
        translateView.setOnClickListener(v -> onTranslationTap());
        // Keep the translation bar inside the same 42dp strip as predictions.
        // The direction switch and optional explanation live in that strip too.

        explanationView = new TextView(this);
        explanationView.setTextColor(0xffd6e8ff);
        explanationView.setTextSize(13);
        explanationView.setBackground(round(0xff354561, 8));
        explanationView.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams explanationLp = new LinearLayout.LayoutParams(-1, -2);
        explanationLp.setMargins(dp(3), 0, dp(3), dp(4));
        root.addView(explanationView, explanationLp);
        explanationView.setVisibility(View.GONE);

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
        if ("transparent".equals(background)) root.setBackgroundColor(0xe8202734);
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
        if (explanationView != null && !translationEnabled) explanationView.setVisibility(View.GONE);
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

    private Drawable keyBackground(int color) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[] {android.R.attr.state_pressed},
                new InsetDrawable(round(pressedColor(color), radius), dp(gap), dp(1), dp(gap), dp(1)));
        states.addState(new int[] {},
                new InsetDrawable(round(color, radius), dp(gap), dp(1), dp(gap), dp(1)));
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
        shiftKey = null;
        if (directionView != null) directionView.setText(japaneseInput ? "日本語 → EN" : "EN → 日本語");
        if (emoji && !numberField) { buildEmojiPanel(); return; }
        if (numberRow && !numberField && !symbols) {
            keyRow(new String[] {"1","2","3","4","5","6","7","8","9","0"}, null);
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
                    new float[] {1.45f,1,1,1,1,1,1,1,1.45f});
            keyRow(new String[] {"ABC", "🌐", ",", "space", ".", "↵"},
                    new float[] {1.3f, 1.3f, 0.8f, 4.1f, 0.8f, 1.2f});
            return;
        }
        if (symbols) {
            keyRow(new String[] {"1","2","3","4","5","6","7","8","9","0"}, null);
            keyRow(new String[] {"@","#","$","_","&","-","+","(",")","/"}, null);
            keyRow(new String[] {"=\\<","*","\"","'",":",";","!","?","⌫"},
                    new float[] {1.45f,1,1,1,1,1,1,1,1.45f});
            keyRow(new String[] {"ABC", "🌐", ",", "space", ".", "↵"},
                    new float[] {1.3f, 1.3f, 0.8f, 4.1f, 0.8f, 1.2f});
            return;
        }
        keyRow(new String[] {"q","w","e","r","t","y","u","i","o","p"}, null);
        keyRow(new String[] {"a","s","d","f","g","h","j","k","l"}, null);
        keyRow(new String[] {"⇧","z","x","c","v","b","n","m","⌫"},
                new float[] {1.45f,1,1,1,1,1,1,1,1.45f});
        keyRow(new String[] {"?123", ",", "☺", "space", ".", "↵"},
                new float[] {1.4f,.75f,.9f,4.4f,.75f,1.3f});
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
        LinearLayout row = horizontal();
        row.setPadding(0, 0, 0, 0);
        if (!symbols && !numberField && keys.length == 9 && keys[0].equals("a"))
            row.setPadding(dp(15), 0, dp(15), 0);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, dp(keyHeight));
        keysContainer.addView(row, rowParams);
        int textColor = lightKeys ? 0xff20232a : TEXT;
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
            key.setText(label);
            key.setTextColor(id.equals("↵") ? TEXT : textColor);
            if (id.equals("space")) key.setTextColor((textColor & 0x00ffffff) | 0x80000000);
            key.setTextSize(id.equals("space") ? 12 : id.length() > 2 || label.length() > 2 ? 14 : fontSize);
            key.setGravity(Gravity.CENTER);
            key.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
            boolean special = id.equals("⇧") || id.equals("⌫") || id.equals("?123")
                    || id.equals("ABC") || id.equals("🌐") || id.equals("=\\<");
            int bg = id.equals("↵") ? ACCENT_BACKGROUND : special ? SPECIAL_BACKGROUND : KEY_BACKGROUND;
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

            if (id.equals("⌫")) key.setOnTouchListener(backspaceTouch());
            else if (id.equals("space")) key.setOnTouchListener(spaceTouch());
            else if (isCharacterKey(id)) key.setOnTouchListener(characterTouch(key));
            else {
                key.setOnClickListener(v -> press(id));
                key.setOnTouchListener((v, e) -> {
                    if (e.getActionMasked() == MotionEvent.ACTION_DOWN) feedback();
                    return false;
                });
                if (id.equals("☺") || id.equals("🌐")) {
                    // Long-press: Android's keyboard picker (other languages, voice keyboards…).
                    key.setOnLongClickListener(v -> { showInputMethodPicker(); return true; });
                }
            }
        }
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
            shiftKey.setBackground(keyBackground(capsLock ? ACCENT_BACKGROUND : SPECIAL_BACKGROUND));
            shiftKey.setTextColor(capsLock ? TEXT : (lightKeys ? 0xff20232a : TEXT));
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
        if (capsLock) return;
        boolean want = false;
        if (autoCap && !japaneseInput && !symbols && !emoji && !numberField && !privateField) {
            InputConnection ic = getCurrentInputConnection();
            int flags = capsModeFlags();
            // InputType cap flags share their values with TextUtils.CAP_MODE_*.
            if (ic != null && flags != 0) want = ic.getCursorCapsMode(flags) != 0;
        }
        if (want != shift) { shift = want; refreshShiftState(); }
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
                    if (repeats > 20) deleteWordBefore(); else backspace();
                    renderSuggestions(); queueTranslation();
                    repeatHandler.postDelayed(this, repeats > 20 ? 150 : 60);
                }
            };
            @Override public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        v.setPressed(true);
                        repeating = true; swiping = false; selectionShown = false;
                        repeats = 0; deleteLength = 0; downX = e.getRawX();
                        feedback();
                        repeatHandler.postDelayed(repeat, 380);
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        float pulled = downX - e.getRawX();
                        if (gestures && !swiping && repeats == 0 && pulled > dp(28)) {
                            swiping = true;
                            repeating = false;
                            repeatHandler.removeCallbacks(repeat);
                            finishRomaji();
                            origin = cursorPosition();
                        }
                        if (swiping) {
                            int words = pulled < dp(28) ? 0 : 1 + (int)((pulled - dp(28)) / dp(24));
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
                                if (deleteLength > 0) ic.deleteSurroundingText(deleteLength, 0);
                                ic.endBatchEdit();
                            }
                            clearGlide();
                        } else if (repeats == 0) backspace();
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
    }

    // ----- Popups ----------------------------------------------------------------------------

    private void showKeyPopup(View anchor, String label) {
        dismissKeyPopup();
        TextView preview = toolbarButton(label, TEXT);
        preview.setTextSize(27);
        preview.setBackground(round(0xff526784, 9));
        keyPopup = new PopupWindow(preview, dp(49), dp(58), false);
        keyPopup.setBackgroundDrawable(round(0xff526784, 9));
        keyPopup.setOutsideTouchable(false);
        keyPopup.setTouchable(false);
        try { keyPopup.showAsDropDown(anchor, (anchor.getWidth() - dp(49))/2, -dp(112)); }
        catch (Exception ignored) {}
    }
    private void dismissKeyPopup() {
        if (keyPopup != null) { keyPopup.dismiss(); keyPopup = null; }
    }

    /** Gboard-style long-press bar. Slide along it and release to pick; the first option is preselected. */
    private void showAlternates(View anchor, List<String> options) {
        dismissAlternates();
        altOptions = options;
        altIndex = 0;
        altCell = dp(36);
        altRow = horizontal();
        altRow.setPadding(dp(3), dp(3), dp(3), dp(3));
        altRow.setBackground(round(lightKeys ? 0xfff2f4f8 : 0xff3d4a5e, 10));
        for (String option : options) {
            TextView cell = toolbarButton(option, lightKeys ? 0xff20232a : TEXT);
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
            cell.setBackground(selected ? round(ACCENT_BACKGROUND, 8) : null);
            cell.setTextColor(selected || !lightKeys ? TEXT : 0xff20232a);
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
            TextView tab = toolbarButton(EmojiData.TABS[i], TEXT);
            tab.setTextSize(17);
            if (i == emojiCategory) tab.setBackground(round(0xff3d4a5e, 8));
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
            TextView empty = toolbarButton("Emoji you use will appear here", 0xffaab6c8);
            grid.addView(empty, new LinearLayout.LayoutParams(-1, dp(80)));
        }
        int perRow = 8;
        for (int start = 0; start < list.length; start += perRow) {
            LinearLayout row = horizontal();
            for (int i = start; i < start + perRow; i++) {
                if (i >= list.length) { row.addView(new View(this), new LinearLayout.LayoutParams(0, -1, 1)); continue; }
                final String value = list[i];
                TextView cell = toolbarButton(value, TEXT);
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

    @Override public boolean glideStartAllowed(float x, float y) {
        if (!glideTyping || japaneseInput || symbols || emoji || numberField || privateField) return false;
        if (altPopup != null) return false;
        return letterKeyAt(x, y) != null;
    }

    @Override public boolean glideStillAllowed() { return altPopup == null; }

    @Override public float glideThreshold() {
        float width = averageKeyWidth();
        return Math.max(dp(16), width * 0.7f);
    }

    private KeyView letterKeyAt(float x, float y) {
        for (KeyView key : letterKeys) {
            View row = (View) key.getParent();
            if (row == null) continue;
            float left = row.getLeft() + key.getLeft(), top = row.getTop() + key.getTop();
            if (x >= left && x < left + key.getWidth() && y >= top && y < top + key.getHeight()) return key;
        }
        return null;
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
        for (KeyView key : letterKeys) {
            View row = (View) key.getParent();
            centers.put(key.id.charAt(0), new float[] {
                    row.getLeft() + key.getLeft() + key.getWidth() / 2f,
                    row.getTop() + key.getTop() + key.getHeight() / 2f});
        }
        if (glideDictionary == null) glideDictionary = WordSuggestions.dictionary();
        GestureTyping decoder = new GestureTyping(centers, averageKeyWidth());
        List<String> words = decoder.decode(path, glideDictionary,
                AdaptiveLearning.glideBoosts(this, previousCompletedWord), 4);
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
            try { ((AudioManager)getSystemService(AUDIO_SERVICE)).playSoundEffect(AudioManager.FX_KEY_CLICK, 0.35f); }
            catch (Exception ignored) {}
        }
    }

    private void performHapticFeedbackSafe() {
        if (root != null) root.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
    }

    // ----- Typing ----------------------------------------------------------------------------

    private void press(String id) {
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
            case "☺":
                finishRomaji();
                emoji = true;
                if (recentEmoji().length == 0 && emojiCategory == 0) emojiCategory = 1;
                rebuildKeys();
                renderSuggestions();
                return;
            case "?123": finishRomaji(); symbols = true; symbolsPage2 = false; emoji = false; rebuildKeys(); renderSuggestions(); return;
            case "=\\<": symbolsPage2 = true; rebuildKeys(); return;
            case "ABC":
                finishRomaji(); symbols = false; symbolsPage2 = false; emoji = false;
                rebuildKeys(); updateAutoShift(); renderSuggestions(); return;
            case "⇧": onShiftKey(); return;
            case "⌫": autoSpace = false; backspace(); break;
            case "space":
                autoSpace = false;
                if (japaneseInput && !symbols && !numberField) {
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
                    autoCorrectLastWord();
                    CharSequence trailing = ic.getTextBeforeCursor(1, 0);
                    // Don't double up after a space the keyboard inserted itself (suggestion pick).
                    if (!(wasAutoSpace && trailing != null && trailing.toString().endsWith(" ")))
                        ic.commitText(" ", 1);
                    lastSpaceTime = now;
                    if (!typed.isEmpty()) {
                        String corrected = lastAutoCorrected.isEmpty() ? typed : lastAutoCorrected;
                        AdaptiveLearning.observe(this, previousCompletedWord, corrected);
                        // Do not permanently learn a likely misspelling as a valid dictionary word.
                        if (WordSuggestions.correction(typed) == null) learnWord(typed);
                        previousCompletedWord = corrected;
                    }
                }
                break;
            case "↵":
                autoSpace = false;
                lastAutoOriginal = "";
                lastAutoCorrected = "";
                finishRomaji();
                EditorInfo info = getCurrentInputEditorInfo();
                int action = info == null ? EditorInfo.IME_ACTION_NONE : (info.imeOptions & EditorInfo.IME_MASK_ACTION);
                boolean noEnterAction = info != null && (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
                if (!noEnterAction && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
                    if (!ic.performEditorAction(action)) ic.commitText("\n", 1);
                } else ic.commitText("\n", 1);
                previousCompletedWord = "";
                break;
            default:
                autoSpace = false;
                lastAutoOriginal = "";
                lastAutoCorrected = "";
                if (japaneseInput && !symbols && !numberField && id.length() == 1
                        && id.charAt(0) >= 'a' && id.charAt(0) <= 'z') {
                    romaji += id;
                    ic.setComposingText(RomajiKana.convert(romaji, false), 1);
                } else {
                    finishRomaji();
                    String str = id;
                    if (japaneseInput && !symbols && !numberField && id.equals(".")) str = "。";
                    if (japaneseInput && !symbols && !numberField && id.equals(",")) str = "、";
                    boolean letter = str.length() == 1 && Character.isLetter(str.charAt(0));
                    if (upperCase() && letter) {
                        str = str.toUpperCase(Locale.ROOT);
                        if (!capsLock) { shift = false; refreshShiftState(); }
                    }
                    boolean englishText = !japaneseInput && !numberField && !privateField;
                    if (englishText && wasPhantom && (letter || Character.isDigit(str.charAt(0)))) {
                        // Tapping after a glided word starts a new word.
                        ic.commitText(" ", 1);
                    }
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
        renderSuggestions();
        queueTranslation();
        updateAutoShift();
    }

    private void learnWord(String word) {
        WordSuggestions.learn(this, word);
        glideDictionary = null; // rebuilt with the new word on the next glide
    }

    private void changeLanguage() {
        finishRomaji();
        japaneseInput = !japaneseInput;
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
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) ic.commitText(RomajiKana.convert(romaji, true), 1);
        romaji = "";
    }

    private String lastAutoOriginal = "";
    private String previousCompletedWord = "";
    private String lastAutoCorrected = "";

    private void backspace() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        lastKeyTime = SystemClock.uptimeMillis();
        if (romaji.isEmpty()) {
            CharSequence selected = ic.getSelectedText(0);
            if (selected != null && selected.length() > 0) {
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
                ic.beginBatchEdit();
                ic.deleteSurroundingText(lastAutoCorrected.length() + 1, 0);
                ic.commitText(lastAutoOriginal, 1);
                ic.endBatchEdit();
                AdaptiveLearning.reject(this, lastAutoOriginal, lastAutoCorrected);
                glideDictionary = null;
                lastAutoOriginal = "";
                lastAutoCorrected = "";
                return;
            }
        }
        lastAutoOriginal = "";
        lastAutoCorrected = "";
        if (romaji.isEmpty() && glideActive()) {
            // Like Gboard, the first backspace after a glide removes the whole glided word.
            ic.deleteSurroundingText(glideWord.length(), 0);
            clearGlide();
            return;
        }
        clearGlide();
        if (!romaji.isEmpty()) {
            romaji = romaji.substring(0, romaji.length() - 1);
            if (romaji.isEmpty()) {
                ic.setComposingText("", 1);
                ic.finishComposingText();
            } else ic.setComposingText(RomajiKana.convert(romaji, false), 1);
        } else {
            if (!ic.deleteSurroundingTextInCodePoints(1, 0)) sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
        }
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
    private String pendingCorrection(String typed) {
        if (!autoCorrect || privateField || japaneseInput || symbols || typed.isEmpty()) return null;
        String corrected = WordSuggestions.correction(typed);
        if (corrected == null || AdaptiveLearning.rejected(this, typed, corrected)) return null;
        return corrected;
    }

    private void autoCorrectLastWord() {
        String old = currentEnglishWord();
        String corrected = pendingCorrection(old);
        if (corrected == null) return;
        InputConnection ic = getCurrentInputConnection();
        if (ic != null) {
            ic.beginBatchEdit();
            ic.deleteSurroundingText(old.length(), 0);
            ic.commitText(corrected, 1);
            ic.endBatchEdit();
            lastAutoOriginal = old;
            lastAutoCorrected = corrected;
        }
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
        TextView swap = toolbarButton("⇄", 0xffd9e7ff);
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
            String correction = pendingCorrection(prefix);
            List<String> options = new ArrayList<>();
            for (String s : AdaptiveLearning.predict(this, previousCompletedWord, prefix, 3))
                addCandidate(options, matchCase(s, prefix, false), prefix, correction);
            for (String s : WordSuggestions.suggestions(prefix))
                addCandidate(options, matchCase(s, prefix, false), prefix, correction);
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
            TextView explain = toolbarButton("?", 0xffcdd5e2);
            suggestionsContainer.addView(explain, new LinearLayout.LayoutParams(dp(32), -1));
            explain.setOnClickListener(v -> toggleExplanation());
            return;
        }
        if (privateField || numberField) {
            suggestionLabel("Private input", null);
            return;
        }
        if (japaneseInput) {
            suggestionLabel("Romaji → ひらがな", null);
            return;
        }
        if (emoji) {
            suggestionLabel("Emoji · long-press ☺ for other keyboards", null);
            return;
        }

        // 4. Next-word predictions.
        TextView lesson = toolbarButton("学", 0xffd9e7ff);
        suggestionsContainer.addView(lesson, new LinearLayout.LayoutParams(dp(36), -1));
        lesson.setOnClickListener(v -> showLearningTip());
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
        line.setBackgroundColor(0x33ffffff);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(1), dp(20));
        suggestionsContainer.addView(line, lp);
    }

    /** @param forgettable a learned word that long-press can remove from predictions. */
    private void suggestionSlot(String text, boolean bold, Runnable action, String forgettable) {
        TextView view = new TextView(this);
        view.setText(text == null ? "" : text);
        view.setTextColor(0xffd6e2f2);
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
            glideDictionary = null;
            Toast.makeText(this, "Removed “" + forgettable + "” from suggestions", Toast.LENGTH_SHORT).show();
            renderSuggestions();
            return true;
        });
    }

    private void suggestionLabel(String text, Runnable action) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(0xffd6e2f2);
        view.setTextSize(13);
        view.setGravity(Gravity.CENTER);
        view.setMaxLines(1);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, 1);
        suggestionsContainer.addView(view, params);
        if (action != null) view.setOnClickListener(v -> action.run());
    }

    /** Keep exactly what was typed (tapping the left slot), and stop correcting it. */
    private void applyLiteral(String typed) {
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
        else if (!latestTranslation.isEmpty()) translateView.setText("⇄  " + latestTranslation + "    ↳ tap to replace");
        else translateView.setText(japaneseInput ? "Type Japanese to see English here…" : "Type English to see Japanese here…");
        renderSuggestions();
    }

    private String activePhraseRaw() {
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return "";
        CharSequence context = ic.getTextBeforeCursor(240, 0);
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
            translator.translate(source)
                    .addOnSuccessListener(result -> {
                        if (version != requestVersion || translateView == null) return;
                        latestTranslation = JapaneseStyle.rewrite(this, result, japaneseInput);
                        latestSourceRaw = sourceRaw;
                        latestSourceTrim = source;
                        updateTranslationBar();
                        if (explaining) updateExplanation();
                    })
                    .addOnFailureListener(error -> {
                        if (version == requestVersion && translateView != null)
                            translateView.setText("Translation unavailable. Open Setup and check the models.");
                    });
        };
        handler.postDelayed(pendingTranslate, 170);
    }

    private void onTranslationTap() {
        if (!modelsReady()) { openSetup(); return; }
        if (privateField || numberField || latestTranslation.isEmpty() || latestSourceRaw.isEmpty()) return;
        InputConnection ic = getCurrentInputConnection();
        if (ic == null) return;
        CharSequence before = ic.getTextBeforeCursor(240, 0);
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
        if (explanationView == null) return;
        explanationView.setVisibility(explaining ? View.VISIBLE : View.GONE);
        if (explaining) updateExplanation();
    }

    private void updateExplanation() {
        if (explanationView == null) return;
        explanationView.setText(GrammarTips.explain(latestSourceTrim, latestTranslation));
    }

    private void showLearningTip() {
        if (privateField || numberField || explanationView == null) return;
        explanationView.setText(JapaneseLearning.next(this));
        explanationView.setVisibility(View.VISIBLE);
    }

    private void openSetup() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
    }
}
