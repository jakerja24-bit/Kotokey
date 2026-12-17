package com.kotokey.ime;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import java.util.Calendar;

/**
 * A daily nudge to keep your study streak: "3 cards due · 🔥 5-day streak". It is skipped on days
 * you already studied, and it's off until you switch it on in Settings → Learning.
 */
public final class StudyReminder extends BroadcastReceiver {
    static final String PREFS = "study_reminder";
    private static final String CHANNEL = "study_reminder";
    private static final int ID = 7101;

    static boolean enabled(Context c) { return prefs(c).getBoolean("on", false); }
    static int hour(Context c) { return prefs(c).getInt("hour", 19); }

    static void set(Context c, boolean on, int hour) {
        prefs(c).edit().putBoolean("on", on).putInt("hour", hour).apply();
        schedule(c);
    }

    /** (Re)arm the daily alarm from the saved setting. */
    static void schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = PendingIntent.getBroadcast(c, ID, new Intent(c, StudyReminder.class).setAction("com.kotokey.ime.REMIND"),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        am.cancel(pi);
        if (!enabled(c)) return;
        Calendar at = Calendar.getInstance();
        at.set(Calendar.HOUR_OF_DAY, hour(c));
        at.set(Calendar.MINUTE, 0);
        at.set(Calendar.SECOND, 0);
        if (at.getTimeInMillis() <= System.currentTimeMillis()) at.add(Calendar.DAY_OF_YEAR, 1);
        // Inexact: the phone batches it with other alarms, so no exact-alarm permission is needed.
        am.setInexactRepeating(AlarmManager.RTC_WAKEUP, at.getTimeInMillis(), AlarmManager.INTERVAL_DAY, pi);
    }

    @Override public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(action) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            schedule(context);
            WordWidget.updateAll(context);
            return;
        }
        if (!enabled(context)) return;
        StudyStore store = StudyStore.get(context);
        if (store.reviewsOn(StudyStore.today()) > 0) return;   // already studied today
        int due = store.due().size();
        int streak = store.streak();
        int recent = JapaneseEngine.recentWords(context, 7).size();
        String title = streak > 0 ? "🔥 Keep your " + streak + "-day streak" : "Time for a quick Japanese review";
        String text = due > 0 ? due + " card" + (due == 1 ? "" : "s") + " due · about " + Math.max(1, due / 4) + " min"
                : recent > 0 ? "Review " + recent + " words you typed this week"
                : "Learn a few new words today";
        notify(context, title, text);
        WordWidget.updateAll(context);
    }

    private static void notify(Context c, String title, String text) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (Build.VERSION.SDK_INT >= 33 && c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Study reminders", NotificationManager.IMPORTANCE_DEFAULT));
        Intent open = new Intent(c, LearnActivity.class).putExtra("page", "daily").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(c, ID, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_notify)
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
        nm.notify(ID, n);
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE); }
}
