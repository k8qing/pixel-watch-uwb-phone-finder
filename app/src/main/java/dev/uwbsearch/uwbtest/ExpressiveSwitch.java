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
import android.view.animation.OvershootInterpolator;

/**
 * Material 3 switch, drawn by hand: outlined track with a small thumb when off; filled track with
 * a large thumb carrying a check mark when on. The thumb grows while pressed and springs across.
 */
final class ExpressiveSwitch extends View {

    interface OnToggle {
        void onToggle(boolean on);
    }

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint check = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path checkPath = new Path();
    private final RectF r = new RectF();

    private final int accent, onAccent, trackOff, outline;
    private final float w, h;
    private boolean on;
    private float t;        // 0 = off, 1 = on (animated, may overshoot)
    private float press;    // 0..1 thumb press growth
    private OnToggle onToggle;

    ExpressiveSwitch(Context c, int accent, int onAccent, int trackOff, int outline) {
        super(c);
        this.accent = accent;
        this.onAccent = onAccent;
        this.trackOff = trackOff;
        this.outline = outline;
        w = Ui.dp(c, 52);
        h = Ui.dp(c, 32);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(Ui.dp(c, 2));
        check.setStyle(Paint.Style.STROKE);
        check.setStrokeWidth(Ui.dp(c, 2.2f));
        check.setStrokeCap(Paint.Cap.ROUND);
        check.setStrokeJoin(Paint.Join.ROUND);
        setClickable(true);
        setFocusable(true);
        setOnClickListener(v -> toggle());
    }

    void setOnToggle(OnToggle l) {
        onToggle = l;
    }

    void setChecked(boolean c) {
        on = c;
        t = c ? 1f : 0f;
        setStateDescription(c ? "On" : "Off");
        invalidate();
    }

    boolean isChecked() {
        return on;
    }

    void toggle() {
        on = !on;
        setStateDescription(on ? "On" : "Off");
        performHapticFeedback(on ? HapticFeedbackConstants.TOGGLE_ON : HapticFeedbackConstants.TOGGLE_OFF);
        ValueAnimator a = ValueAnimator.ofFloat(t, on ? 1f : 0f);
        a.setDuration(380);
        a.setInterpolator(new OvershootInterpolator(2f));
        a.addUpdateListener(an -> { t = (float) an.getAnimatedValue(); invalidate(); });
        a.start();
        if (onToggle != null) onToggle.onToggle(on);
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        // 48dp tall touch target around the 32dp track
        setMeasuredDimension((int) w + Ui.dp(getContext(), 4), Math.max((int) h, Ui.dp(getContext(), 48)));
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) animatePress(1f);
        else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) animatePress(0f);
        return super.onTouchEvent(e);
    }

    private void animatePress(float to) {
        ValueAnimator a = ValueAnimator.ofFloat(press, to);
        a.setDuration(to > 0 ? 120 : 300);
        a.setInterpolator(new OvershootInterpolator(2f));
        a.addUpdateListener(an -> { press = (float) an.getAnimatedValue(); invalidate(); });
        a.start();
    }

    @Override
    protected void onDraw(Canvas c) {
        float ox = (getWidth() - w) / 2f, oy = (getHeight() - h) / 2f;
        float tc = Math.max(0f, Math.min(1f, t));
        r.set(ox, oy, ox + w, oy + h);
        float rad = h / 2f;

        // track
        track.setColor(Palette.lerp(trackOff, accent, tc));
        c.drawRoundRect(r, rad, rad, track);
        if (tc < 1f) {
            border.setColor(Palette.withAlpha(outline, 1f - tc));
            r.inset(border.getStrokeWidth() / 2f, border.getStrokeWidth() / 2f);
            c.drawRoundRect(r, rad, rad, border);
        }

        // thumb: 16dp off -> 24dp on, 28dp while pressed; slides with overshoot
        float d = Ui.dp(getContext(), 16) + (Ui.dp(getContext(), 8) * tc)
                + (Ui.dp(getContext(), 28) - Ui.dp(getContext(), 16) - Ui.dp(getContext(), 8) * tc) * press;
        float cxOff = ox + rad, cxOn = ox + w - rad;
        float cx = cxOff + (cxOn - cxOff) * t, cy = oy + h / 2f;
        thumb.setColor(Palette.lerp(outline, onAccent, tc));
        c.drawCircle(cx, cy, d / 2f, thumb);

        // check mark fades in on the "on" thumb
        if (tc > 0.4f) {
            float s = Ui.dp(getContext(), 5.5f);
            checkPath.reset();
            checkPath.moveTo(cx - s, cy + s * 0.05f);
            checkPath.lineTo(cx - s * 0.3f, cy + s * 0.7f);
            checkPath.lineTo(cx + s, cy - s * 0.6f);
            check.setColor(Palette.withAlpha(accent, (tc - 0.4f) / 0.6f));
            c.drawPath(checkPath, check);
        }
    }
}
