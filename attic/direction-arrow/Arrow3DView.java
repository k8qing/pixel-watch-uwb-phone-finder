package dev.uwbsearch.uwbtest;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A thick, rounded 3D navigation arrow drawn with a tiny software renderer (extruded mesh,
 * perspective, Lambert shading, painter's sort). It points along a 3D direction in screen
 * coordinates (x right, y up, z toward the viewer), so it shows up/down as well as left/right.
 * Orientation, size and color all move on springs for a bouncy Material 3 Expressive feel.
 */
public class Arrow3DView extends View {

    private static final float HALF_THICKNESS = 0.30f; // model units; arrow is ~2 units long
    /**
     * Which way the arrow's face "wants" to look: mostly at the viewer but tipped down-right,
     * so the extruded side walls are always visible. Only the roll changes - never the
     * pointing direction.
     */
    private static final float[] FACE_HINT = normalize(new float[]{0.40f, -0.62f, 1f});
    private static final float CAMERA = 3.6f;
    private static final float[] LIGHT = normalize(new float[]{-0.35f, 0.55f, 0.76f});

    private final float[][] outline = roundedOutline();

    // Direction springs: underdamped -> overshoot + settle ("bounce").
    private final Spring dirX = new Spring(0.25f, 70f, 0.52f);
    private final Spring dirY = new Spring(1f, 70f, 0.52f);
    private final Spring dirZ = new Spring(0.45f, 70f, 0.52f);
    private final Spring scale = new Spring(0.2f, 180f, 0.42f);
    private final Spring dim = new Spring(0f, 60f, 0.9f); // 1 = no direction (dimmed)

    private boolean hasDirection;
    private boolean idle = true;
    private float time;
    private long lastFrame;
    private int color = Palette.NEUTRAL_DARK, targetColor = Palette.NEUTRAL_DARK;

    private String number = "", unit = "";

    private final Paint face = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint seam = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint numberPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint unitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    public Arrow3DView(Context c) {
        super(c);
        seam.setStyle(Paint.Style.STROKE);
        seam.setStrokeJoin(Paint.Join.ROUND);
        Typeface heavy = Typeface.create(Typeface.create("sans-serif", Typeface.NORMAL), 800, false);
        numberPaint.setTypeface(heavy);
        numberPaint.setTextAlign(Paint.Align.LEFT);
        unitPaint.setTypeface(Typeface.create(Typeface.create("sans-serif", Typeface.NORMAL), 600, false));
        scale.target = 1f;
    }

    // ---------------- public API ----------------

    /** Idle = before a search: arrow floats gently, pointing up-right like the app icon. */
    void setIdle(boolean idle) {
        this.idle = idle;
        if (idle) hasDirection = false;
    }

    /** Direction to the phone in screen coordinates (x right, y up, z toward the viewer). */
    void setDirection(float x, float y, float z) {
        float len = (float) Math.sqrt(x * x + y * y + z * z);
        if (len < 1e-4f) return;
        if (!hasDirection) pop(1.6f);
        hasDirection = true;
        dirX.target = x / len;
        dirY.target = y / len;
        dirZ.target = z / len;
    }

    void clearDirection() {
        hasDirection = false;
    }

    void setAccent(int c) {
        if (c != targetColor) pop(1.2f);
        targetColor = c;
    }

    /** A springy size kick. */
    void pop(float strength) {
        scale.velocity += strength;
    }

    void setDistance(String number, String unit) {
        this.number = number;
        this.unit = unit;
    }

    // ---------------- rendering ----------------

    @Override
    protected void onDraw(Canvas canvas) {
        long now = SystemClock.uptimeMillis();
        float dt = lastFrame == 0 ? 1f / 60f : Math.min((now - lastFrame) / 1000f, 0.05f);
        lastFrame = now;
        time += dt;

        if (!hasDirection) {
            // Searching / idle: drift gently, tipped toward the viewer, breathing.
            float sway = idle ? 0.18f : 0.32f;
            dirX.target = (idle ? 0.55f : 0f) + sway * (float) Math.sin(time * 1.1f);
            dirY.target = 1f;
            dirZ.target = 0.55f + 0.12f * (float) Math.sin(time * 0.7f);
            scale.target = 1f + 0.035f * (float) Math.sin(time * 2.4f);
        } else {
            scale.target = 1f;
        }
        dim.target = (!hasDirection && !idle) ? 1f : 0f;
        dirX.step(dt); dirY.step(dt); dirZ.step(dt); scale.step(dt); dim.step(dt);
        color = Palette.lerp(color, targetColor, 1f - (float) Math.exp(-dt * 7f));

        float w = getWidth(), h = getHeight();
        float cx = w / 2f, cy = h / 2f;
        float size = Math.min(w, h) * 0.215f * Math.max(0.05f, scale.value);
        int base = Palette.lerp(color, 0xFF5E6470, 0.35f * clamp01(dim.value));

        // Soft accent glow behind the arrow.
        float gr = Math.min(w, h) * 0.46f;
        glow.setShader(new RadialGradient(cx, cy, gr,
                new int[]{Palette.withAlpha(base, 0.30f), Palette.withAlpha(base, 0f)},
                null, Shader.TileMode.CLAMP));
        canvas.drawCircle(cx, cy, gr, glow);

        // Orthonormal basis: model +Y -> forward, model +Z -> as close to FACE_HINT as possible.
        float[] f = normalize(new float[]{dirX.value, dirY.value, dirZ.value});
        float[] n = sub(FACE_HINT, mul(f, dot(f, FACE_HINT)));
        if (length(n) < 0.12f) n = sub(new float[]{0, 1, 0}, mul(f, f[1]));
        n = normalize(n);
        float[] r = cross(f, n);

        int count = outline.length;
        float[][] top = new float[count][], bottom = new float[count][];
        float[][] topS = new float[count][], bottomS = new float[count][];
        for (int i = 0; i < count; i++) {
            top[i] = toWorld(r, f, n, outline[i][0], outline[i][1], HALF_THICKNESS);
            bottom[i] = toWorld(r, f, n, outline[i][0], outline[i][1], -HALF_THICKNESS);
            topS[i] = project(top[i], cx, cy, size);
            bottomS[i] = project(bottom[i], cx, cy, size);
        }

        List<Face> faces = new ArrayList<>();
        faces.add(new Face(topS, avgZ(top), n, true));
        faces.add(new Face(reverse(bottomS), avgZ(bottom), mul(n, -1), false));
        for (int i = 0; i < count; i++) {
            int j = (i + 1) % count;
            float ex = outline[j][0] - outline[i][0], ey = outline[j][1] - outline[i][1];
            float[] mn = normalize(new float[]{ey, -ex, 0}); // outward normal (CCW outline)
            float[] wn = add(mul(r, mn[0]), mul(f, mn[1]));
            float z = (top[i][2] + top[j][2] + bottom[i][2] + bottom[j][2]) / 4f;
            faces.add(new Face(new float[][]{topS[i], topS[j], bottomS[j], bottomS[i]}, z, wn, false));
        }
        Collections.sort(faces, (a, b) -> Float.compare(a.depth, b.depth));

        seam.setStrokeWidth(Math.max(1f, size * 0.012f));
        for (Face fc : faces) {
            if (fc.normal[2] < 0.01f) continue; // back-facing
            float lambert = Math.max(0f, dot(fc.normal, LIGHT));
            // Face bright and slightly lit toward white; walls clearly darker so thickness reads.
            float s = fc.isTop ? 0.80f + 0.42f * lambert : 0.22f + 0.40f * lambert;
            int c = Palette.shade(base, s);
            fill(canvas, fc.points, c);
        }

        drawDistance(canvas, n, r, f, cx, cy, size);
        postInvalidateOnAnimation();
    }

    private void drawDistance(Canvas canvas, float[] n, float[] r, float[] f,
                              float cx, float cy, float size) {
        if (number.isEmpty()) return;
        boolean onFace = n[2] > 0.35f;
        float numSize = size * 0.40f, unitSize = size * 0.20f;
        numberPaint.setTextSize(numSize);
        unitPaint.setTextSize(unitSize);
        float nw = numberPaint.measureText(number), uw = unitPaint.measureText(unit);
        float gap = unitSize * 0.12f, total = nw + gap + uw;

        float tx, ty;
        int textColor;
        if (onFace) {
            // Sit on the arrow's top face, a little behind the center (where it's widest).
            float[] p = project(toWorld(r, f, n, 0f, -0.18f, HALF_THICKNESS), cx, cy, size);
            tx = p[0];
            ty = p[1];
            textColor = Palette.ON_ACCENT_DARK;
        } else {
            tx = cx;
            ty = cy + size * 1.25f;
            textColor = color;
        }
        float baseline = ty + numSize * 0.36f;
        numberPaint.setColor(textColor);
        unitPaint.setColor(textColor);
        canvas.drawText(number, tx - total / 2f, baseline, numberPaint);
        canvas.drawText(unit, tx - total / 2f + nw + gap, baseline, unitPaint);
    }

    private void fill(Canvas canvas, float[][] pts, int c) {
        path.rewind();
        path.moveTo(pts[0][0], pts[0][1]);
        for (int i = 1; i < pts.length; i++) path.lineTo(pts[i][0], pts[i][1]);
        path.close();
        face.setColor(c);
        canvas.drawPath(path, face);
        seam.setColor(c); // hides hairline gaps between adjacent faces
        canvas.drawPath(path, seam);
    }

    private static final class Face {
        final float[][] points;
        final float depth;
        final float[] normal;
        final boolean isTop;

        Face(float[][] points, float depth, float[] normal, boolean isTop) {
            this.points = points; this.depth = depth; this.normal = normal; this.isTop = isTop;
        }
    }

    // ---------------- geometry ----------------

    /** Fat navigation arrow pointing +Y, CCW, corners rounded. */
    private static float[][] roundedOutline() {
        float[][] v = {
                {0f, 1.0f},       // tip
                {-0.86f, -0.80f}, // left wing
                {0f, -0.40f},     // notch
                {0.86f, -0.80f},  // right wing
        };
        float[] radius = {0.16f, 0.16f, 0.22f, 0.16f};
        List<float[]> pts = new ArrayList<>();
        int segs = 6;
        for (int i = 0; i < v.length; i++) {
            float[] p = v[(i + v.length - 1) % v.length], c = v[i], nx = v[(i + 1) % v.length];
            float[] a = towards(c, p, radius[i]), b = towards(c, nx, radius[i]);
            for (int s = 0; s <= segs; s++) {
                float t = s / (float) segs, u = 1 - t;
                pts.add(new float[]{
                        u * u * a[0] + 2 * u * t * c[0] + t * t * b[0],
                        u * u * a[1] + 2 * u * t * c[1] + t * t * b[1] - 0.06f}); // recenter
            }
        }
        return pts.toArray(new float[0][]);
    }

    private static float[] towards(float[] from, float[] to, float dist) {
        float dx = to[0] - from[0], dy = to[1] - from[1];
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        float k = Math.min(dist, len * 0.45f) / len;
        return new float[]{from[0] + dx * k, from[1] + dy * k};
    }

    private static float[] toWorld(float[] r, float[] f, float[] n, float x, float y, float z) {
        return new float[]{
                r[0] * x + f[0] * y + n[0] * z,
                r[1] * x + f[1] * y + n[1] * z,
                r[2] * x + f[2] * y + n[2] * z};
    }

    private static float[] project(float[] p, float cx, float cy, float size) {
        float k = CAMERA / (CAMERA - p[2]);
        return new float[]{cx + size * p[0] * k, cy - size * p[1] * k};
    }

    private static float avgZ(float[][] pts) {
        float s = 0;
        for (float[] p : pts) s += p[2];
        return s / pts.length;
    }

    private static float[][] reverse(float[][] a) {
        float[][] b = new float[a.length][];
        for (int i = 0; i < a.length; i++) b[i] = a[a.length - 1 - i];
        return b;
    }

    private static float[] normalize(float[] v) {
        float l = length(v);
        return l < 1e-6f ? new float[]{0, 1, 0} : new float[]{v[0] / l, v[1] / l, v[2] / l};
    }

    private static float length(float[] v) {
        return (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
    }

    private static float[] cross(float[] a, float[] b) {
        return new float[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    private static float dot(float[] a, float[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static float[] mul(float[] a, float s) {
        return new float[]{a[0] * s, a[1] * s, a[2] * s};
    }

    private static float[] add(float[] a, float[] b) {
        return new float[]{a[0] + b[0], a[1] + b[1], a[2] + b[2]};
    }

    private static float[] sub(float[] a, float[] b) {
        return new float[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    private static float clamp01(float v) {
        return Math.max(0f, Math.min(1f, v));
    }
}
