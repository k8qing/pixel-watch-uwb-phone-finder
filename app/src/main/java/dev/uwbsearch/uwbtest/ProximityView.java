package dev.uwbsearch.uwbtest;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

/**
 * Watch finder visual (Material 3 Expressive): a shape that grows to fill the screen as you get
 * closer to the phone.
 *  - idle: a breathing scalloped "cookie" that IS the Find phone button (tap to start)
 *  - far: small 4-lobe "clover" with radar ripples
 *  - closer: grows (log scale, so the last few meters feel big) and morphs into a 9-scallop cookie
 *  - right next to the phone: becomes a full circle that floods the whole screen
 * Size, morph, presses and "pops" all move on underdamped springs (bounce). Accent follows the trend.
 */
public class ProximityView extends View {

    static final double NEAR_M = 0.3;  // at or below: screen fully filled
    static final double FAR_M = 10.0;  // at or above: smallest shape

    private static final float IDLE_FILL = 0.30f;

    // Idle geometry, shared with the tile so both look the same (fractions of half the screen).
    /** Idle cookie radius: rMin + (rFull - rMin) * smoothstep(IDLE_FILL) = 0.38 + 0.74 * 0.216. */
    static final float IDLE_RADIUS_TO_HALF_SCREEN = 0.54f;
    static final float IDLE_RING_TO_RADIUS = 1.24f;
    static final float LABEL_TO_HALF_SCREEN = 0.145f;

    private final Spring fill = new Spring(IDLE_FILL, 70f, 0.42f); // 0 = far/small, 1 = filled
    private final Spring pulse = new Spring(1f, 220f, 0.32f);      // pops and press squish
    private final Spring idleness = new Spring(1f, 40f, 0.9f);     // 1 = idle look, 0 = searching look
    private float time, rot;
    private long lastFrame;

    private boolean idle = true, hasDistance, pressed;
    private double meters = Double.NaN;
    private int color = Palette.neutral(true), targetColor = Palette.neutral(true);
    private String status = "";
    private long statusUntil; // 0 = stays; otherwise uptime ms when it fades out
    private Runnable onShapeClick;
    private float lastRadius;

    private final Paint shapePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint numberPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint unitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint statusPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    public ProximityView(Context c) {
        super(c);
        ring.setStyle(Paint.Style.STROKE);
        Ui.font(numberPaint, Ui.W_DISPLAY);
        Ui.font(unitPaint, Ui.W_LABEL);
        Ui.font(labelPaint, Ui.W_LABEL);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        Ui.font(statusPaint, Ui.W_BODY);
        statusPaint.setTextAlign(Paint.Align.CENTER);
        setContentDescription("Find phone");
        setClickable(true);
    }

    // ---------------- public API ----------------

    /** Called when the idle shape (the Find phone button) is tapped. */
    void setOnShapeClick(Runnable r) {
        onShapeClick = r;
    }

    void setIdle(boolean idle) {
        this.idle = idle;
        setContentDescription(idle ? "Find phone" : null);
        if (idle) {
            hasDistance = false;
            meters = Double.NaN;
        } else {
            pop(2f);
        }
    }

    boolean isIdle() {
        return idle;
    }

    void setDistance(double m) {
        if (!hasDistance) pop(2.5f);
        hasDistance = true;
        meters = m;
    }

    void setAccent(int c) {
        if (c != targetColor) pop(1.3f);
        targetColor = c;
    }

    /** Persistent status line (empty string clears it). */
    void setStatus(String s) {
        status = s == null ? "" : s;
        statusUntil = 0;
    }

    /** Status line that fades away after ms. */
    void flashStatus(String s, long ms) {
        status = s;
        statusUntil = SystemClock.uptimeMillis() + ms;
    }

    void pop(float strength) {
        pulse.velocity += strength;
    }

    /** 0 at FAR_M, 1 at NEAR_M, logarithmic in between. */
    static float fillFor(double m) {
        if (m <= NEAR_M) return 1f;
        double f = 1 - Math.log(m / NEAR_M) / Math.log(FAR_M / NEAR_M);
        return (float) Math.max(0, Math.min(1, f));
    }

