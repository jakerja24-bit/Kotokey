package com.kotokey.ime;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import org.junit.Test;

/** KotoKey Premium decisions: subscription states, offline cache, signatures and prices. */
public class PremiumTest {
    private static final long NOW = 1_800_000_000_000L;
    private static final long DAY = 24L * 60 * 60 * 1000;

    private static Entitlement.PlayPurchase sub(boolean purchased, boolean pending, boolean renewing, boolean valid) {
        return new Entitlement.PlayPurchase(Collections.singletonList(Premium.PRODUCT_ID), purchased, pending, false, renewing, valid, "h");
    }

    @Test public void activeAndGracePeriodGivePremium() {
        // Active, or in a grace period after a failed payment: Google Play lists it as PURCHASED.
        Entitlement e = Entitlement.fromPlay(Collections.singletonList(sub(true, false, true, true)), NOW);
        assertEquals(Entitlement.State.ACTIVE, e.state);
        assertTrue(e.premiumAt(NOW));
        assertTrue(e.autoRenewing);
    }

    @Test public void cancelledButPaidUpKeepsPremiumUntilPlayDropsIt() {
        Entitlement e = Entitlement.fromPlay(Collections.singletonList(sub(true, false, false, true)), NOW);
        assertTrue(e.premiumAt(NOW));
        assertFalse(e.autoRenewing);
    }

    @Test public void expiredRefundedOrOnHoldMeansFree() {
        // Expired, refunded, revoked, account hold, paused: Google Play no longer lists it.
        Entitlement e = Entitlement.fromPlay(new ArrayList<>(), NOW);
        assertEquals(Entitlement.State.NONE, e.state);
        assertFalse(e.premiumAt(NOW));
    }

    @Test public void accountHoldOrPausedIsNotPremium() {
        Entitlement.PlayPurchase held = new Entitlement.PlayPurchase(Collections.singletonList(Premium.PRODUCT_ID),
                true, false, true, true, true, "h");
        Entitlement e = Entitlement.fromPlay(Collections.singletonList(held), NOW);
        assertEquals(Entitlement.State.ON_HOLD, e.state);
        assertFalse(e.premiumAt(NOW));
    }

    @Test public void pendingPaymentIsNotPremiumYet() {
        Entitlement e = Entitlement.fromPlay(Collections.singletonList(sub(false, true, true, true)), NOW);
        assertEquals(Entitlement.State.PENDING, e.state);
        assertFalse(e.premiumAt(NOW));
    }

    @Test public void badSignatureOrOtherProductIsNotPremium() {
        assertFalse(Entitlement.fromPlay(Collections.singletonList(sub(true, false, true, false)), NOW).premiumAt(NOW));
        Entitlement.PlayPurchase other = new Entitlement.PlayPurchase(Collections.singletonList("something_else"), true, false, false, true, true, "h");
        assertFalse(Entitlement.fromPlay(Collections.singletonList(other), NOW).premiumAt(NOW));
        // A valid one among them wins.
        assertTrue(Entitlement.fromPlay(Arrays.asList(other, sub(true, false, true, true)), NOW).premiumAt(NOW));
    }

    @Test public void offlineCacheLastsAWeekAndResistsClockRollback() {
        Entitlement e = Entitlement.fromPlay(Collections.singletonList(sub(true, false, true, true)), NOW);
        assertTrue(e.premiumAt(NOW + 6 * DAY));        // airplane mode for 6 days: still Premium
        assertFalse(e.premiumAt(NOW + 8 * DAY));       // no check for over a week: free until Play answers
        assertFalse(e.premiumAt(NOW - 2 * DAY));       // clock set back before the last check
        assertFalse(e.staleAt(NOW + 60_000));
        assertTrue(e.staleAt(NOW + DAY));              // re-checked at most twice a day
    }

    @Test public void cacheRecordRoundTripsAndRejectsGarbage() {
        Entitlement e = new Entitlement(Entitlement.State.ACTIVE, "annual", false, NOW, "abc");
        Entitlement back = Entitlement.parse(e.serialize());
        assertEquals(Entitlement.State.ACTIVE, back.state);
        assertEquals("annual", back.plan);
        assertFalse(back.autoRenewing);
        assertEquals(NOW, back.checkedAt);
        assertEquals(Entitlement.State.NONE, Entitlement.parse("{not json").state);
        assertEquals(Entitlement.State.NONE, Entitlement.parse("{\"s\":\"HACKED\",\"t\":1}").state);
    }

    @Test public void googlePlaySignaturesAreChecked() throws Exception {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair play = g.generateKeyPair(), other = g.generateKeyPair();
        String key = Base64.getEncoder().encodeToString(play.getPublic().getEncoded());
        String json = "{\"productId\":\"kotokey_premium\",\"purchaseState\":0}";
        String good = sign(play, json), forged = sign(other, json);
        assertTrue(PurchaseSecurity.verify(key, json, good));
        assertFalse(PurchaseSecurity.verify(key, json, forged));
        assertFalse(PurchaseSecurity.verify(key, json.replace("0}", "1}"), good));   // edited purchase
        assertFalse(PurchaseSecurity.verify("", json, good));                         // no licence key in the build
        assertFalse(PurchaseSecurity.verify(key, json, ""));
        assertFalse(PurchaseSecurity.verify("not base64!", json, good));
    }

    private static String sign(KeyPair k, String data) throws Exception {
        Signature s = Signature.getInstance("SHA1withRSA");
        s.initSign(k.getPrivate());
        s.update(data.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(s.sign());
    }

    @Test public void annualSavingIsWorkedOutFromPlayPrices() {
        assertEquals(44, Premium.annualSavingPercent(2_990_000, "USD", 19_990_000, "USD"));    // $2.99 vs $19.99
        assertEquals(44, Premium.annualSavingPercent(450_000_000, "JPY", 3_000_000_000L, "JPY"));
        assertEquals(-1, Premium.annualSavingPercent(2_990_000, "USD", 19_990_000, "EUR"));   // different currencies
        assertEquals(-1, Premium.annualSavingPercent(1_000_000, "USD", 12_000_000, "USD"));   // no saving
        assertEquals(-1, Premium.annualSavingPercent(0, "USD", 19_990_000, "USD"));
        assertEquals("$1.67", Premium.perMonth(19_990_000, "USD", Locale.US));
    }

    @Test public void tokenHashIsShortAndOneWay() {
        String h = PurchaseSecurity.hash("purchase-token-123");
        assertEquals(16, h.length());
        assertFalse(h.contains("token"));
        assertEquals(h, PurchaseSecurity.hash("purchase-token-123"));
    }

    @Test public void freePlanRules() {
        List<String> premiumStyles = Arrays.asList("masculine", "casual", "polite", "formal", "romantic");
        for (String s : JapaneseStyle.KEYS) assertTrue(s, s.equals(Premium.FREE_STYLE) || premiumStyles.contains(s));
        assertEquals("neutral", Premium.FREE_STYLE);
    }
}
