package dev.uwbsearch.uwbtest;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

/**
 * Watch finder visual (Material 3 Expressive, tuned to be calm on the eyes):
 *  - idle: a still scalloped "cookie" in the theme color that IS the Find phone button
 *  - searching: the shape turns into a dark theme-tinted container with a thin bright rim, and
 *    grows (log scale, so the last few meters feel big) from a 4-lobe clover into a cookie and
 *    finally a full circle that floods the screen right next to the phone
 *  - green container when getting closer, coral when moving away (hue, never a bright slab)
 *
 * Motion rules: bounce only on discrete events (tap, start/stop, first reading, arrival); the
 * size follows the live distance on a critically damped spring so noisy readings never wobble.
 * Nothing moves when nothing changes, and the view stops drawing frames once everything settles.
 */
public class ProximityView extends View {

    static final double NEAR_M = 0.3;      // at or below: "Right here", screen filled
    static final double NEAR_EXIT_M = 0.5; // leave "Right here" only above this (hysteresis)
    static final double FAR_M = 10.0;      // at or above: smallest shape

    private static final float IDLE_FILL = 0.30f;
    private static final float SEARCH_FILL = 0.14f;
    private static final float SCALLOP_TURN = (float) (2 * Math.PI / 9); // one cookie scallop

    // Idle geometry, shared with the tile so both look the same (fractions of half the screen).
    /** Idle cookie radius: rMin + (rFull - rMin) * smoothstep(IDLE_FILL) = 0.38 + 0.74 * 0.216. */
    static final float IDLE_RADIUS_TO_HALF_SCREEN = 0.54f;
    static final float IDLE_RING_TO_RADIUS = 1.24f;
    static final float LABEL_TO_HALF_SCREEN = 0.145f;

    // ---- springs ----
    private final Spring fill = new Spring(IDLE_FILL, Motion.SPATIAL_SLOW);   // 0 far/small .. 1 filled
    private final Spring pulse = new Spring(1f, Motion.SPATIAL_FAST);         // press squish + small pops
    private final Spring idleness = new Spring(1f, Motion.SPATIAL_SLOW);      // 1 idle look, 0 searching
    private final Spring rot = new Spring(0f, Motion.SPATIAL_SLOW);           // shape rotation (radians)
    private final Spring display = new Spring(0f, Motion.TRACK);              // smoothed meters for the text
    private final Spring numScale = new Spring(1f, Motion.SPATIAL_FAST);
    private final Spring numA = new Spring(0f, Motion.EFFECTS);
    private final Spring dotsA = new Spring(0f, Motion.EFFECTS);
    private final Spring statusA = new Spring(0f, Motion.EFFECTS);
    private final Spring rippleA = new Spring(0f, Motion.EFFECTS_SLOW);
    private final Spring[] springs = {fill, pulse, idleness, rot, display, numScale, numA, dotsA, statusA, rippleA};

    // ---- colors: shape fill, text on the shape, accent (rim / status / ripples) ----
    private final ColorFade fillColor, onColor, accentColor;

    private long lastFrame, rippleStart, dropStart;
    private boolean idle = true, hasDistance, tracking, pressed, near;
    private Trend.State state = Trend.State.NONE;
    private double lastBand = Double.NaN;
    private boolean shownInteger;
    private double shownValue = Double.NaN;
    private String shownText = "";
    private String status = "", pendingStatus;
    private long statusUntil; // 0 = stays; otherwise uptime ms when it fades out
    private Runnable onShapeClick;
    private float lastRadius;

    private final Paint shapePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint numberPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint unitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint statusPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float dp;

    public ProximityView(Context c) {
        super(c);
        dp = c.getResources().getDisplayMetrics().density;
        ring.setStyle(Paint.Style.STROKE);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(1.5f * dp);
        Ui.font(numberPaint, Ui.W_DISPLAY);
        numberPaint.setFontFeatureSettings("'tnum'"); // digits don't change width
        Ui.font(unitPaint, Ui.W_LABEL);
        Ui.font(labelPaint, Ui.W_LABEL);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        Ui.font(statusPaint, Ui.W_BODY);
        statusPaint.setTextAlign(Paint.Align.CENTER);
        fillColor = new ColorFade(Palette.neutral(true), Motion.EFFECTS_SLOW);
        onColor = new ColorFade(Palette.onAccent(true), Motion.EFFECTS_SLOW);
        accentColor = new ColorFade(Palette.neutral(true), Motion.EFFECTS_SLOW);
        setContentDescription("Find phone");
        setClickable(true);
    }

    // ---------------- public API ----------------

