package com.kotokey.ime;

import android.app.Activity;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Small toolkit for settings-style screens in the manner of Samsung's One UI: a large title
 * with space above it, grouped rounded cards, and rows with a title, a summary and a control.
 * Follows the phone's light/dark setting.
 */
final class OneUi {
    final Activity activity;
    final ScrollView scroll;
    final LinearLayout root;
    final boolean dark;
    final int background, cardColor, textColor, summaryColor, dividerColor;
    static final int ACCENT = 0xff3e91ff;
    private LinearLayout card;

    OneUi(Activity activity) {
        this.activity = activity;
        int night = activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        dark = night == Configuration.UI_MODE_NIGHT_YES;
        background = dark ? 0xff000000 : 0xfff2f2f2;
        cardColor = dark ? 0xff171717 : 0xfffcfcfc;
        textColor = dark ? 0xfffafafa : 0xff010101;
        summaryColor = dark ? 0xff9b9b9b : 0xff737373;
        dividerColor = dark ? 0xff2a2a2a : 0xffe3e3e3;
        scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(background);
        root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(12), 0, dp(12), dp(32));
        scroll.addView(root);
        // Android 15+ draws apps edge to edge: keep content clear of the status and navigation bars.
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            scroll.setClipToPadding(false);
            scroll.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets bars = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.displayCutout());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                return insets;
            });
        }
        activity.getWindow().setStatusBarColor(background);
        activity.getWindow().setNavigationBarColor(background);
        if (!dark) activity.getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }

    int dp(float v) { return (int) (activity.getResources().getDisplayMetrics().density * v + .5f); }

    void clear() { root.removeAllViews(); card = null; scroll.scrollTo(0, 0); }

    /** One UI's expanded title: big, with breathing room above it. */
    void header(String title, String subtitle) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(dp(12), dp(64), dp(12), dp(36));
        TextView t = new TextView(activity);
        t.setText(title);
        t.setTextSize(34);
        t.setTextColor(textColor);
        t.setGravity(Gravity.CENTER);
        box.addView(t);
        if (subtitle != null) {
            TextView s = new TextView(activity);
            s.setText(subtitle);
            s.setTextSize(14);
            s.setTextColor(summaryColor);
            s.setGravity(Gravity.CENTER);
            s.setPadding(0, dp(6), 0, 0);
            box.addView(s);
        }
        root.addView(box);
        card = null;
    }

    /** Small grey label above a group. */
    void category(String label) {
        TextView t = new TextView(activity);
        t.setText(label);
        t.setTextSize(13);
        t.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        t.setTextColor(summaryColor);
        t.setPadding(dp(22), dp(18), dp(22), dp(6));
        root.addView(t);
        card = null;
    }

    /** Start a new rounded group; following rows go into it. */
    LinearLayout card() {
        card = new LinearLayout(activity);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(cardColor, 26));
        card.setClipToOutline(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(4), 0, dp(4));
        root.addView(card, lp);
        return card;
    }

    private LinearLayout currentCard() { return card == null ? card() : card; }

    private void divider() {
        LinearLayout c = currentCard();
        if (c.getChildCount() == 0) return;
        View line = new View(activity);
        line.setBackgroundColor(dividerColor);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(0.6f)));
        lp.setMargins(dp(22), 0, dp(22), 0);
        c.addView(line, lp);
    }

    GradientDrawable round(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private LinearLayout rowBox(Runnable onClick) {
        divider();
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(64));
        row.setPadding(dp(22), dp(12), dp(18), dp(12));
        if (onClick != null) {
            row.setBackground(new RippleDrawable(ColorStateList.valueOf(dark ? 0x22ffffff : 0x14000000), null, null));
            row.setOnClickListener(v -> onClick.run());
        }
        currentCard().addView(row, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    private LinearLayout texts(LinearLayout row, String title, String summary) {
        LinearLayout col = new LinearLayout(activity);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(activity);
        t.setText(title);
        t.setTextSize(17);
        t.setTextColor(textColor);
        col.addView(t);
        if (summary != null && !summary.isEmpty()) {
            TextView s = new TextView(activity);
            s.setText(summary);
            s.setTextSize(13.5f);
            s.setTextColor(summaryColor);
            s.setPadding(0, dp(2), 0, 0);
            s.setTag("summary");
            col.addView(s);
        }
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        return col;
    }

    /** A tappable row; returns its summary view (or null) so callers can update it. */
    TextView row(String title, String summary, Runnable onClick) {
        LinearLayout row = rowBox(onClick);
        LinearLayout col = texts(row, title, summary == null ? "" : summary);
        View s = col.findViewWithTag("summary");
        if (s == null) {
            TextView added = new TextView(activity);
            added.setTextSize(13.5f);
            added.setTextColor(summaryColor);
            added.setVisibility(View.GONE);
            col.addView(added);
            return added;
        }
        return (TextView) s;
    }

    /** A row with a value or button label on the right (accent colour). */
    TextView valueRow(String title, String summary, String value, Runnable onClick) {
        LinearLayout row = rowBox(onClick);
        texts(row, title, summary);
        TextView v = new TextView(activity);
        v.setText(value);
        v.setTextSize(15);
        v.setTextColor(ACCENT);
        v.setPadding(dp(12), 0, 0, 0);
        row.addView(v, new LinearLayout.LayoutParams(-2, -2));
        return v;
    }

    Switch switchRow(String title, String summary, boolean value, java.util.function.Consumer<Boolean> onChange) {
        Switch sw = new Switch(activity);
        LinearLayout row = rowBox(sw::toggle);
        texts(row, title, summary);
        sw.setChecked(value);
        sw.setOnCheckedChangeListener((b, on) -> onChange.accept(on));
        row.addView(sw, new LinearLayout.LayoutParams(-2, -2));
        return sw;
    }

    void slider(String title, int min, int max, int value, String unit, java.util.function.IntConsumer onChange) {
        LinearLayout row = rowBox(null);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setGravity(Gravity.START);
        TextView t = new TextView(activity);
        t.setTextSize(17);
        t.setTextColor(textColor);
        t.setText(title + " · " + value + unit);
        row.addView(t);
        SeekBar bar = new SeekBar(activity);
        bar.setMax(max - min);
        bar.setProgress(value - min);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean user) {
                t.setText(title + " · " + (p + min) + unit);
                if (user) onChange.accept(p + min);
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        row.addView(bar, new LinearLayout.LayoutParams(-1, -2));
    }

    /** Plain explanatory text inside the current card. */
    TextView note(String text) {
        LinearLayout row = rowBox(null);
        row.setMinimumHeight(0);
        TextView t = new TextView(activity);
        t.setText(text);
        t.setTextSize(14);
        t.setTextColor(summaryColor);
        t.setLineSpacing(0, 1.15f);
        row.addView(t, new LinearLayout.LayoutParams(-1, -2));
        return t;
    }

    /** A view placed in the current card with standard padding. */
    void custom(View v) {
        LinearLayout row = rowBox(null);
        row.setMinimumHeight(0);
        row.addView(v, new LinearLayout.LayoutParams(-1, -2));
    }

    /** A rounded, filled button outside cards. */
    TextView button(String label, Runnable onClick) {
        TextView b = pill(label, onClick, true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(52));
        lp.setMargins(dp(8), dp(8), dp(8), dp(4));
        root.addView(b, lp);
        card = null;
        return b;
    }

    TextView pill(String label, Runnable onClick, boolean filled) {
        TextView b = new TextView(activity);
        b.setText(label);
        b.setTextSize(16);
        b.setGravity(Gravity.CENTER);
        b.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        b.setTextColor(filled ? 0xffffffff : ACCENT);
        GradientDrawable bg = round(filled ? ACCENT : (dark ? 0xff262626 : 0xffe9eef7), 26);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff), bg, null));
        b.setPadding(dp(18), 0, dp(18), 0);
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    TextView text(String s, float size, int color) {
        TextView t = new TextView(activity);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    static void removeFromParent(View v) {
        if (v.getParent() instanceof ViewGroup) ((ViewGroup) v.getParent()).removeView(v);
    }
}
