package com.kotokey.ime;

import android.app.Service;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.RemoteException;
import android.os.SystemClock;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Runs the natural-translation model in KotoKey's separate ":llm" process. The keyboard sends a
 * prompt with a request id; only the newest request is worked on (older ones are dropped when
 * the user keeps typing). The model is unloaded after a quiet minute to give the memory back.
 */
public class LlmService extends Service {
    static final int MSG_GENERATE = 1;
    static final int MSG_RESULT = 2;
    static final long IDLE_UNLOAD_MS = 60_000;

    private static final class Request {
        final long id; final String prompt; final String path; final Messenger reply;
        Request(long id, String prompt, String path, Messenger reply) {
            this.id = id; this.prompt = prompt; this.path = path; this.reply = reply;
        }
    }

    private final AtomicReference<Request> pending = new AtomicReference<>();
    private HandlerThread worker;
    private Handler work;
    private Messenger messenger;
    private volatile long lastUse;

    private final Runnable idleCheck = new Runnable() {
        @Override public void run() {
            if (SystemClock.uptimeMillis() - lastUse >= IDLE_UNLOAD_MS) LocalLlm.close();
            else work.postDelayed(this, IDLE_UNLOAD_MS);
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        CrashLog.install(this);
        worker = new HandlerThread("kotokey-llm");
        worker.start();
        work = new Handler(worker.getLooper());
        messenger = new Messenger(new Handler(Looper.getMainLooper(), msg -> {
            if (msg.what != MSG_GENERATE) return false;
            Bundle b = msg.getData();
            pending.set(new Request(b.getLong("id"), b.getString("prompt"), b.getString("path"), msg.replyTo));
            work.post(this::runNext);
            return true;
        }));
    }

    private void runNext() {
        Request r = pending.getAndSet(null);
        if (r == null) return;
        Bundle out = new Bundle();
        out.putLong("id", r.id);
        long start = SystemClock.uptimeMillis();
        try {
            String backend = LocalLlm.load(r.path, getCacheDir().getAbsolutePath());
            if (pending.get() != null) return;        // a newer request arrived while loading
            out.putString("text", LocalLlm.generate(r.prompt));
            out.putString("backend", backend);
        } catch (Throwable t) {
            out.putString("error", t.getClass().getSimpleName() + ": " + t.getMessage());
        }
        out.putLong("ms", SystemClock.uptimeMillis() - start);
        lastUse = SystemClock.uptimeMillis();
        work.removeCallbacks(idleCheck);
        work.postDelayed(idleCheck, IDLE_UNLOAD_MS);
        if (r.reply == null) return;
        Message m = Message.obtain(null, MSG_RESULT);
        m.setData(out);
        try { r.reply.send(m); } catch (RemoteException ignored) {}
    }

    @Override public IBinder onBind(Intent intent) { return messenger.getBinder(); }

    @Override public void onDestroy() {
        work.post(LocalLlm::close);
        worker.quitSafely();
        super.onDestroy();
    }
}
