package com.kotokey.ime;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Build;
import android.util.SparseArray;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * Holds the key rows and owns all touch handling for them, Gboard style:
 * - every touch goes to the key the listener picks (nearest key, personal calibration, gaps and
 *   edges included), not just the view under the finger;
 * - several fingers at once (fast two-thumb typing): a new finger landing commits the previous
 *   letter, so letters come out in the order they were pressed;
 * - a finger dragged across letters becomes a glide gesture.
 * Keys receive simple single-finger events with screen (raw) coordinates.
 */
final class KeyboardSurface extends LinearLayout {
    interface Listener {
        /** False while something else (the emoji panel) needs ordinary touch handling. */
        boolean centralTouch();
        /** The key this touch belongs to, or null. x/y are in this view's coordinates. */
        KotoKeyboardService.KeyView keyAt(float x, float y);
        /** Called before a key is released, with where it was first touched. */
        void onKeyTouchPoint(KotoKeyboardService.KeyView key, float x, float y);
        /** Whether this key is waiting on a long-press popup (then it must not be rolled over). */
        boolean isHolding(KotoKeyboardService.KeyView key);
        boolean glideStartAllowed(KotoKeyboardService.KeyView key);
        boolean glideStillAllowed();
        float glideThreshold();
        void onGlide(List<float[]> path);
    }

    private static final class Finger {
        KotoKeyboardService.KeyView key;
        float downX, downY, rawX, rawY;
        long downTime;
        boolean done;
    }

    private Listener listener;
    private final SparseArray<Finger> fingers = new SparseArray<>();
    private boolean glideTracking, gliding, showTrail = true;
    private int glidePointer = -1;
    private final List<float[]> path = new ArrayList<>();
    private final Paint trailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path trail = new Path();

    KeyboardSurface(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setMotionEventSplittingEnabled(false);
        trailPaint.setStyle(Paint.Style.STROKE);
        trailPaint.setStrokeCap(Paint.Cap.ROUND);
        trailPaint.setStrokeJoin(Paint.Join.ROUND);
        trailPaint.setStrokeWidth(getResources().getDisplayMetrics().density * 4.5f);
        trailPaint.setColor(0xd08ab4f8);
    }

    void setListener(Listener listener) { this.listener = listener; }
    void setShowTrail(boolean show) { showTrail = show; }
    void setTrailColor(int color) { trailPaint.setColor(color); }

    @Override public boolean onInterceptTouchEvent(MotionEvent ev) {
        return listener != null && listener.centralTouch();
    }

