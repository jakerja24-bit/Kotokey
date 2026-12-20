package com.kotokey.ime;

import android.accessibilityservice.AccessibilityService;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.google.mlkit.nl.translate.Translator;
import java.util.ArrayList;
import java.util.List;

/** Optional, local-only accessibility translator. No clipboard history is stored. */
public final class BubbleService extends AccessibilityService {
    private WindowManager wm;
    private TextView shortcut;
    private LinearLayout card;
    private TextView title, result, original;
    private Translator activeTranslator;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private int generation = 0;
    private boolean expanded = false;
    private String translated = "";
    private String lastCopy = "";
    private long lastCopyAt = 0;
    private final Runnable hide = this::hideCard;

    private int dp(float value) { return (int)(getResources().getDisplayMetrics().density * value + .5f); }
    private GradientDrawable background(int color, float radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color); drawable.setCornerRadius(dp(radius));
        return drawable;
    }
    private TextView label(String text, int size, int color) {
        TextView view = new TextView(this);
        view.setText(text); view.setTextSize(size); view.setTextColor(color);
        return view;
    }
    private WindowManager.LayoutParams overlay(int width, int height, int gravity, int x, int y) {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(width,height,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        params.gravity=gravity; params.x=x; params.y=y;
        return params;
    }
    @Override protected void onServiceConnected() {
        wm=(WindowManager)getSystemService(WINDOW_SERVICE);
        shortcut=label("文 ⇄",16,Color.WHITE);
        shortcut.setGravity(Gravity.CENTER);
        shortcut.setBackground(background(0xff286bd1,40));
        wm.addView(shortcut,overlay(dp(55),dp(55),Gravity.END|Gravity.CENTER_VERTICAL,dp(8),0));
        shortcut.setOnClickListener(v -> translateClipboardOrVisible());
    }
    private void translateClipboardOrVisible() {
        if(!disclosureAccepted()) return;
        String clip=clipboardText();
        if(!clip.isEmpty()) { showTranslation(clip); return; }
        AccessibilityNodeInfo root=getRootInActiveWindow();
        if(root==null) { showMessage("Nothing to translate", "Copy a message, then tap 文 ⇄."); return; }
        List<String> text=new ArrayList<>();
        collect(root,text,0); root.recycle();
        if(text.isEmpty()) { showMessage("Nothing to translate", "Copy a message, then tap 文 ⇄."); return; }
        StringBuilder content=new StringBuilder();
        for(String line:text) { if(content.length()+line.length()>2000) break; content.append(line).append('\n'); }
        showTranslation(content.toString());
    }
    /** Google Play: nothing on screen or in the clipboard is read until you've accepted the disclosure. */
    private boolean disclosureAccepted() {
        if(getSharedPreferences("appearance",MODE_PRIVATE).getBoolean("bubble_disclosure_accepted",false)) return true;
        showMessage("Open KotoKey first", "Read how the floating translator uses Accessibility in KotoKey → Translation → Floating translation bubble, then tap Agree.");
        return false;
    }
    private String clipboardText() {
        try {
            ClipboardManager clipboard=(ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);
            if(clipboard==null || !clipboard.hasPrimaryClip()) return "";
            ClipData data=clipboard.getPrimaryClip();
            if(data==null || data.getItemCount()==0) return "";
            CharSequence value=data.getItemAt(0).getText();
            if(value==null) return "";
            String text=value.toString().trim();
            return text.length()>2000 ? text.substring(0,2000) : text;
        } catch (SecurityException e) { return ""; }
    }
    private void collect(AccessibilityNodeInfo node,List<String> lines,int depth) {
        if(depth>16 || lines.size()>30) return;
        CharSequence value=node.getText();
        if(value!=null && !node.isPassword() && !node.isEditable()) {
            String text=value.toString().trim();
            if(!text.isEmpty() && !lines.contains(text)) lines.add(text);
        }
        for(int i=0;i<node.getChildCount();i++) {
            AccessibilityNodeInfo child=node.getChild(i);
            if(child!=null) { collect(child,lines,depth+1); child.recycle(); }
        }
    }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if(event==null || event.getEventType()!=AccessibilityEvent.TYPE_VIEW_CLICKED) return;
        if(!getSharedPreferences("appearance",MODE_PRIVATE).getBoolean("bubble_disclosure_accepted",false)) return;
        CharSequence description=event.getContentDescription();
        if(description==null && !event.getText().isEmpty()) description=event.getText().get(0);
        if(description==null) return;
        String action=description.toString().trim().toLowerCase(java.util.Locale.ROOT);
        // Only attempt auto-popup for explicit Copy actions. Android may restrict clipboard reads.
        if(!(action.equals("copy") || action.equals("copy text") || action.equals("コピー"))) return;
        handler.postDelayed(() -> {
            String text=clipboardText();
            long now=android.os.SystemClock.elapsedRealtime();
            if(!text.isEmpty() && (!text.equals(lastCopy) || now-lastCopyAt>2000)) {
                lastCopy=text; lastCopyAt=now; showTranslation(text);
            }
        },200);
    }
    private void ensureCard() {
        if(card!=null) return;
        card=new LinearLayout(this); card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18),dp(14),dp(18),dp(14));
        card.setBackground(background(0xff202b3c,22)); card.setElevation(dp(12));
        title=label("🌐 KotoKey",13,0xffa8c8ff); card.addView(title);
        result=label("",17,Color.WHITE); result.setPadding(0,dp(10),0,dp(9));
        card.addView(result);
        original=label("",13,0xffccd5e2); original.setPadding(0,0,0,dp(10));
        original.setVisibility(View.GONE); card.addView(original);
        LinearLayout actions=new LinearLayout(this); actions.setGravity(Gravity.END);
        TextView copy=label("Copy",14,0xffa8c8ff);
        TextView expand=label("Expand",14,0xffa8c8ff);
        TextView close=label("✕",17,Color.WHITE);
        for(TextView action:new TextView[]{copy,expand,close}) {
            action.setPadding(dp(12),dp(7),dp(12),dp(7)); actions.addView(action);
        }
        card.addView(actions);
        copy.setOnClickListener(v -> {
            if(translated.isEmpty()) return;
            ClipboardManager cb=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
            if(cb!=null) cb.setPrimaryClip(ClipData.newPlainText("KotoKey translation",translated));
            hideCard();
        });
        expand.setOnClickListener(v -> {
            expanded=!expanded; original.setVisibility(expanded?View.VISIBLE:View.GONE);
            expand.setText(expanded?"Collapse":"Expand"); scheduleHide();
        });
        close.setOnClickListener(v -> hideCard());
        card.setOnClickListener(v -> scheduleHide());
        // Gravity.TOP coordinates are within the app area; Android keeps status bar unobscured.
        wm.addView(card,overlay(getResources().getDisplayMetrics().widthPixels-dp(24),
                WindowManager.LayoutParams.WRAP_CONTENT,Gravity.TOP|Gravity.CENTER_HORIZONTAL,0,dp(10)));
        card.setAlpha(0f); card.setTranslationY(-dp(20));
        card.animate().alpha(1f).translationY(0).setDuration(220).start();
    }
    private void scheduleHide() { handler.removeCallbacks(hide); handler.postDelayed(hide,expanded?12000:5000); }
    private void hideCard() {
        handler.removeCallbacks(hide);
        if(card!=null && wm!=null) { wm.removeView(card); card=null; }
    }
    private void showMessage(String heading,String message) {
        ensureCard(); title.setText(heading); result.setText(message);
        original.setVisibility(View.GONE); translated=""; scheduleHide();
    }
    private void showTranslation(String text) {
        if(text.trim().isEmpty()) return;
        if(!Premium.useBubbleTranslation(this)) {
            showMessage("Daily limit reached", "The free plan includes " + Premium.FREE_BUBBLE_PER_DAY
                    + " floating translations a day. KotoKey Premium makes them unlimited (KotoKey → Premium). The keyboard's own translation bar is always free.");
            return;
        }
        int request=++generation;
        expanded=false;
        ensureCard();
        boolean japanese=text.matches("(?s).*[ぁ-ヿ㐀-鿿].*");
        title.setText("🌐 KotoKey  ·  " +(japanese?"日本語 → English":"English → 日本語"));
        result.setText("Translating offline…");
        original.setText("Original:\n"+text); original.setVisibility(View.GONE);
        translated=""; scheduleHide();
        if(!getSharedPreferences(TranslationModels.PREFS,MODE_PRIVATE)
                .getBoolean(TranslationModels.READY,false)) {
            result.setText("Open KotoKey settings and download the translation models first."); return;
        }
        if(activeTranslator!=null) { activeTranslator.close(); activeTranslator=null; }
        Translator translator=TranslationModels.create(!japanese);
        activeTranslator=translator;
        TranslationModels.translateMessage(this, translator, text, !japanese, (basic, value) -> {
            if(request!=generation || card==null) return;
            if(value==null) { result.setText("Translation unavailable. Check your downloaded models."); return; }
            translated=value; result.setText(value); scheduleHide();
        });
    }
    @Override public void onInterrupt() { hideCard(); }
    @Override public void onDestroy() {
        generation++; handler.removeCallbacksAndMessages(null); hideCard();
        if(activeTranslator!=null) activeTranslator.close();
        if(shortcut!=null && wm!=null) wm.removeView(shortcut);
        super.onDestroy();
    }
}
