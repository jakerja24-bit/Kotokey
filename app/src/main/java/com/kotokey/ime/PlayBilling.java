package com.kotokey.ime;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.android.billingclient.api.AcknowledgePurchaseParams;
import com.android.billingclient.api.BillingClient;
import com.android.billingclient.api.BillingClientStateListener;
import com.android.billingclient.api.BillingFlowParams;
import com.android.billingclient.api.BillingResult;
import com.android.billingclient.api.PendingPurchasesParams;
import com.android.billingclient.api.ProductDetails;
import com.android.billingclient.api.Purchase;
import com.android.billingclient.api.QueryProductDetailsParams;
import com.android.billingclient.api.QueryPurchasesParams;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Google Play Billing for KotoKey Premium (one subscription, {@link Premium#PRODUCT_ID}, with
 * the "monthly" and "annual" base plans). Prices come from Google Play in your currency.
 *
 * Only product IDs and purchase tokens go to Google Play. The keyboard never calls this class
 * with anything you typed; it only asks for a refresh of the cached Premium state.
 */
final class PlayBilling {

    /** One base plan, with Google Play's localized price. */
    static final class Plan {
        final String basePlanId, offerToken, formattedPrice, currency, billingPeriod;
        final long priceMicros;

        Plan(String basePlanId, String offerToken, String formattedPrice, long priceMicros, String currency, String billingPeriod) {
            this.basePlanId = basePlanId;
            this.offerToken = offerToken;
            this.formattedPrice = formattedPrice;
            this.priceMicros = priceMicros;
            this.currency = currency;
            this.billingPeriod = billingPeriod;
        }
    }

    interface PlansListener { void onPlans(List<Plan> plans, String error); }
    interface StateListener { void onState(Entitlement entitlement, String error); }

    @android.annotation.SuppressLint("StaticFieldLeak")   // holds only the application context
    private static PlayBilling instance;

    private final Context app;
    private final BillingClient client;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Runnable> waiting = new ArrayList<>();
    private final List<java.util.function.Consumer<String>> waitingFailed = new ArrayList<>();
    private boolean connecting;
    private ProductDetails details;
    private StateListener purchaseListener;

    static synchronized PlayBilling get(Context c) {
        if (instance == null) instance = new PlayBilling(c.getApplicationContext());
        return instance;
    }

    private PlayBilling(Context app) {
        this.app = app;
        client = BillingClient.newBuilder(app)
                .setListener((result, purchases) -> {
                    if (result.getResponseCode() == BillingClient.BillingResponseCode.OK && purchases != null) {
                        handle(purchases, purchaseListener);
                    } else if (purchaseListener != null) {
                        StateListener l = purchaseListener;
                        String error = result.getResponseCode() == BillingClient.BillingResponseCode.USER_CANCELED
                                ? null : describe(result);
                        main.post(() -> l.onState(EntitlementStore.load(app), error));
                    }
                })
                .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
                .build();
    }

    /** Runs {@code then} once connected to Google Play, or {@code failed} with the reason. */
    private void connected(Runnable then, java.util.function.Consumer<String> failed) {
        if (client.isReady()) { then.run(); return; }
        synchronized (waiting) {
            waiting.add(then);
            waitingFailed.add(failed);
            if (connecting) return;
            connecting = true;
        }
        client.startConnection(new BillingClientStateListener() {
            @Override public void onBillingSetupFinished(BillingResult result) {
                List<Runnable> run;
                List<java.util.function.Consumer<String>> fail;
                synchronized (waiting) {
                    connecting = false;
                    run = new ArrayList<>(waiting); waiting.clear();
                    fail = new ArrayList<>(waitingFailed); waitingFailed.clear();
                }
                if (result.getResponseCode() == BillingClient.BillingResponseCode.OK) for (Runnable r : run) r.run();
                else { String e = describe(result); for (java.util.function.Consumer<String> f : fail) f.accept(e); }
            }
            @Override public void onBillingServiceDisconnected() {
                synchronized (waiting) { connecting = false; }
            }
        });
    }

    // ----- Prices -----------------------------------------------------------------------------

    void loadPlans(PlansListener listener) {
        connected(() -> {
            QueryProductDetailsParams params = QueryProductDetailsParams.newBuilder()
                    .setProductList(Collections.singletonList(QueryProductDetailsParams.Product.newBuilder()
                            .setProductId(Premium.PRODUCT_ID)
                            .setProductType(BillingClient.ProductType.SUBS).build()))
                    .build();
            client.queryProductDetailsAsync(params, (result, found) -> {
                List<Plan> plans = new ArrayList<>();
                String error = null;
                if (result.getResponseCode() != BillingClient.BillingResponseCode.OK) error = describe(result);
                else {
                    List<ProductDetails> list = found.getProductDetailsList();
                    details = list == null || list.isEmpty() ? null : list.get(0);
                    if (details == null || details.getSubscriptionOfferDetails() == null) error = "KotoKey Premium isn't available on Google Play yet.";
                    else for (ProductDetails.SubscriptionOfferDetails o : details.getSubscriptionOfferDetails()) {
                        // Base plans only: no free trials or other offers.
                        if (o.getOfferId() != null) continue;
                        if (!o.getBasePlanId().equals(Premium.MONTHLY) && !o.getBasePlanId().equals(Premium.ANNUAL)) continue;
                        List<ProductDetails.PricingPhase> phases = o.getPricingPhases().getPricingPhaseList();
                        if (phases.isEmpty()) continue;
                        ProductDetails.PricingPhase p = phases.get(phases.size() - 1);
                        plans.add(new Plan(o.getBasePlanId(), o.getOfferToken(), p.getFormattedPrice(),
                                p.getPriceAmountMicros(), p.getPriceCurrencyCode(), p.getBillingPeriod()));
                    }
                }
                String e = error;
                main.post(() -> listener.onPlans(plans, e));
            });
        }, e -> main.post(() -> listener.onPlans(Collections.emptyList(), e)));
    }

    // ----- Buying -----------------------------------------------------------------------------

    /** Opens Google Play's purchase sheet. The result arrives in {@code listener}. */
    String buy(Activity activity, Plan plan, StateListener listener) {
        if (details == null) return "Prices haven't loaded yet.";
        purchaseListener = listener;
        BillingFlowParams params = BillingFlowParams.newBuilder()
                .setProductDetailsParamsList(Collections.singletonList(BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(details).setOfferToken(plan.offerToken).build()))
                .build();
        BillingResult r = client.launchBillingFlow(activity, params);
        return r.getResponseCode() == BillingClient.BillingResponseCode.OK ? null : describe(r);
    }

    // ----- Checking (restore, start-up, background) ------------------------------------------

    /** Asks Google Play for your subscriptions and updates the cached state. */
    void refresh(StateListener listener) {
        connected(() -> client.queryPurchasesAsync(
                QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.SUBS)
                        // Also list subscriptions on account hold or paused, to say why Premium is off.
                        .includeSuspendedSubscriptions(true).build(),
                (result, purchases) -> {
                    if (result.getResponseCode() == BillingClient.BillingResponseCode.OK) handle(purchases, listener);
                    else if (listener != null) {
                        // Couldn't ask (offline, Play Store busy): keep the cached state.
                        String e = describe(result);
                        main.post(() -> listener.onState(EntitlementStore.load(app), e));
                    }
                }),
                e -> { if (listener != null) main.post(() -> listener.onState(EntitlementStore.load(app), e)); });
    }

    /** Refresh in the background if the cached state is old. Safe to call often. */
    static void refreshIfStale(Context c) {
        if (!BuildConfig.PREMIUM_GATED) return;
        if (!EntitlementStore.load(c).staleAt(System.currentTimeMillis())) return;
        try { get(c).refresh(null); } catch (Throwable t) { CrashLog.event(c, "billing", t.getClass().getSimpleName()); }
    }

    private void handle(List<Purchase> purchases, StateListener listener) {
        List<Entitlement.PlayPurchase> found = new ArrayList<>();
        String plan = "";
        for (Purchase p : purchases) {
            boolean purchased = p.getPurchaseState() == Purchase.PurchaseState.PURCHASED;
            boolean valid = PurchaseSecurity.verify(BuildConfig.PLAY_LICENSE_KEY, p.getOriginalJson(), p.getSignature());
            if (purchased && !valid) CrashLog.event(app, "billing", "a purchase failed the signature check");
            List<String> ids = new ArrayList<>();
            boolean renewing = false;
            for (Purchase.Product product : p.getProductsList()) {
                ids.add(product.getProductId());
                if (Premium.PRODUCT_ID.equals(product.getProductId()) && Boolean.TRUE.equals(product.isAutoRenewing())) renewing = true;
            }
            found.add(new Entitlement.PlayPurchase(ids, purchased,
                    p.getPurchaseState() == Purchase.PurchaseState.PENDING, p.isSuspended(), renewing, valid,
                    PurchaseSecurity.hash(p.getPurchaseToken())));
            // Google Play refunds purchases that aren't acknowledged within 3 days.
            if (purchased && valid && !p.isAcknowledged()) acknowledge(p);
            if (purchased && valid && !p.isSuspended()) plan = planOf(p.getOriginalJson());
        }
        Entitlement e = Entitlement.fromPlay(found, System.currentTimeMillis()).withPlan(plan);
        EntitlementStore.save(app, e);
        String error = BuildConfig.PLAY_LICENSE_KEY.isEmpty() && !purchases.isEmpty()
                ? "This build has no Google Play licence key, so purchases can't be checked." : null;
        if (listener != null) main.post(() -> listener.onState(e, error));
    }

    private void acknowledge(Purchase p) {
        client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(p.getPurchaseToken()).build(),
                r -> { if (r.getResponseCode() != BillingClient.BillingResponseCode.OK)
                    CrashLog.event(app, "billing", "acknowledge failed: " + describe(r)); });
    }

    /** The base plan, when the purchase says (newer Play Store versions don't). */
    private static String planOf(String json) {
        if (json == null) return "";
        if (json.contains("\"" + Premium.ANNUAL + "\"")) return Premium.ANNUAL;
        if (json.contains("\"" + Premium.MONTHLY + "\"")) return Premium.MONTHLY;
        return "";
    }

    static String describe(BillingResult r) {
        switch (r.getResponseCode()) {
            case BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE:
            case BillingClient.BillingResponseCode.SERVICE_DISCONNECTED:
            case BillingClient.BillingResponseCode.NETWORK_ERROR:
                return "Can't reach Google Play. Check your connection and try again.";
            case BillingClient.BillingResponseCode.BILLING_UNAVAILABLE:
                return "Google Play billing isn't available on this phone or account.";
            case BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED:
                return "You already have KotoKey Premium. Tap Restore purchases.";
            case BillingClient.BillingResponseCode.ITEM_UNAVAILABLE:
                return "KotoKey Premium isn't available on Google Play yet.";
            case BillingClient.BillingResponseCode.DEVELOPER_ERROR:
                return "Google Play rejected the request (is this the Play Store version of KotoKey?).";
            default:
                return "Google Play error " + r.getResponseCode() + (r.getDebugMessage().isEmpty() ? "" : ": " + r.getDebugMessage());
        }
    }
}
