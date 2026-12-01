package dev.uwbsearch.uwbtest;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/**
 * Material 3 Expressive slider, drawn by hand: a thick rounded track split by a tall bar handle,
 * with a gap on both sides of the handle and a small stop dot at the end. While dragging, the
 * handle slims down; the value ticks with light haptics every 10%.
 */
final class ExpressiveSlider extends View {

    interface OnChange {
        /** value 0..100; done = finger lifted (or a tap finished animating). */
        void onChange(int value, boolean done);
    }

    private final Paint active = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint inactive = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint handle = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stop = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();

    private final float trackH, handleW, handleWPressed, gap, outer, inner, dot;
    private float shown;      // displayed fraction 0..1 (animates)
    private int value;        // 0..100
    private float handleWNow; // animates between handleW and handleWPressed
    private boolean dragging;
    private OnChange onChange;
    private ValueAnimator anim;

    ExpressiveSlider(Context c, int accent, int track) {
        super(c);
        trackH = Ui.dp(c, 16);
        handleW = Ui.dp(c, 4);
        handleWPressed = Ui.dp(c, 2);
        gap = Ui.dp(c, 6);
        outer = trackH / 2f;
        inner = Ui.dp(c, 2);
        dot = Ui.dp(c, 2);
        handleWNow = handleW;
        setColors(accent, track);
        setMinimumHeight(Ui.dp(c, 44));
        setFocusable(true);
        setContentDescription("Volume");
    }

    void setColors(int accent, int track) {
        active.setColor(accent);
        handle.setColor(accent);
        stop.setColor(accent);
        inactive.setColor(track);
        invalidate();
    }

    void setOnChange(OnChange l) {
        onChange = l;
    }

    void setValue(int v) {
        value = clamp(v);
        shown = value / 100f;
        setStateDescription(value + "%");
        invalidate();
    }

    int value() {
        return value;
    }

    @Override
    protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), resolveSize(Ui.dp(getContext(), 44), h));
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), cy = h / 2f;
        float hw = handleWNow;
        float left = hw / 2f, right = w - hw / 2f;
        float hx = left + shown * (right - left);
        float top = cy - trackH / 2f, bottom = cy + trackH / 2f;

        // active track: rounded outside, tight corners next to the handle
        float aEnd = hx - hw / 2f - gap;
        if (aEnd > 0) {
            float rl = Math.min(outer, aEnd / 2f);
            roundRect(c, 0, top, aEnd, bottom, rl, Math.min(inner, aEnd / 2f), active);
        }
        // inactive track
        float iStart = hx + hw / 2f + gap;
        if (iStart < w) {
            float rr = Math.min(outer, (w - iStart) / 2f);
            roundRect(c, iStart, top, w, bottom, Math.min(inner, (w - iStart) / 2f), rr, inactive);
            // stop indicator dot at the far end
            float dx = w - outer;
            if (dx - iStart > dot * 3) c.drawCircle(dx, cy, dot, stop);
        }
        // handle: a tall rounded bar
        r.set(hx - hw / 2f, 0, hx + hw / 2f, h);
        c.drawRoundRect(r, hw / 2f, hw / 2f, handle);
    }

    private void roundRect(Canvas c, float l, float t, float rt, float b, float rLeft, float rRight, Paint p) {
        path.reset();
        r.set(l, t, rt, b);
        path.addRoundRect(r, new float[]{rLeft, rLeft, rRight, rRight, rRight, rRight, rLeft, rLeft}, Path.Direction.CW);
        c.drawPath(path, p);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                dragging = true;
                animateHandle(handleWPressed);
                setFromX(e.getX(), true, false);
                return true;
            case MotionEvent.ACTION_MOVE:
                setFromX(e.getX(), false, false);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                animateHandle(handleW);
                getParent().requestDisallowInterceptTouchEvent(false);
                if (onChange != null) onChange.onChange(value, true);
                return true;
        }
        return false;
    }

    private void setFromX(float x, boolean animate, boolean done) {
        float left = handleW / 2f, right = getWidth() - handleW / 2f;
        float f = Math.max(0f, Math.min(1f, (x - left) / (right - left)));
        int v = clamp(Math.round(f * 100));
        if ((v == 0 || v == 100) && v != value) {
            performHapticFeedback(HapticFeedbackConstants.SEGMENT_TICK); // firmer at the ends
        } else if (v / 10 != value / 10) {
            performHapticFeedback(HapticFeedbackConstants.SEGMENT_FREQUENT_TICK);
        }
        value = v;
        setStateDescription(value + "%");
        if (anim != null) anim.cancel();
        if (animate && Motion.on()) {
            // tap-to-jump: a quick, nearly critically damped spring (never passes the value)
            anim = ValueAnimator.ofFloat(shown, v / 100f);
            anim.setDuration(320);
            anim.setInterpolator(new Ui.SpringInterpolator(new Motion.Token(800f, 0.9f, 220)));
            anim.addUpdateListener(a -> { shown = (float) a.getAnimatedValue(); invalidate(); });
            anim.start();
        } else {
            shown = v / 100f;
            invalidate();
        }
        if (onChange != null) onChange.onChange(value, done);
    }

    private void animateHandle(float to) {
        ValueAnimator a = ValueAnimator.ofFloat(handleWNow, to);
        a.setDuration(160);
        a.addUpdateListener(an -> { handleWNow = (float) an.getAnimatedValue(); invalidate(); });
        a.start();
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(100, v));
    }
}
