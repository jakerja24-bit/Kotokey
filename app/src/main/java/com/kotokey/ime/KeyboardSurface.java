package com.kotokey.ime;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * Holds the key rows and turns a finger dragged across letter keys into a glide gesture.
 * Taps still go straight to the keys; only once the finger travels far enough from where it
 * landed does this layout take over the touch (the key then receives ACTION_CANCEL).
 */
final class KeyboardSurface extends LinearLayout {
    interface Listener {
        /** Whether a glide may begin from this touch-down point (a letter key, glide enabled…). */
        boolean glideStartAllowed(float x, float y);
        /** Re-checked while moving, e.g. false once a long-press accent popup is open. */
        boolean glideStillAllowed();
        float glideThreshold();
        void onGlide(List<float[]> path);
    }

    private Listener listener;
    private boolean tracking, gliding, showTrail = true;
    private float downX, downY;
    private final List<float[]> path = new ArrayList<>();
    private final Paint trailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path trail = new Path();

    KeyboardSurface(Context context) {
        super(context);
        setOrientation(VERTICAL);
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
        if (listener == null) return false;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                gliding = false;
                path.clear();
                downX = ev.getX(); downY = ev.getY();
                tracking = listener.glideStartAllowed(downX, downY);
                if (tracking) path.add(new float[] {downX, downY});
                return false;
            case MotionEvent.ACTION_POINTER_DOWN:
                // A second finger means fast two-thumb tapping, not a glide.
                tracking = false;
                return false;
            case MotionEvent.ACTION_MOVE:
                if (!tracking) return false;
                if (!listener.glideStillAllowed()) { tracking = false; return false; }
                addPoints(ev);
                if (Math.hypot(ev.getX() - downX, ev.getY() - downY) > listener.glideThreshold()) {
                    gliding = true;
                    rebuildTrail();
                    invalidate();
                    return true; // steal the touch from the key
                }
                return false;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                tracking = false;
                return false;
        }
        return false;
    }

    @Override public boolean onTouchEvent(MotionEvent ev) {
        if (!gliding) return false;
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_MOVE:
                addPoints(ev);
                rebuildTrail();
                invalidate();
                return true;
            case MotionEvent.ACTION_UP:
                addPoints(ev);
                List<float[]> finished = new ArrayList<>(path);
                reset();
                if (listener != null) listener.onGlide(finished);
                return true;
            case MotionEvent.ACTION_CANCEL:
                reset();
                return true;
        }
        return true;
    }

    private void addPoints(MotionEvent ev) {
        for (int h = 0; h < ev.getHistorySize(); h++)
            path.add(new float[] {ev.getHistoricalX(0, h), ev.getHistoricalY(0, h)});
        path.add(new float[] {ev.getX(), ev.getY()});
    }

    private void reset() {
        gliding = false; tracking = false;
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
