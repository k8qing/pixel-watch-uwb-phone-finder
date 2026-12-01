package dev.uwbsearch.uwbtest;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/**
 * Material 3 switch, drawn by hand: outlined track with a small thumb when off; filled track with
 * a large thumb carrying a check mark when on. The thumb grows while pressed and slides on a
 * spring (one small settle, never past the track); colors fade.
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

    private final int accent, onAccent, trackOff, outline, checkColor;
    private final float w, h;
    private boolean on;
    private final Spring x = new Spring(0f, 800f, 0.7f);           // thumb position 0..1
    private final Spring colors = new Spring(0f, Motion.EFFECTS);  // 0 off colors .. 1 on colors
    private final Spring press = new Spring(0f, Motion.SPATIAL_FAST);
    private long lastFrame;
    private OnToggle onToggle;

    ExpressiveSwitch(Context c, int accent, int onAccent, int trackOff, int outline, int checkColor) {
        super(c);
        this.accent = accent;
        this.onAccent = onAccent;
        this.trackOff = trackOff;
        this.outline = outline;
        this.checkColor = checkColor;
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
        x.target = colors.target = c ? 1f : 0f;
        x.snap();
        colors.snap();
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
        x.target = colors.target = on ? 1f : 0f;
        invalidate();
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
        if (a == MotionEvent.ACTION_DOWN) { press.target = 1f; invalidate(); }
        else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) { press.target = 0f; invalidate(); }
        return super.onTouchEvent(e);
    }

    @Override
    protected void onDraw(Canvas c) {
        long now = SystemClock.uptimeMillis();
        float dt = lastFrame == 0 ? 1f / 60f : Math.min((now - lastFrame) / 1000f, 0.05f);
        lastFrame = now;
        x.step(dt);
        colors.step(dt);
        press.step(dt);

        float ox = (getWidth() - w) / 2f, oy = (getHeight() - h) / 2f;
        float tc = clamp01(colors.value), tx = clamp01(x.value), p = clamp01(press.value);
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

        // thumb: 16dp off -> 24dp on, 28dp while pressed
        float dOff = Ui.dp(getContext(), 16), dOn = Ui.dp(getContext(), 24), dPress = Ui.dp(getContext(), 28);
        float d = dOff + (dOn - dOff) * tx;
        d += (dPress - d) * p;
        float cx = ox + rad + (w - 2 * rad) * tx, cy = oy + h / 2f;
        thumb.setColor(Palette.lerp(outline, onAccent, tc));
        c.drawCircle(cx, cy, d / 2f, thumb);

        // check mark scales and fades in once the thumb is past halfway
        float ck = clamp01((tx - 0.5f) / 0.5f);
        if (ck > 0.01f) {
            float s = Ui.dp(getContext(), 5.5f) * (0.5f + 0.5f * ck);
            checkPath.reset();
            checkPath.moveTo(cx - s, cy + s * 0.05f);
            checkPath.lineTo(cx - s * 0.3f, cy + s * 0.7f);
            checkPath.lineTo(cx + s, cy - s * 0.6f);
            check.setColor(Palette.withAlpha(checkColor, ck));
            c.drawPath(checkPath, check);
        }

        if (!x.settled(0.002f) || !colors.settled(0.002f) || !press.settled(0.002f)) postInvalidateOnAnimation();
        else lastFrame = 0;
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }
}
