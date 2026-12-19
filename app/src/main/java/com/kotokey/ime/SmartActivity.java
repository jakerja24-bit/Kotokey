package com.kotokey.ime;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.WindowManager;

/**
 * An invisible screen that exists only so the on-device AI will answer.
 * Android lets Gemini Nano serve only the app in the foreground, and a keyboard never is,
 * so the keyboard opens this for a moment: it runs one request and closes itself.
 */
public final class SmartActivity extends Activity {
    /** One request; call {@code done} when it has answered (or failed). */
    interface Job { void run(Runnable done); }

    private static Job pending;
    /** Called after the screen closes (the keyboard uses it to show itself again). */
    static Runnable closedListener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean started, closed;

    static void start(Context c, Job job) {
        pending = job;
        Intent i = new Intent(c, SmartActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_NO_ANIMATION | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
        try {
            c.startActivity(i);
        } catch (RuntimeException e) {
            pending = null;
            job.run(() -> {});   // still try; the request reports its own error
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        // See-through and untouchable: you keep seeing (and touching) the app underneath.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE);
        getWindow().setDimAmount(0f);
    }

    @Override protected void onResume() {
        super.onResume();
        if (started) return;
        started = true;
        Job job = pending;
        pending = null;
        if (job == null) { close(); return; }
        handler.postDelayed(this::close, 35000);   // never linger if the model hangs
        try {
            job.run(() -> handler.post(this::close));
        } catch (RuntimeException e) {
            close();
        }
    }

    private void close() {
        if (closed) return;
        closed = true;
        handler.removeCallbacksAndMessages(null);
        finish();
        overridePendingTransition(0, 0);
        Runnable after = closedListener;
        if (after != null) new Handler(Looper.getMainLooper()).post(after);
    }
}