    /** Called when the idle shape (the Find phone button) is tapped. */
    void setOnShapeClick(Runnable r) {
        onShapeClick = r;
    }

    void setIdle(boolean idle) {
        if (idle == this.idle) { invalidate(); return; }
        this.idle = idle;
        setContentDescription(idle ? "Find phone" : null);
        rot.target += SCALLOP_TURN; // one scallop: looks identical when it lands, so idle stays still
        if (idle) {
            hasDistance = false;
            tracking = false;
            near = false;
            lastBand = Double.NaN;
            state = Trend.State.NONE;
            idleness.target = 1f;
            fill.set(Motion.SPATIAL_SLOW);
            fill.target = IDLE_FILL;
            numA.target = 0f;
            dotsA.target = 0f;
            rippleA.target = 0f;
        } else {
            idleness.target = 0f;
            fill.set(Motion.SPATIAL_SLOW);
            fill.target = SEARCH_FILL;
            dotsA.target = 1f;
            numA.target = 0f;
            rippleStart = SystemClock.uptimeMillis();
            rippleA.target = 1f;
        }
        applyColors();
        invalidate();
    }

    boolean isIdle() {
        return idle;
    }

    /** Distance in meters (already median-filtered by the caller). */
    void setDistance(double m) {
        if (!hasDistance) {
            hasDistance = true;
            fill.set(Motion.SPATIAL_DEFAULT); // one gentle jump to the first reading
            display.snap();
            display.value = display.target = (float) m;
            shownValue = Double.NaN;
            numScale.value = 0.92f;
            numScale.target = 1f;
            numA.target = 1f;
            dotsA.target = 0f;
            rippleA.target = 0f;
            pop(0.03f);
        } else if (!tracking) {
            tracking = true;
            fill.set(Motion.TRACK); // from now on: follow the data, never wobble
        }
        fill.target = fillFor(m);
        display.target = (float) m;

        // Arrival: a soft drop ring + tiny pop, once per entry (same thresholds as the haptics).
        if (!near && m <= NEAR_M) {
            near = true;
            pop(0.025f);
            dropStart = SystemClock.uptimeMillis();
        } else if (near && m > NEAR_EXIT_M) {
            near = false;
        }
        // Dial click: while getting closer, each better band turns the shape a notch.
        double band = m >= 2 ? Math.floor(m) : Math.floor(m * 2) / 2;
        if (state == Trend.State.CLOSER && !Double.isNaN(lastBand) && band < lastBand) {
            rot.target += (float) Math.toRadians(10);
        }
        lastBand = band;
        invalidate();
    }

    /** Closer / further / steady: recolors the container, rim and status (fades, no pop). */
    void setState(Trend.State s) {
        state = s;
        applyColors();
        invalidate();
    }

    /** Re-reads the palette (theme seed changed) and jumps to the new colors. */
    void refreshTheme() {
        applyColors();
        fillColor.snap(fillColor.target());
        onColor.snap(onColor.target());
        accentColor.snap(accentColor.target());
        invalidate();
    }

    private void applyColors() {
        if (idle) {
            fillColor.set(Palette.neutral(true));
            onColor.set(Palette.onAccent(true));
            accentColor.set(Palette.neutral(true));
        } else {
            fillColor.set(Palette.container(state, true));
            onColor.set(Palette.onContainer(state, true));
            accentColor.set(Palette.accent(state, true));
        }
    }

    /** Persistent status line (empty string clears it). Changes crossfade. */
    void setStatus(String s) {
        statusUntil = 0;
        changeStatus(s == null ? "" : s);
    }

    /** Status line that fades away after ms. */
    void flashStatus(String s, long ms) {
        changeStatus(s);
        statusUntil = SystemClock.uptimeMillis() + ms;
    }

    private void changeStatus(String s) {
        if (s.equals(pendingStatus != null ? pendingStatus : status)) {
            if (!s.isEmpty()) statusA.target = 1f;
            invalidate();
            return;
        }
        statusA.set(Motion.EFFECTS);
        if (status.isEmpty() || statusA.value < 0.03f) {
            status = s;
            pendingStatus = null;
            statusA.target = s.isEmpty() ? 0f : 1f;
        } else {
            pendingStatus = s;   // fade the old one out first, then swap
            statusA.target = 0f;
        }
        invalidate();
    }

