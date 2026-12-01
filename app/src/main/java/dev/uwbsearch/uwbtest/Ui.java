package dev.uwbsearch.uwbtest;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.widget.TextView;

/** Small Material 3 Expressive-style helpers built on plain Views (no extra libraries). */
final class Ui {

    static int dp(Context c, float v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    // ---- Type: one family everywhere (app on both devices + the tile) ----
    /** Google Sans Flex: the Wear OS / Pixel system font; variable, with a roundness axis. */
    static final String FONT_FAMILY = "google-sans-flex";
    /** Fully rounded terminals - the soft Material 3 Expressive look. */
    static final int ROUNDNESS = 100;
    static final int W_DISPLAY = 700; // big numbers, headlines
    static final int W_LABEL = 600;   // buttons, "Find phone"
    static final int W_BODY = 500;    // status / supporting text

    static Typeface weight(int w) {
        return Typeface.create(Typeface.create(FONT_FAMILY, Typeface.NORMAL), w, false);
    }

    private static String variation(int w) {
        return "'wght' " + w + ", 'ROND' " + ROUNDNESS;
    }

    /** Applies the app font at a weight, rounded, to a Paint (custom-drawn text). */
    static void font(android.graphics.Paint p, int w) {
        p.setTypeface(weight(w));
        p.setFontVariationSettings(variation(w));
    }

    static TextView text(Context c, String s, float sp, int weight, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(weight(weight));
        t.setFontVariationSettings(variation(weight));
        t.setTextColor(color);
        return t;
    }

    static GradientDrawable rounded(int color, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        return d;
    }

    /**
     * Fully rounded pill button. On press it squishes slightly and its corners tighten (shape
     * morph); on release it settles back on a spring with one small bounce - no rubbery overshoot.
     */
    @SuppressLint("ClickableViewAccessibility")
    static TextView pill(Context c, String label, int bg, int fg, Runnable onClick) {
        TextView b = text(c, label, 16, W_LABEL, fg);
        b.setGravity(Gravity.CENTER);
        int padH = dp(c, 28), padV = dp(c, 14);
        b.setPadding(padH, padV, padH, padV);
        b.setMinHeight(dp(c, 52));
        GradientDrawable shape = rounded(bg, dp(c, 100));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(Palette.withAlpha(fg, 0.12f)), shape, null));
        b.setTag(new int[]{bg, fg});
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnClickListener(v -> onClick.run());
        b.setOnTouchListener((v, e) -> {
            float full = v.getHeight() / 2f, pressed = v.getHeight() * 0.3f;
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(120)
                        .setInterpolator(Motion.EMPHASIZED).start();
                morph(shape, shape.getCornerRadius(), pressed, 140, Motion.EMPHASIZED);
            } else if (e.getActionMasked() == MotionEvent.ACTION_UP
                    || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                v.animate().scaleX(1f).scaleY(1f).setDuration(Motion.SPATIAL_FAST.durationMs + 100)
                        .setInterpolator(new SpringInterpolator(Motion.SPATIAL_FAST)).start();
                morph(shape, shape.getCornerRadius(), full, Motion.SPATIAL_DEFAULT.durationMs, Motion.EMPHASIZED);
            }
            return false;
        });
        return b;
    }

    /** Recolors a pill with a short fade (instant when animations are off). */
    static void setPillColors(TextView b, int bg, int fg) {
        if (!(b.getBackground() instanceof RippleDrawable)) return;
        RippleDrawable r = (RippleDrawable) b.getBackground();
        if (!(r.getDrawable(0) instanceof GradientDrawable)) return;
        GradientDrawable d = (GradientDrawable) r.getDrawable(0);
        int[] cur = b.getTag() instanceof int[] ? (int[]) b.getTag() : new int[]{bg, fg};
        int fromBg = cur[0], fromFg = cur[1];
        b.setTag(new int[]{bg, fg});
        r.setColor(ColorStateList.valueOf(Palette.withAlpha(fg, 0.12f)));
        if (!Motion.on() || (fromBg == bg && fromFg == fg)) {
            d.setColor(bg);
            b.setTextColor(fg);
            return;
        }
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(Motion.EFFECTS.durationMs + 50);
        a.addUpdateListener(an -> {
            float t = (float) an.getAnimatedValue();
            d.setColor(Palette.lerp(fromBg, bg, t));
            b.setTextColor(Palette.lerp(fromFg, fg, t));
        });
        a.start();
    }

    private static void morph(GradientDrawable d, float from, float to, long ms, android.animation.TimeInterpolator in) {
        if (!Motion.on()) { d.setCornerRadius(to); return; }
        ValueAnimator a = ValueAnimator.ofFloat(from, to);
        a.setDuration(ms);
        a.setInterpolator(in);
        a.addUpdateListener(an -> d.setCornerRadius(Math.max(0f, (float) an.getAnimatedValue())));
        a.start();
    }

    /** Entrance for lists: rise 16 dp + fade, staggered 40 ms by index. */
    static void enter(View v, int index) {
        enter(v, 40L * index, 16);
    }

    /** Entrance after delayMs: rise dyDp + fade, on the default spatial spring. */
    static void enter(View v, long delayMs, int dyDp) {
        if (!Motion.on()) {
            v.setAlpha(1f);
            v.setTranslationY(0f);
            return;
        }
        v.setAlpha(0f);
        v.setTranslationY(dp(v.getContext(), dyDp));
        v.animate().alpha(1f).translationY(0f)
                .setStartDelay(delayMs).setDuration(Motion.SPATIAL_DEFAULT.durationMs)
                .setInterpolator(Motion.EMPHASIZED).start();
    }

    /** A damped-spring curve as a TimeInterpolator (for View.animate()). */
    static final class SpringInterpolator implements android.animation.TimeInterpolator {
        private final float[] table = new float[101];

        SpringInterpolator(Motion.Token t) {
            Spring s = new Spring(0f, t);
            s.target = 1f;
            float total = (t.durationMs + 100) / 1000f, dt = total / 100f;
            for (int i = 0; i <= 100; i++) {
                table[i] = s.value;
                stepRaw(s, dt);
            }
            table[100] = 1f;
        }

        private static void stepRaw(Spring s, float dt) {
            // Spring.step snaps when animations are off; the table must still be a real curve.
            boolean on = Motion.on();
            if (on) s.step(dt); else s.snap();
        }

        @Override
        public float getInterpolation(float x) {
            float p = Math.max(0f, Math.min(1f, x)) * 100f;
            int i = (int) p;
            if (i >= 100) return 1f;
            return table[i] + (table[i + 1] - table[i]) * (p - i);
        }
    }

    /** Pads a root view so content stays clear of the status / navigation bars (edge-to-edge). */
    static void padForSystemBars(View root) {
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets s = insets.getInsets(WindowInsets.Type.systemBars());
            v.setPadding(s.left, s.top, s.right, s.bottom);
            return insets;
        });
    }

    private Ui() { }
}
