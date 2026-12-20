package com.kotokey.ime;

import org.json.JSONObject;

import java.util.List;

/**
 * What KotoKey knows about your Premium subscription, decided only from Google Play's answer.
 * Pure logic (no Android or billing classes) so every case can be unit-tested.
 *
 * Google Play's purchase list already reflects the subscription's state:
 * <ul>
 *   <li>active, cancelled-but-paid-up, or in a <b>grace period</b> after a failed payment:
 *       listed as PURCHASED → Premium;</li>
 *   <li><b>pending</b> payment (cash, some cards): listed as PENDING → no Premium yet;</li>
 *   <li><b>account hold</b> or paused: listed as suspended (KotoKey asks for these) → no Premium,
 *       and the app says to fix the payment in Google Play;</li>
 *   <li><b>expired</b>, <b>refunded</b> or revoked: not listed → no Premium.</li>
 * </ul>
 * Premium is only granted for a purchase whose Google Play signature checks out.
 */
final class Entitlement {
    enum State { NONE, PENDING, ON_HOLD, ACTIVE }

    /** Without a successful check, a cached Premium state lasts this long (airplane mode, travel). */
    static final long OFFLINE_GRACE_MS = 7L * 24 * 60 * 60 * 1000;
    /** Check Google Play again after this long, when the app or keyboard starts. */
    static final long RECHECK_MS = 12L * 60 * 60 * 1000;

    final State state;
    final String plan;            // "monthly", "annual" or "" (from the purchase, when Play says)
    final boolean autoRenewing;   // false: cancelled, Premium runs to the end of the paid period
    final long checkedAt;         // when Google Play last answered (wall clock, ms)
    final String tokenHash;       // hash of the purchase token, to tell purchases apart (never the token)

    Entitlement(State state, String plan, boolean autoRenewing, long checkedAt, String tokenHash) {
        this.state = state;
        this.plan = plan == null ? "" : plan;
        this.autoRenewing = autoRenewing;
        this.checkedAt = checkedAt;
        this.tokenHash = tokenHash == null ? "" : tokenHash;
    }

    static final Entitlement NONE = new Entitlement(State.NONE, "", false, 0, "");

    /** One purchase from Google Play, reduced to what the decision needs. */
    static final class PlayPurchase {
        final List<String> products;
        final boolean purchased, pending, suspended, autoRenewing, signatureValid;
        final String tokenHash;

        PlayPurchase(List<String> products, boolean purchased, boolean pending, boolean suspended, boolean autoRenewing,
                     boolean signatureValid, String tokenHash) {
            this.products = products;
            this.purchased = purchased;
            this.pending = pending;
            this.suspended = suspended;
            this.autoRenewing = autoRenewing;
            this.signatureValid = signatureValid;
            this.tokenHash = tokenHash;
        }
    }

    /** The state after Google Play answered with this list of subscriptions. */
    static Entitlement fromPlay(List<PlayPurchase> purchases, long now) {
        boolean pending = false, onHold = false;
        for (PlayPurchase p : purchases) {
            if (p.products == null || !p.products.contains(Premium.PRODUCT_ID)) continue;
            if (p.purchased && p.signatureValid && p.suspended) onHold = true;
            else if (p.purchased && p.signatureValid) return new Entitlement(State.ACTIVE, "", p.autoRenewing, now, p.tokenHash);
            else if (p.pending) pending = true;
        }
        State s = onHold ? State.ON_HOLD : pending ? State.PENDING : State.NONE;
        return new Entitlement(s, "", false, now, "");
    }

    /**
     * Premium right now? Only an ACTIVE state that Google Play confirmed within
     * {@link #OFFLINE_GRACE_MS}. A clock set back before the last check counts as unconfirmed.
     */
    boolean premiumAt(long now) {
        if (state != State.ACTIVE) return false;
        if (now < checkedAt - 60_000) return false;
        return now - checkedAt <= OFFLINE_GRACE_MS;
    }

    boolean staleAt(long now) { return now - checkedAt > RECHECK_MS || now < checkedAt; }

    Entitlement withPlan(String newPlan) { return new Entitlement(state, newPlan, autoRenewing, checkedAt, tokenHash); }

    String serialize() {
        try {
            return new JSONObject().put("s", state.name()).put("p", plan).put("r", autoRenewing)
                    .put("t", checkedAt).put("h", tokenHash).toString();
        } catch (Exception e) {
            return "";
        }
    }

    static Entitlement parse(String json) {
        try {
            JSONObject o = new JSONObject(json);
            return new Entitlement(State.valueOf(o.getString("s")), o.optString("p"), o.optBoolean("r"),
                    o.getLong("t"), o.optString("h"));
        } catch (Exception e) {
            return NONE;
        }
    }
}
