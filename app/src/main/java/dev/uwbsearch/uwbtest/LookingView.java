package dev.uwbsearch.uwbtest;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.view.View;

/**
 * Phone "looking for your watch" visual, Material 3 Expressive style: a rotating scalloped
 * "cookie" shape whose lobes breathe on a spring, a softer counter-rotating clover behind it,
 * and radar-like ripples. The distance sits in the middle. Accent color follows the trend.
 */
public class LookingView extends View {

    private final boolean dark;
    private final Spring scale = new Spring(0.3f, 170f, 0.40f);
    private final Spring lobes = new Spring(0.10f, 40f, 0.30f);
    private float time, rot;
    private long lastFrame;
    private int color, targetColor;
    private boolean searching = true;
    private String number = "", unit = "";

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint numberPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint unitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    public LookingView(Context c, boolean dark) {
        super(c);
        this.dark = dark;
        color = targetColor = Palette.accent(Trend.State.NONE, dark);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeCap(Paint.Cap.ROUND);
        Ui.font(numberPaint, Ui.W_DISPLAY);
        Ui.font(unitPaint, Ui.W_LABEL);
        scale.target = 1f;
    }

    void setAccent(int c) {
        if (c != targetColor) pop(1.4f);
        targetColor = c;
    }

    void setDistance(String number, String unit) {
        if (searching && !number.isEmpty()) pop(2.0f);
        searching = number.isEmpty();
        this.number = number;
        this.unit = unit;
    }

    void pop(float strength) {
        scale.velocity += strength;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        long now = SystemClock.uptimeMillis();
        float dt = lastFrame == 0 ? 1f / 60f : Math.min((now - lastFrame) / 1000f, 0.05f);
        lastFrame = now;
        time += dt;
        rot += dt * (searching ? 0.9f : 0.35f);
        // Lobes swell and relax; the spring makes each swell overshoot a little.
        lobes.target = searching ? 0.11f + 0.05f * (float) Math.sin(time * 2.2f)
                : 0.06f + 0.025f * (float) Math.sin(time * 1.4f);
        lobes.step(dt);
        scale.step(dt);
        color = Palette.lerp(color, targetColor, 1f - (float) Math.exp(-dt * 6f));

        float w = getWidth(), h = getHeight(), cx = w / 2f, cy = h / 2f;
        float base = Math.min(w, h) * 0.27f;
        float r = base * Math.max(0.05f, scale.value);

        // Ripples
        for (int k = 0; k < 3; k++) {
            float phase = ((time / 2.6f) + k / 3f) % 1f;
            ring.setColor(Palette.withAlpha(color, 0.34f * (1f - phase)));
            ring.setStrokeWidth(base * 0.045f * (1f - 0.5f * phase));
            canvas.drawCircle(cx, cy, base * (1.08f + phase * 0.75f), ring);
        }

        // Soft clover behind, counter-rotating
        fill.setColor(Palette.withAlpha(color, dark ? 0.28f : 0.22f));
        shape(canvas, cx, cy, r * 1.10f, 4, 0.09f, -rot * 0.6f);
        // Main cookie
        fill.setColor(color);
        shape(canvas, cx, cy, r, 9, lobes.value * 0.55f, rot);

        // Distance in the middle
        int on = Palette.onAccent(dark);
        String num = number.isEmpty() ? "···" : number;
        numberPaint.setTextSize(r * 0.62f);
        unitPaint.setTextSize(r * 0.26f);
        numberPaint.setColor(on);
        unitPaint.setColor(on);
        float nw = numberPaint.measureText(num), uw = number.isEmpty() ? 0 : unitPaint.measureText(unit);
        float gap = number.isEmpty() ? 0 : r * 0.04f, total = nw + gap + uw;
        float baseline = cy + numberPaint.getTextSize() * 0.36f;
        canvas.drawText(num, cx - total / 2f, baseline, numberPaint);
        if (!number.isEmpty()) canvas.drawText(unit, cx - total / 2f + nw + gap, baseline, unitPaint);

        postInvalidateOnAnimation();
    }

    /** Polar wave shape: r(θ) = R(1 + a·cos(nθ)), i.e. the scalloped Material "cookie". */
    private void shape(Canvas canvas, float cx, float cy, float radius, int n, float amp, float phase) {
        path.rewind();
        int steps = 240;
        for (int i = 0; i <= steps; i++) {
            double t = 2 * Math.PI * i / steps;
            double rr = radius * (1 + amp * Math.cos(n * (t + phase)));
            float x = cx + (float) (rr * Math.cos(t)), y = cy + (float) (rr * Math.sin(t));
            if (i == 0) path.moveTo(x, y); else path.lineTo(x, y);
        }
        path.close();
        canvas.drawPath(path, fill);
    }
}
