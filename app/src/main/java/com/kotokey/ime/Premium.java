package com.kotokey.ime;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Locale;

/**
 * KotoKey Premium: which features are free, and whether you have Premium.
 *
 * The keyboard only ever reads the cached answer here. It never talks to Google Play, so billing
 * never sees anything you type. Typing, autocorrect, predictions and basic translation are always
 * free, and nothing interrupts typing to sell Premium: locked features say so only when tapped.
 *
 * In the GitHub build ({@code BuildConfig.PREMIUM_GATED} false) everything is unlocked, because
 * Google Play billing only works for apps installed from Google Play.
 */
final class Premium {
    static final String PRODUCT_ID = "kotokey_premium";
    static final String MONTHLY = "monthly";
    static final String ANNUAL = "annual";

    static final String PRIVACY_URL = "https://github.com/jakerja24-bit/Kotokey/blob/main/docs/PRIVACY_POLICY.md";
    static final String TERMS_URL = "https://github.com/jakerja24-bit/Kotokey/blob/main/docs/TERMS_OF_SERVICE.md";
    static final String MANAGE_URL = "https://play.google.com/store/account/subscriptions?sku=" + PRODUCT_ID
            + "&package=com.kotokey.ime";

    /** Free plan limits. Cards you already have are never removed or locked. */
    static final int FREE_BUBBLE_PER_DAY = 10;
    static final int FREE_CARD_LIMIT = 200;
    static final String FREE_STYLE = "neutral";

    private static final String PREFS = "premium";

    private Premium() {}

    /** Does this phone have Premium (or is this the GitHub build, where everything is unlocked)? */
    static boolean isPremium(Context c) {
        if (!BuildConfig.PREMIUM_GATED) return !simulateFree(c);
        return EntitlementStore.load(c).premiumAt(System.currentTimeMillis());
    }

    /** GitHub build only: preview the free plan (Settings → About → Developer). */
    static boolean simulateFree(Context c) {
        return !BuildConfig.PREMIUM_GATED && prefs(c).getBoolean("simulate_free", false);
    }

    static void setSimulateFree(Context c, boolean on) { prefs(c).edit().putBoolean("simulate_free", on).apply(); }

    // ----- Feature rules ------------------------------------------------------------------------

    /** Translation styles: Neutral is free; Masculine, Casual, Polite, Formal and Romantic are Premium. */
    static boolean styleAllowed(Context c, String style) { return FREE_STYLE.equals(style) || isPremium(c); }

    /** The style to use: yours, or Neutral while Premium is off (your choice is kept for later). */
    static String effectiveStyle(Context c, String chosen) { return styleAllowed(c, chosen) ? chosen : FREE_STYLE; }

    /** Themes: Dark (default) and Light are free; Modern, Classic and custom colours are Premium. */
    static boolean themeAllowed(Context c, String theme) {
        return theme == null || theme.equals("gboard_dark") || theme.equals("gboard_light") || isPremium(c);
    }

    /** Learning: these Learn Japanese sections are Premium (advanced and personalised practice). */
    static boolean learningAllowed(Context c, String section) { return isPremium(c); }

    /** ✨ grammar explanations and sentence checks on the keyboard (Smart mode). */
    static boolean grammarAllowed(Context c) { return isPremium(c); }

    /** May you add another flashcard? Free: up to {@link #FREE_CARD_LIMIT}. */
    static boolean mayAddCards(Context c, int current) { return current < FREE_CARD_LIMIT || isPremium(c); }

    /** Room left for new cards (Integer.MAX_VALUE with Premium). */
    static int cardRoom(Context c, int current) {
        return isPremium(c) ? Integer.MAX_VALUE : Math.max(0, FREE_CARD_LIMIT - current);
    }

    /**
     * Counts one floating-bubble translation. Returns false once the free daily allowance is used
     * (the count resets each day). Premium: always true.
     */
    static synchronized boolean useBubbleTranslation(Context c) {
        if (isPremium(c)) return true;
        SharedPreferences p = prefs(c);
        long day = StudyStore.today();
        int used = p.getLong("bubble_day", -1) == day ? p.getInt("bubble_used", 0) : 0;
        if (used >= FREE_BUBBLE_PER_DAY) return false;
        p.edit().putLong("bubble_day", day).putInt("bubble_used", used + 1).apply();
        return true;
    }

    // ----- Prices (from Google Play, never hard-coded) -----------------------------------------

    /** Whole-percent saving of the annual plan over 12 monthly payments, or -1 if not comparable. */
    static int annualSavingPercent(long monthlyMicros, String monthlyCurrency, long annualMicros, String annualCurrency) {
        if (monthlyMicros <= 0 || annualMicros <= 0 || monthlyCurrency == null
                || !monthlyCurrency.equals(annualCurrency)) return -1;
        double saving = 1.0 - (double) annualMicros / (12.0 * monthlyMicros);
        int pct = (int) Math.floor(saving * 100 + 1e-9);
        return pct > 0 ? pct : -1;
    }

    /** "≈ $1.67 / month" for the annual plan, in the phone's number format. */
    static String perMonth(long annualMicros, String currency, Locale locale) {
        try {
            java.text.NumberFormat f = java.text.NumberFormat.getCurrencyInstance(locale);
            f.setCurrency(java.util.Currency.getInstance(currency));
            return f.format(annualMicros / 12.0 / 1_000_000.0);
        } catch (Exception e) {
            return "";
        }
    }

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }
}
