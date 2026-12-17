package com.kotokey.ime;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

import java.util.ArrayList;
import java.util.List;

/** Home-screen widget: a word of the day, cards due and your streak. Tap to study. */
public final class WordWidget extends AppWidgetProvider {

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        for (int id : ids) manager.updateAppWidget(id, views(context));
    }

    static void updateAll(Context c) {
        try {
            AppWidgetManager m = AppWidgetManager.getInstance(c);
            int[] ids = m.getAppWidgetIds(new ComponentName(c, WordWidget.class));
            if (ids != null && ids.length > 0) m.updateAppWidget(ids, views(c));
        } catch (RuntimeException ignored) {}
    }

    /** Today's word: one of your cards, a word you typed, or a starter phrase; same all day. */
    static String[] wordOfTheDay(Context c) {
        List<String[]> pool = new ArrayList<>();
        for (Srs.Card card : StudyStore.get(c).all())
            if ("word".equals(card.kind)) pool.add(new String[] {card.front, card.reading, card.meaning});
        if (pool.size() < 5)
            for (JapaneseEngine.SeenWord w : JapaneseEngine.seenWords(c)) pool.add(new String[] {w.surface, w.reading, w.gloss});
        if (pool.size() < 5)
            for (String[] l : JapaneseLearning.LESSONS) pool.add(new String[] {l[1], l[2], l[0]});
        long day = StudyStore.today();
        int i = (int) ((day * 2654435761L) % pool.size());
        return pool.get(Math.abs(i));
    }

    static RemoteViews views(Context c) {
        RemoteViews v = new RemoteViews(c.getPackageName(), R.layout.widget_word);
        String[] w = wordOfTheDay(c);
        v.setTextViewText(R.id.widget_word, w[0]);
        v.setTextViewText(R.id.widget_reading, w[1].equals(w[0]) ? "" : w[1]);
        v.setTextViewText(R.id.widget_meaning, w[2]);
        StudyStore store = StudyStore.get(c);
        int due = store.due().size();
        int streak = store.streak();
        v.setTextViewText(R.id.widget_status, (due > 0 ? due + " due" : "All caught up ✓") + (streak > 0 ? "  ·  🔥 " + streak : ""));
        Intent open = new Intent(c, LearnActivity.class).putExtra("page", due > 0 ? "review" : "daily")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        v.setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(c, 7102, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        return v;
    }
}
