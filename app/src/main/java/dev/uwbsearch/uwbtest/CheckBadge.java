package dev.uwbsearch.uwbtest;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.view.View;

/**
 * Phone setup: a calm tonal "done" badge (container circle with a drawn check), replacing the
 * old bright green circle with a font check mark. When a permission is granted while the screen
 * is open, the badge grows in on a spring and the check draws itself.
 */
final class CheckBadge extends View {

    private final Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint check = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path full = new Path(), part = new Path();
    private final PathMeasure measure = new PathMeasure();
    private float draw = 1f; // 0..1 how much of the check is drawn

    CheckBadge(Context c, int container, int onContainer) {
        super(c);
        bg.setColor(container);
        check.setColor(onContainer);
        check.setStyle(Paint.Style.STROKE);
        check.setStrokeWidth(Ui.dp(c, 2));
        check.setStrokeCap(Paint.Cap.ROUND);
        check.setStrokeJoin(Paint.Join.ROUND);
        setContentDescription("Allowed");
        setVisibility(GONE);
    }

    /** Shows the badge; animated = grow in + draw the check (just granted). */
    void show(boolean animated) {
        animate().cancel();
        setVisibility(VISIBLE);
        if (!animated || !Motion.on()) {
            setScaleX(1f);
            setScaleY(1f);
            setAlpha(1f);
            draw = 1f;
            invalidate();
            return;
        }
        setScaleX(0.6f);
        setScaleY(0.6f);
        setAlpha(0f);
        draw = 0f;
        animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(80)
                .setDuration(Motion.SPATIAL_DEFAULT.durationMs + 100)
                .setInterpolator(new Ui.SpringInterpolator(Motion.SPATIAL_DEFAULT)).start();
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setStartDelay(200);
        a.setDuration(250);
        a.setInterpolator(Motion.EMPHASIZED);
        a.addUpdateListener(an -> { draw = (float) an.getAnimatedValue(); invalidate(); });
        a.start();
    }

    void hide() {
        animate().cancel();
        setVisibility(GONE);
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight(), r = Math.min(w, h) / 2f;
        c.drawCircle(w / 2f, h / 2f, r, bg);
        // 14 dp check centered in the 32 dp circle
        float s = r * (14f / 32f);
        float cx = w / 2f, cy = h / 2f;
        full.rewind();
        full.moveTo(cx - s, cy + s * 0.05f);
        full.lineTo(cx - s * 0.3f, cy + s * 0.72f);
        full.lineTo(cx + s, cy - s * 0.62f);
        if (draw >= 1f) {
            c.drawPath(full, check);
        } else if (draw > 0f) {
            measure.setPath(full, false);
            float len = 0f;
            do { len += measure.getLength(); } while (measure.nextContour());
            measure.setPath(full, false);
            part.rewind();
            measure.getSegment(0, len * draw, part, true);
            c.drawPath(part, check);
        }
    }
}