    /** Small spatial pop; amp is a fraction of the radius (keep it <= 0.05). */
    void pop(float amp) {
        if (!Motion.on()) return;
        pulse.velocity += Math.min(0.05f, amp) * 57f;
        invalidate();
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
                pulse.target = 0.94f; // gentle squish
                invalidate();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (pressed && !inside) { pressed = false; pulse.target = 1f; invalidate(); }
                return true;
            case MotionEvent.ACTION_UP:
                pulse.target = 1f;
                invalidate();
                if (pressed) {
                    pressed = false;
                    performClick();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                pressed = false;
                pulse.target = 1f;
                invalidate();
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
        for (Spring s : springs) s.step(dt);
        fillColor.step(dt);
        onColor.step(dt);
        accentColor.step(dt);

        // status: swap a pending text once the old one has faded; fade flashed text when due
        if (pendingStatus != null && statusA.value < 0.03f) {
            status = pendingStatus;
            pendingStatus = null;
            statusA.target = status.isEmpty() ? 0f : 1f;
        }
        if (statusUntil > 0 && now >= statusUntil) {
            statusUntil = 0;
            statusA.set(Motion.EFFECTS_SLOW);
            pendingStatus = "";
            statusA.target = 0f;
        }

        float w = getWidth(), h = getHeight(), cx = w / 2f, cy = h / 2f;
        float half = Math.min(w, h) / 2f;
        float f = Math.max(0f, Math.min(1.08f, fill.value));
        float eased = f * f * (3 - 2 * Math.min(1f, f)); // smoothstep-ish, keeps spring overshoot
        float idleK = clamp01(idleness.value);
        int fillC = fillColor.current(), onC = onColor.current(), accent = accentColor.current();

        float rMin = half * 0.38f, rFull = half * 1.12f;
        float radius = (rMin + (rFull - rMin) * eased) * Math.max(0.2f, pulse.value);
        lastRadius = radius;

        // Morph: clover (4 lobes) far -> cookie (9 scallops) mid -> circle when filled.
        // The clover fully melts before the scallops grow: 4 and 9 lobes mixed read as a lumpy,
        // lopsided blob, so the hand-off passes through a soft round shape instead.
        float morph = Math.min(1f, f * 1.4f);
        float roundness = clamp01((f - 0.82f) / 0.18f);
        float a4 = 0.11f * clamp01(1f - morph * 2f) * (1 - idleK);
        float a9 = 0.065f * clamp01(morph * 2f - 1f) * (1 - roundness);
        a9 = a9 * (1 - idleK) + 0.07f * idleK;
        float phase = rot.value;

        boolean rippleAlive = false;
        // One slow radar ring while waiting for the first reading.
        if (rippleA.value > 0.01f && Motion.on()) {
            float t = ((now - rippleStart) / 2400f) % 1f;
            float e = 1f - (1f - t) * (1f - t); // decelerate
            ring.setStrokeWidth(1.5f * dp);
            ring.setColor(Palette.withAlpha(accent, 0.24f * (1f - t) * rippleA.value));
            canvas.drawCircle(cx, cy, radius * (1.05f + 0.45f * e), ring);
            rippleAlive = true;
        }
        // Idle ring (like the icon). On start it drifts outward and fades: a one-time launch ring.
        float ringA = 0.35f * idleK;
        if (ringA > 0.005f) {
            ring.setStrokeWidth(2f * dp);
            ring.setColor(Palette.withAlpha(accent, ringA));
            canvas.drawCircle(cx, cy, radius * (IDLE_RING_TO_RADIUS + 0.16f * (1 - idleK)), ring);
        }

        // The shape, then its thin rim (searching only).
        shapePaint.setColor(fillC);
        buildShape(cx, cy, radius, a4, a9, phase);
        canvas.drawPath(path, shapePaint);
        float rimA = (1 - idleK) * (state == Trend.State.NONE ? 0.55f : 0.9f) * (1 - roundness);
        if (rimA > 0.01f) {
            rim.setColor(Palette.withAlpha(accent, rimA));
            canvas.save();
            canvas.clipPath(path);
            canvas.drawPath(path, rim); // clipped: only the inner half shows = an inset hairline
            canvas.restore();
        }
        // Right here: the flood gets a bright edge ring.
        if (roundness > 0.01f && !idle) {
            ring.setStrokeWidth(3f * dp);
            ring.setColor(Palette.withAlpha(accent, roundness));
            canvas.drawCircle(cx, cy, half - 2.5f * dp, ring);
        }
        // Arrival drop: one soft ring expanding inside the flood.
        boolean dropAlive = false;
        if (dropStart > 0 && Motion.on()) {
            float t = (now - dropStart) / 700f;
            if (t >= 1f) {
                dropStart = 0;
            } else {
                float e = 1f - (1f - t) * (1f - t) * (1f - t);
                ring.setStrokeWidth(2f * dp);
                ring.setColor(Palette.withAlpha(onC, 0.25f * (1f - t)));
                canvas.drawCircle(cx, cy, half * (0.55f + 0.40f * e), ring);
                dropAlive = true;
            }
        }

        // Idle label: the shape is the button. Same text, size ratio and weight as the tile.
        float labelA = clamp01((idleK - 0.5f) / 0.5f);
        if (labelA > 0.01f) {
            labelPaint.setTextSize(half * LABEL_TO_HALF_SCREEN);
            labelPaint.setColor(Palette.withAlpha(onC, labelA));
            Paint.FontMetrics fm = labelPaint.getFontMetrics();
            canvas.drawText("Find phone", cx, cy - (fm.ascent + fm.descent) / 2f, labelPaint);
        }
        // Waiting dots
        float dA = dotsA.value * (1 - idleK);
        if (dA > 0.01f) {
            numberPaint.setTextSize(half * 0.26f);
            numberPaint.setColor(Palette.withAlpha(onC, dA));
            float nw = numberPaint.measureText("···");
            canvas.drawText("···", cx - nw / 2f, cy + half * 0.12f, numberPaint);
        }
        // Distance
        float nA = numA.value;
        if (nA > 0.01f && hasDistance || nA > 0.01f && !shownText.isEmpty()) {
            updateShownText();
            float size = half * (0.25f + 0.25f * Math.min(1f, f)) * numScale.value;
            numberPaint.setTextSize(size);
            unitPaint.setTextSize(size * 0.40f);
            numberPaint.setColor(Palette.withAlpha(onC, nA));
            unitPaint.setColor(Palette.withAlpha(onC, nA));
            String unit = "m";
            float nw = numberPaint.measureText(shownText), uw = unitPaint.measureText(unit), gap = size * 0.05f;
            float x = cx - (nw + gap + uw) / 2f, baseline = cy + size * 0.36f;
            canvas.drawText(shownText, x, baseline, numberPaint);
            canvas.drawText(unit, x + nw + gap, baseline, unitPaint);
        }

        // Status line near the top: one color (readable on black and on the dark container).
        if (!status.isEmpty() && statusA.value > 0.01f) {
            statusPaint.setTextSize(half * 0.135f);
            statusPaint.setColor(Palette.withAlpha(accent, clamp01(statusA.value)));
            canvas.drawText(status, cx, cy - half * 0.62f, statusPaint);
        }

        // ---- frame budget: only keep drawing while something is actually moving ----
        boolean moving = rippleAlive || dropAlive || pendingStatus != null
                || !fillColor.settled() || !onColor.settled() || !accentColor.settled();
        for (Spring s : springs) {
            if (!s.settled(0.0015f)) { moving = true; break; }
        }
        if (moving) {
            if (rippleAlive && !dropAlive && allSettledExceptRipple()) postInvalidateDelayed(33); // 30 fps
            else postInvalidateOnAnimation();
        } else {
            lastFrame = 0;
            if (statusUntil > 0) postInvalidateDelayed(Math.max(16, statusUntil - now));
        }
    }

    private boolean allSettledExceptRipple() {
        for (Spring s : springs) if (s != rippleA && !s.settled(0.0015f)) return false;
        return fillColor.settled() && onColor.settled() && accentColor.settled() && pendingStatus == null;
    }

    /** Quantized distance text with hysteresis: 0.1 m steps below 10 m, whole meters above. */
    private void updateShownText() {
        double d = Math.max(0, display.value);
        if (shownInteger && d < 9.7) shownInteger = false;
        else if (!shownInteger && d >= 10.3) shownInteger = true;
        double step = shownInteger ? 1.0 : 0.1;
        if (Double.isNaN(shownValue) || Math.abs(d - shownValue) >= 0.7 * step) {
            shownValue = Math.round(d / step) * step;
        }
        shownText = shownInteger ? String.format("%.0f", shownValue) : String.format("%.1f", shownValue);
    }

    /** Polar wave shape: r(θ) = R(1 + a4·cos 4θ + a9·cos 9θ) - Material-style clover/cookie blend. */
    private void buildShape(float cx, float cy, float r, float a4, float a9, float phase) {
        path.rewind();
        int steps = 200;
        for (int i = 0; i <= steps; i++) {
            double t = 2 * Math.PI * i / steps;
            double rr = r * (1 + a4 * Math.cos(4 * (t + phase)) + a9 * Math.cos(9 * (t + phase)));
            float x = cx + (float) (rr * Math.cos(t)), y = cy + (float) (rr * Math.sin(t));
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        path.close();
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }
}
