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
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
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
     * Fully rounded pill button. On press it squishes and its corners tighten (shape morph);
     * on release it springs back with an overshoot.
     */
    @SuppressLint("ClickableViewAccessibility")
    static TextView pill(Context c, String label, int bg, int fg, Runnable onClick) {
        TextView b = text(c, label, 16, W_LABEL, fg);
        b.setGravity(Gravity.CENTER);
        int padH = dp(c, 28), padV = dp(c, 14);
        b.setPadding(padH, padV, padH, padV);
        b.setMinHeight(dp(c, 52));
        GradientDrawable shape = rounded(bg, dp(c, 100));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(Palette.withAlpha(fg, 0.18f)), shape, null));
        b.setClickable(true);
        b.setFocusable(true);
        b.setOnClickListener(v -> onClick.run());
        b.setOnTouchListener((v, e) -> {
            float full = v.getHeight() / 2f, pressed = v.getHeight() * 0.26f;
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                v.animate().scaleX(0.94f).scaleY(0.94f).setDuration(110)
                        .setInterpolator(new DecelerateInterpolator()).start();
                morph(shape, full, pressed, 140, new DecelerateInterpolator());
            } else if (e.getActionMasked() == MotionEvent.ACTION_UP
                    || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                v.animate().scaleX(1f).scaleY(1f).setDuration(420)
                        .setInterpolator(new OvershootInterpolator(4f)).start();
                morph(shape, pressed, full, 420, new OvershootInterpolator(2.5f));
            }
            return false;
        });
        return b;
    }

    static void setPillColors(TextView b, int bg, int fg) {
        b.setTextColor(fg);
        if (b.getBackground() instanceof RippleDrawable) {
            RippleDrawable r = (RippleDrawable) b.getBackground();
            if (r.getDrawable(0) instanceof GradientDrawable) ((GradientDrawable) r.getDrawable(0)).setColor(bg);
            r.setColor(ColorStateList.valueOf(Palette.withAlpha(fg, 0.18f)));
        }
    }

    private static void morph(GradientDrawable d, float from, float to, long ms, android.animation.TimeInterpolator in) {
        ValueAnimator a = ValueAnimator.ofFloat(from, to);
        a.setDuration(ms);
        a.setInterpolator(in);
        a.addUpdateListener(an -> d.setCornerRadius(Math.max(0f, (float) an.getAnimatedValue())));
        a.start();
    }

    /** Springy entrance: rise + fade + slight scale, staggered by index. */
    static void enter(View v, int index) {
        v.setAlpha(0f);
        v.setTranslationY(dp(v.getContext(), 24));
        v.setScaleX(0.96f);
        v.setScaleY(0.96f);
        v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setStartDelay(60L * index).setDuration(520)
                .setInterpolator(new OvershootInterpolator(1.4f)).start();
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