    @Override public boolean onTouchEvent(MotionEvent ev) {
        if (listener == null || !listener.centralTouch()) return false;
        int action = ev.getActionMasked();
        int index = ev.getActionIndex();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                if (gliding) return true; // extra fingers are ignored mid-glide
                int id = ev.getPointerId(index);
                float x = ev.getX(index), y = ev.getY(index);
                // Rollover: a new finger finishes letters still held by other fingers.
                for (int i = 0; i < fingers.size(); i++) {
                    Finger other = fingers.valueAt(i);
                    if (other.done || !other.key.isCharacter() || listener.isHolding(other.key)) continue;
                    release(other);
                }
                KotoKeyboardService.KeyView key = listener.keyAt(x, y);
                if (key == null) return true;
                Finger f = new Finger();
                f.key = key; f.downX = x; f.downY = y;
                f.rawX = rawX(ev, index); f.rawY = rawY(ev, index);
                f.downTime = ev.getEventTime();
                fingers.put(id, f);
                if (activeCount() == 1 && listener.glideStartAllowed(key)) {
                    glideTracking = true;
                    glidePointer = id;
                    path.clear();
                    path.add(new float[] {x, y});
                } else glideTracking = false;
                send(f, MotionEvent.ACTION_DOWN);
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                for (int p = 0; p < ev.getPointerCount(); p++) {
                    int id = ev.getPointerId(p);
                    if (gliding && id == glidePointer) {
                        addPoints(ev, p);
                        rebuildTrail();
                        invalidate();
                        continue;
                    }
                    Finger f = fingers.get(id);
                    if (f == null || f.done) continue;
                    f.rawX = rawX(ev, p); f.rawY = rawY(ev, p);
                    if (glideTracking && id == glidePointer) {
                        if (!listener.glideStillAllowed() || activeCount() > 1) glideTracking = false;
                        else {
                            addPoints(ev, p);
                            if (Math.hypot(ev.getX(p) - f.downX, ev.getY(p) - f.downY) > listener.glideThreshold()) {
                                gliding = true;
                                send(f, MotionEvent.ACTION_CANCEL);
                                f.done = true;
                                rebuildTrail();
                                invalidate();
                                continue;
                            }
                        }
                    }
                    send(f, MotionEvent.ACTION_MOVE);
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                int id = ev.getPointerId(index);
                if (gliding && id == glidePointer) {
                    addPoints(ev, index);
                    List<float[]> finished = new ArrayList<>(path);
                    resetGlide();
                    fingers.remove(id);
                    listener.onGlide(finished);
                    return true;
                }
                Finger f = fingers.get(id);
                fingers.remove(id);
                if (id == glidePointer) glideTracking = false;
                if (f == null || f.done) return true;
                f.rawX = rawX(ev, index); f.rawY = rawY(ev, index);
                release(f);
                return true;
            }
            case MotionEvent.ACTION_CANCEL: {
                for (int i = 0; i < fingers.size(); i++) {
                    Finger f = fingers.valueAt(i);
                    if (!f.done) send(f, MotionEvent.ACTION_CANCEL);
                }
                fingers.clear();
                resetGlide();
                return true;
            }
        }
        return true;
    }

    private void release(Finger f) {
        listener.onKeyTouchPoint(f.key, f.downX, f.downY);
        send(f, MotionEvent.ACTION_UP);
        f.done = true;
    }

    private int activeCount() {
        int n = 0;
        for (int i = 0; i < fingers.size(); i++) if (!fingers.valueAt(i).done) n++;
        return n;
    }

    private void send(Finger f, int action) {
        View.OnTouchListener handler = f.key.handler;
        if (handler == null) return;
        MotionEvent e = MotionEvent.obtain(f.downTime, android.os.SystemClock.uptimeMillis(), action, f.rawX, f.rawY, 0);
        try { handler.onTouch(f.key, e); } finally { e.recycle(); }
    }

    private static float rawX(MotionEvent ev, int index) {
        if (Build.VERSION.SDK_INT >= 29) return ev.getRawX(index);
        return ev.getRawX() + (ev.getX(index) - ev.getX(0));
    }

    private static float rawY(MotionEvent ev, int index) {
        if (Build.VERSION.SDK_INT >= 29) return ev.getRawY(index);
        return ev.getRawY() + (ev.getY(index) - ev.getY(0));
    }

    private void addPoints(MotionEvent ev, int p) {
        for (int h = 0; h < ev.getHistorySize(); h++)
            path.add(new float[] {ev.getHistoricalX(p, h), ev.getHistoricalY(p, h)});
        path.add(new float[] {ev.getX(p), ev.getY(p)});
    }

    private void resetGlide() {
        gliding = false; glideTracking = false; glidePointer = -1;
        path.clear(); trail.reset();
        invalidate();
    }

    private void rebuildTrail() {
        trail.reset();
        if (path.isEmpty()) return;
        // Only the most recent stretch, so the trail fades out behind the finger like Gboard's.
        int start = Math.max(0, path.size() - 60);
        trail.moveTo(path.get(start)[0], path.get(start)[1]);
        for (int i = start + 1; i < path.size(); i++) trail.lineTo(path.get(i)[0], path.get(i)[1]);
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        if (gliding && showTrail) canvas.drawPath(trail, trailPaint);
    }
}
