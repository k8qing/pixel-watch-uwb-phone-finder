package dev.uwbsearch.uwbtest;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.OvershootInterpolator;

/**
 * Watch: round "ring the phone" toggle with a bell icon (Material 3 Expressive icon toggle).
 * Off: tonal circle. On: filled with the theme color, the shape morphs from a circle to a
 * rounded square, and the bell swings with little sound waves until it's turned off.
 */
final class RingButton extends View {

    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint icon = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wave = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path bell = new Path();
    private final RectF r = new RectF();

    private int offBg, offFg, onBg, onFg;
    private boolean on;
    private float t;      // 0 off .. 1 on (animated)
    private float press;  // 0..1
    private long onSince;

    RingButton(Context c) {
        super(c);
        // Bell in a 24-unit box (dome, rim and clapper), Material-style proportions.
        bell.moveTo(6f, 16f);
        bell.lineTo(6f, 11f);
        bell.cubicTo(6f, 7.7f, 8.7f, 5f, 12f, 5f);
        bell.cubicTo(15.3f, 5f, 18f, 7.7f, 18f, 11f);
        bell.lineTo(18f, 16f);
        bell.lineTo(19.6f, 17.6f);
        bell.lineTo(4.4f, 17.6f);
        bell.close();
        bell.addCircle(12f, 4.2f, 1.3f, Path.Direction.CW);
        bell.addCircle(12f, 19.4f, 1.9f, Path.Direction.CW);
        wave.setStyle(Paint.Style.STROKE);
        wave.setStrokeCap(Paint.Cap.ROUND);
        wave.setStrokeWidth(Ui.dp(c, 1.8f));
        setClickable(true);
        setFocusable(true);
        setContentDescription("Ring phone");
    }

    void setColors(int offBg, int offFg, int onBg, int onFg) {
        this.offBg = offBg; this.offFg = offFg; this.onBg = onBg; this.onFg = onFg;
        invalidate();
    }

    boolean isOn() {
        return on;
    }

    void setOn(boolean value) {
        if (value == on) return;
        on = value;
        setStateDescription(on ? "Ringing" : "Off");
        if (on) onSince = SystemClock.uptimeMillis();
        ValueAnimator a = ValueAnimator.ofFloat(t, on ? 1f : 0f);
        a.setDuration(420);
        a.setInterpolator(new OvershootInterpolator(2f));
        a.addUpdateListener(an -> { t = (float) an.getAnimatedValue(); invalidate(); });
        a.start();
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
        a.setDuration(to > 0 ? 110 : 420);
        a.setInterpolator(new OvershootInterpolator(to > 0 ? 1f : 4f));
        a.addUpdateListener(an -> { press = (float) an.getAnimatedValue(); invalidate(); });
        a.start();
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), cx = w / 2f, cy = h / 2f;
        float tc = Math.max(0f, Math.min(1f, t));
        float scale = 1f - 0.08f * press;
        float half = Math.min(w, h) / 2f * scale;

        // shape: circle -> rounded square when on; corners tighten a little more while pressed
        float corner = half * (1f - 0.42f * tc) * (1f - 0.25f * press);
        r.set(cx - half, cy - half, cx + half, cy + half);
        bg.setColor(Palette.lerp(offBg, onBg, tc));
        c.drawRoundRect(r, corner, corner, bg);

        // bell swings while ringing
        float angle = 0f;
        if (on) {
            float s = (SystemClock.uptimeMillis() - onSince) / 1000f;
            angle = (float) Math.sin(s * Math.PI * 2 * 2.2) * 16f * tc;
            postInvalidateOnAnimation();
        }
        int fg = Palette.lerp(offFg, onFg, tc);
        icon.setColor(fg);
        float k = half * 1.05f / 24f; // icon ~ half the button
        c.save();
        c.translate(cx - 12f * k, cy - 12f * k);
        c.scale(k, k);
        c.rotate(angle, 12f, 4.2f);
        c.drawPath(bell, icon);
        c.restore();

        // sound waves beside the bell
        if (tc > 0.05f) {
            wave.setColor(Palette.withAlpha(fg, Math.min(1f, tc)));
            float wr = half * 0.62f;
            r.set(cx - wr, cy - wr, cx + wr, cy + wr);
            c.drawArc(r, -35, 30, false, wave);
            c.drawArc(r, 185, 30, false, wave);
        }
    }
}
