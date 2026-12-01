package dev.uwbsearch.uwbtest;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.view.View;

/**
 * Phone visual, matching the watch: a scalloped "cookie" in the theme's container color with a
 * thin bright rim and the distance in the middle. Calm by design: the shape is still, one slow
 * radar ring shows only while waiting for the first reading, colors fade between closer
 * (green) / further (coral), and the view stops drawing once everything has settled.
 * In static mode (setup screen hero) it's just the shape and its ring, no text.
 */
public class LookingView extends View {

    private final boolean dark;
    private boolean isStatic;
    private final Spring scale = new Spring(0.85f, Motion.SPATIAL_DEFAULT);
    private final Spring alpha = new Spring(0f, Motion.EFFECTS_SLOW);
    private final Spring display = new Spring(0f, Motion.TRACK);
    private final Spring numA = new Spring(0f, Motion.EFFECTS);
    private final Spring dotsA = new Spring(1f, Motion.EFFECTS);
    private final Spring rippleA = new Spring(1f, Motion.EFFECTS_SLOW);
    private final Spring[] springs = {scale, alpha, display, numA, dotsA, rippleA};
    private final ColorFade fillColor, onColor, accentColor;
    private Trend.State state = Trend.State.NONE;
    private boolean hasDistance, shownInteger;
    private double shownValue = Double.NaN;
    private String shownText = "";
    private long lastFrame, rippleStart = SystemClock.uptimeMillis();

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint numberPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint unitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float dp;

    public LookingView(Context c, boolean dark) {
        super(c);
        this.dark = dark;
        dp = c.getResources().getDisplayMetrics().density;
        ring.setStyle(Paint.Style.STROKE);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(1.5f * dp);
        Ui.font(numberPaint, Ui.W_DISPLAY);
        numberPaint.setFontFeatureSettings("'tnum'");
        Ui.font(unitPaint, Ui.W_LABEL);
        fillColor = new ColorFade(Palette.container(state, dark), Motion.EFFECTS_SLOW);
        onColor = new ColorFade(Palette.onContainer(state, dark), Motion.EFFECTS_SLOW);
        accentColor = new ColorFade(Palette.accent(state, dark), Motion.EFFECTS_SLOW);
        scale.target = 1f;
        alpha.target = 1f;
    }

    /** Setup-screen hero: no text, no ripple; still once it has entered. */
    void setStatic(boolean s) {
        isStatic = s;
        rippleA.target = 0f;
        rippleA.snap();
        dotsA.target = 0f;
        dotsA.snap();
        invalidate();
    }

    void setState(Trend.State s) {
        state = s;
        fillColor.set(Palette.container(s, dark));
        onColor.set(Palette.onContainer(s, dark));
        accentColor.set(Palette.accent(s, dark));
        invalidate();
    }

    /** Live distance in meters. */
    void setDistance(double m) {
        if (!hasDistance) {
            hasDistance = true;
            display.value = display.target = (float) m;
            display.velocity = 0f;
            shownValue = Double.NaN;
            numA.target = 1f;
            dotsA.target = 0f;
            rippleA.target = 0f;
        }
        display.target = (float) m;
        invalidate();
    }

