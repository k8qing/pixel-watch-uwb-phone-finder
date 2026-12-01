package dev.uwbsearch.uwbtest;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

/**
 * Watch: round "ring the phone" toggle with a bell icon (Material 3 Expressive icon toggle).
 * Off: tonal circle. On: filled with the theme color and morphed into a rounded square.
 * While ringing, the bell gives one gentle "ding" swing every 2 s (sound waves pulse with it)
 * and is still in between, instead of wobbling non-stop. Frames are only drawn while moving.
 */
final class RingButton extends View {

    private static final long DING_EVERY_MS = 2000;

    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint icon = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint wave = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path bell = new Path();
    private final RectF r = new RectF();

    private final Spring t = new Spring(0f, Motion.SPATIAL_DEFAULT);     // 0 off .. 1 on (shape)
    private final Spring colorT = new Spring(0f, Motion.EFFECTS);        // 0 off .. 1 on (colors)
    private final Spring press = new Spring(0f, Motion.SPATIAL_FAST);    // 0..1 squish
    private final Spring angle = new Spring(0f, 150f, 0.2f);             // bell swing, degrees
    private int offBg, offFg, onBg, onFg;
    private boolean on;
    private long nextDing, lastFrame, dingAt;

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
        t.set(on ? Motion.SPATIAL_DEFAULT : Motion.SPATIAL_FAST);
        t.target = on ? 1f : 0f;
        colorT.target = on ? 1f : 0f;
        if (on) {
            nextDing = SystemClock.uptimeMillis(); // first ding right away
        } else {
            angle.set(150f, 1f); // let any swing die out without another bounce
            angle.target = 0f;
        }
        invalidate();
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) { press.target = 1f; invalidate(); }
        else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) { press.target = 0f; invalidate(); }
        return super.onTouchEvent(e);
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float dt = lastFrame == 0 ? 1f / 60f : Math.min((now - lastFrame) / 1000f, 0.05f);
        lastFrame = now;

        // Ding: one swing kick every 2 s while ringing.
        if (on && Motion.on() && now >= nextDing) {
            angle.set(150f, 0.2f);
            angle.velocity += 230f;
            dingAt = now;
            nextDing = now + DING_EVERY_MS;
        }
        t.step(dt);
        colorT.step(dt);
        press.step(dt);
        angle.step(dt);

        float w = getWidth(), h = getHeight(), cx = w / 2f, cy = h / 2f;
        float tc = Math.max(0f, Math.min(1f, t.value));
        float cc = Math.max(0f, Math.min(1f, colorT.value));
        float p = Math.max(0f, Math.min(1f, press.value));
        float half = Math.min(w, h) / 2f * (1f - 0.08f * p);

        // circle -> rounded square when on (corners tighten a little more while pressed)
        float corner = half * (1f - 0.4f * tc) * (1f - 0.15f * p);
        r.set(cx - half, cy - half, cx + half, cy + half);
        bg.setColor(Palette.lerp(offBg, onBg, cc));
        c.drawRoundRect(r, corner, corner, bg);

        int fg = Palette.lerp(offFg, onFg, cc);
        icon.setColor(fg);
        float k = half * 1.05f / 24f;
        c.save();
        c.translate(cx - 12f * k, cy - 12f * k);
        c.scale(k, k);
        c.rotate(angle.value, 12f, 4.2f);
        c.drawPath(bell, icon);
        c.restore();

        // Sound waves: 40% between dings, brighten with each ding and fade back.
        if (cc > 0.02f) {
            float sinceDing = (now - dingAt) / 700f;
            float pulse = on && sinceDing < 1f ? 0.6f * (1f - sinceDing) : 0f;
            wave.setColor(Palette.withAlpha(fg, cc * (0.4f + pulse)));
            float wr = half * 0.62f;
            r.set(cx - wr, cy - wr, cx + wr, cy + wr);
            c.drawArc(r, -35, 30, false, wave);
            c.drawArc(r, 185, 30, false, wave);
        }

        boolean moving = !t.settled(0.002f) || !colorT.settled(0.002f) || !press.settled(0.002f)
                || !angle.settled(0.05f) || (on && now - dingAt < 700);
        if (moving) {
            postInvalidateOnAnimation();
        } else {
            lastFrame = 0;
            if (on && Motion.on()) postInvalidateDelayed(Math.max(16, nextDing - now)); // sleep until the next ding
        }
    }
}