    // ---------------- touch: the idle shape is the button ----------------

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (!idle || onShapeClick == null) return false;
        float dx = e.getX() - getWidth() / 2f, dy = e.getY() - getHeight() / 2f;
        boolean inside = Math.sqrt(dx * dx + dy * dy) <= lastRadius * 1.1f;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (!inside) return false;
                pressed = true;
                pulse.target = 0.88f; // squish
                return true;
            case MotionEvent.ACTION_MOVE:
                if (pressed && !inside) { pressed = false; pulse.target = 1f; }
                return true;
            case MotionEvent.ACTION_UP:
                pulse.target = 1f;
                if (pressed) {
                    pressed = false;
                    pulse.velocity += 3f; // spring back past 1 and settle
                    performClick();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                pressed = false;
                pulse.target = 1f;
                return true;
        }
        return false;
    }

    @Override
    public boolean performClick() {
        super.performClick();
        if (idle && onShapeClick != null) onShapeClick.run();
        return true;
    }

    // ---------------- rendering ----------------

    @Override
    protected void onDraw(Canvas canvas) {
        long now = SystemClock.uptimeMillis();
        float dt = lastFrame == 0 ? 1f / 60f : Math.min((now - lastFrame) / 1000f, 0.05f);
        lastFrame = now;
        time += dt;

        if (idle) {
            fill.target = IDLE_FILL + 0.025f * (float) Math.sin(time * 1.5f); // breathing
        } else if (!hasDistance) {
            fill.target = 0.10f + 0.06f * (float) Math.sin(time * 3.2f);    // searching heartbeat
        } else {
            fill.target = fillFor(meters);
        }
        idleness.target = idle ? 1f : 0f;
        fill.step(dt);
        pulse.step(dt);
        idleness.step(dt);
        color = Palette.lerp(color, targetColor, 1f - (float) Math.exp(-dt * 6f));

        float w = getWidth(), h = getHeight(), cx = w / 2f, cy = h / 2f;
        float half = Math.min(w, h) / 2f;
        float f = Math.max(0f, Math.min(1.08f, fill.value));
        float eased = f * f * (3 - 2 * Math.min(1f, f)); // smoothstep-ish, keeps spring overshoot
        float idleK = Math.max(0f, Math.min(1f, idleness.value));

        // Radius: small (but still holding the number) when far; just past the round screen's
        // edge when filled, so the whole distance range plays out on screen.
        float rMin = half * 0.38f, rFull = half * 1.12f;
        float radius = (rMin + (rFull - rMin) * eased) * Math.max(0.2f, pulse.value);
        lastRadius = radius;

        // Morph: clover (4 lobes) far -> cookie (9 scallops) mid -> circle when filled.
        // Idle always shows the cookie (matches the app icon and the tile).
        float morph = Math.min(1f, f * 1.4f);
        float roundness = Math.max(0f, (f - 0.82f) / 0.18f);
        float a4 = 0.11f * (1 - morph) * (1 - idleK);
        float a9 = 0.065f * morph * (1 - Math.min(1f, roundness));
        a9 = a9 * (1 - idleK) + 0.07f * idleK;
        rot += dt * (idle ? 0.18f : 0.25f + 1.1f * Math.min(1f, f));

        // Radar ripples outside the shape (searching only), fading out as it fills.
        float rippleAlpha = 0.32f * (1 - Math.min(1f, f * 1.3f)) * (1 - idleK);
        if (rippleAlpha > 0.01f) {
            for (int k = 0; k < 3; k++) {
                float phase = ((time / (hasDistance ? 2.2f : 1.6f)) + k / 3f) % 1f;
                ring.setColor(Palette.withAlpha(color, rippleAlpha * (1f - phase)));
                ring.setStrokeWidth(half * 0.03f * (1f - 0.5f * phase));
                canvas.drawCircle(cx, cy, radius * (1.05f + phase * 0.55f), ring);
            }
        }
        // Idle: one soft static ring, like the icon.
        if (idleK > 0.01f) {
            ring.setColor(Palette.withAlpha(color, 0.30f * idleK));
            ring.setStrokeWidth(half * 0.035f);
            canvas.drawCircle(cx, cy, radius * IDLE_RING_TO_RADIUS, ring);
        }

        // Soft halo, then the shape.
        shapePaint.setColor(Palette.withAlpha(color, 0.22f));
        drawShape(canvas, cx, cy, radius * 1.07f, a4 * 0.8f, a9 * 0.8f, -rot * 0.5f);
        shapePaint.setColor(color);
        drawShape(canvas, cx, cy, radius, a4, a9, rot);

        int on = Palette.onAccent(true);
        if (idle) {
            // The shape is the button. Same text, size ratio and weight as the tile (FindTileService).
            labelPaint.setTextSize(half * LABEL_TO_HALF_SCREEN);
            labelPaint.setColor(on);
            Paint.FontMetrics fm = labelPaint.getFontMetrics();
            canvas.drawText("Find phone", cx, cy - (fm.ascent + fm.descent) / 2f, labelPaint);
        } else if (hasDistance) {
            String num = meters < 10 ? String.format("%.1f", meters) : String.format("%.0f", meters);
            String unit = "m";
            float size = half * (0.25f + 0.25f * Math.min(1f, f)); // grows with the shape
            numberPaint.setTextSize(size);
            unitPaint.setTextSize(size * 0.42f);
            numberPaint.setColor(on);
            unitPaint.setColor(on);
            float nw = numberPaint.measureText(num), uw = unitPaint.measureText(unit), gap = size * 0.05f;
            float x = cx - (nw + gap + uw) / 2f, baseline = cy + size * 0.36f;
            canvas.drawText(num, x, baseline, numberPaint);
            canvas.drawText(unit, x + nw + gap, baseline, unitPaint);
        } else {
            numberPaint.setTextSize(half * 0.26f);
            numberPaint.setColor(on);
            float nw = numberPaint.measureText("···");
            canvas.drawText("···", cx - nw / 2f, cy + half * 0.12f, numberPaint);
        }

        // Status line near the top (fades if it was flashed). Drawn twice, clipped to the shape
        // (`path` still holds it): dark over the shape, light elsewhere.
        float statusAlpha = 1f;
        if (statusUntil > 0) {
            long left = statusUntil - now;
            if (left <= 0) { status = ""; statusUntil = 0; }
            else statusAlpha = Math.min(1f, left / 400f);
        }
        if (!status.isEmpty()) {
            statusPaint.setTextSize(half * 0.13f);
            float y = cy - half * 0.62f;
            int outside = targetColor == Palette.neutral(true) ? Palette.onSurfaceVariant(true) : color;
            drawTwoTone(canvas, status, cx, y, statusPaint, outside, on, statusAlpha);
        }

        postInvalidateOnAnimation();
    }

    /** Text that stays readable as the shape edge passes through it: `inside` color over the
     *  shape (`path` holds the main shape), `outside` color elsewhere. */
    private void drawTwoTone(Canvas canvas, String text, float x, float y, Paint p,
                             int outside, int inside, float alpha) {
        canvas.save();
        canvas.clipOutPath(path);
        p.setColor(Palette.withAlpha(outside, alpha * (Color.alpha(outside) / 255f)));
        canvas.drawText(text, x, y, p);
        canvas.restore();
        canvas.save();
        canvas.clipPath(path);
        p.setColor(Palette.withAlpha(inside, alpha * (Color.alpha(inside) / 255f)));
        canvas.drawText(text, x, y, p);
        canvas.restore();
    }

    /** Polar wave shape: r(θ) = R(1 + a4·cos 4θ + a9·cos 9θ) - Material-style clover/cookie blend. */
    private void drawShape(Canvas canvas, float cx, float cy, float r, float a4, float a9, float phase) {
        path.rewind();
        int steps = 200;
        for (int i = 0; i <= steps; i++) {
            double t = 2 * Math.PI * i / steps;
            double rr = r * (1 + a4 * Math.cos(4 * (t + phase)) + a9 * Math.cos(9 * (t - phase * 0.7)));
            float x = cx + (float) (rr * Math.cos(t)), y = cy + (float) (rr * Math.sin(t));
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        path.close();
        canvas.drawPath(path, shapePaint);
    }
}