    /** Back to "waiting": no number, the radar ring returns. */
    void clearDistance() {
        hasDistance = false;
        numA.target = 0f;
        dotsA.target = isStatic ? 0f : 1f;
        rippleA.target = isStatic ? 0f : 1f;
        rippleStart = SystemClock.uptimeMillis();
        setState(Trend.State.NONE);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        long now = SystemClock.uptimeMillis();
        float dt = lastFrame == 0 ? 1f / 60f : Math.min((now - lastFrame) / 1000f, 0.05f);
        lastFrame = now;
        for (Spring s : springs) s.step(dt);
        fillColor.step(dt);
        onColor.step(dt);
        accentColor.step(dt);

        float w = getWidth(), h = getHeight(), cx = w / 2f, cy = h / 2f;
        float base = Math.min(w, h) * 0.27f;
        float r = base * Math.max(0.05f, scale.value);
        float a = Math.max(0f, Math.min(1f, alpha.value));
        int accent = accentColor.current(), on = onColor.current();

        boolean rippleAlive = false;
        if (rippleA.value > 0.01f && Motion.on()) {
            float t = ((now - rippleStart) / 2400f) % 1f;
            float e = 1f - (1f - t) * (1f - t);
            ring.setStrokeWidth(1.5f * dp);
            ring.setColor(Palette.withAlpha(accent, 0.28f * (1f - t) * rippleA.value * a));
            canvas.drawCircle(cx, cy, r * (1.06f + 0.5f * e), ring);
            rippleAlive = true;
        }
        if (isStatic) { // a quiet ring, like the watch's idle screen and the app icon
            ring.setStrokeWidth(2f * dp);
            ring.setColor(Palette.withAlpha(accent, 0.35f * a));
            canvas.drawCircle(cx, cy, r * 1.24f, ring);
        }

        buildShape(cx, cy, r, 9, 0.06f);
        fill.setColor(Palette.withAlpha(fillColor.current(), a));
        canvas.drawPath(path, fill);
        rim.setColor(Palette.withAlpha(accent, (state == Trend.State.NONE ? 0.55f : 0.9f) * a));
        canvas.save();
        canvas.clipPath(path);
        canvas.drawPath(path, rim); // inner half only = inset hairline
        canvas.restore();

        if (dotsA.value > 0.01f) {
            numberPaint.setTextSize(r * 0.5f);
            numberPaint.setColor(Palette.withAlpha(on, dotsA.value * a));
            float nw = numberPaint.measureText("···");
            canvas.drawText("···", cx - nw / 2f, cy + numberPaint.getTextSize() * 0.2f, numberPaint);
        }
        if (numA.value > 0.01f) {
            updateShownText();
            numberPaint.setTextSize(r * 0.62f);
            unitPaint.setTextSize(r * 0.25f);
            numberPaint.setColor(Palette.withAlpha(on, numA.value * a));
            unitPaint.setColor(Palette.withAlpha(on, numA.value * a));
            float nw = numberPaint.measureText(shownText), uw = unitPaint.measureText("m");
            float gap = r * 0.04f, total = nw + gap + uw;
            float baseline = cy + numberPaint.getTextSize() * 0.36f;
            canvas.drawText(shownText, cx - total / 2f, baseline, numberPaint);
            canvas.drawText("m", cx - total / 2f + nw + gap, baseline, unitPaint);
        }

        boolean moving = rippleAlive || !fillColor.settled() || !onColor.settled() || !accentColor.settled();
        for (Spring s : springs) {
            if (!s.settled(0.0015f)) { moving = true; break; }
        }
        if (moving) {
            boolean onlyRipple = rippleAlive && fillColor.settled() && onColor.settled() && accentColor.settled();
            for (Spring s : springs) if (s != rippleA && !s.settled(0.0015f)) { onlyRipple = false; break; }
            if (onlyRipple) postInvalidateDelayed(33); // 30 fps is plenty for one slow ring
            else postInvalidateOnAnimation();
        } else {
            lastFrame = 0;
        }
    }

    /** 0.1 m steps below 10 m, whole meters above, with hysteresis so digits don't flicker. */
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

    /** Polar wave shape: r(θ) = R(1 + a·cos(nθ)), the scalloped Material "cookie". */
    private void buildShape(float cx, float cy, float radius, int n, float amp) {
        path.rewind();
        int steps = 240;
        for (int i = 0; i <= steps; i++) {
            double t = 2 * Math.PI * i / steps;
            double rr = radius * (1 + amp * Math.cos(n * t - Math.PI / 2));
            float x = cx + (float) (rr * Math.cos(t)), y = cy + (float) (rr * Math.sin(t));
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        path.close();
    }
}
