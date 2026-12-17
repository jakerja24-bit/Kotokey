package com.kotokey.ime;

import android.app.Activity;
import android.content.ClipboardManager;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.google.mlkit.nl.translate.Translator;

/** Explicitly user-initiated translation, with no network calls after model installation. */
public final class TranslateActivity extends Activity {
    private Translator translator;
    private TextView output;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout panel = new LinearLayout(this); panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(32,32,32,32); panel.setBackgroundColor(0xff182232);
        TextView heading = new TextView(this); heading.setText("KotoKey · Translate");
        heading.setTextColor(-1); heading.setTextSize(22); panel.addView(heading);
        output = new TextView(this); output.setTextColor(-1); output.setTextSize(19);
        output.setPadding(0,24,0,24); panel.addView(output);
        Button copy = new Button(this); copy.setText("Copy translation"); panel.addView(copy);
        copy.setOnClickListener(v -> {
            ClipboardManager cb=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
            if(cb!=null) cb.setPrimaryClip(ClipData.newPlainText("KotoKey translation",output.getText()));
        });
        Button close = new Button(this); close.setText("Close"); panel.addView(close);
        close.setOnClickListener(v -> finish());
        ScrollView scroll=new ScrollView(this); scroll.addView(panel); setContentView(scroll);
        String source = getIntent().getStringExtra(Intent.EXTRA_PROCESS_TEXT);
        if(source==null) source=getIntent().getStringExtra("source_text");
        if(source==null || source.trim().isEmpty()) { output.setText("No text was selected."); return; }
        if(source.length()>3000) source=source.substring(0,3000);
        boolean japanese=source.matches("(?s).*[ぁ-ヿ㐀-鿿].*");
        translator=TranslationModels.create(!japanese);
        if(!getSharedPreferences(TranslationModels.PREFS,MODE_PRIVATE).getBoolean(TranslationModels.READY,false)) {
            output.setText("Download both language models in KotoKey Setup first."); return;
        }
        output.setText("Translating locally…");
        TranslationModels.translateMessage(this, translator, source, !japanese, (basic, t) ->
                output.setText(t != null ? t : "Offline translation failed. Check your language models."));
    }
    @Override protected void onDestroy(){ if(translator!=null) translator.close(); super.onDestroy(); }
}
