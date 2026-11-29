package dev.uwbsearch.uwbtest;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.util.Log;

/**
 * App colors. They follow the WATCH's color theme (Wear OS dynamic color, set by the watch face
 * theme): the watch reads its system primary color as the "seed", and sends it to the phone in the
 * start message, so both devices show the same colors.
 *  - neutral (idle / searching / steady) = the theme's primary color itself
 *  - closer (green) / further (coral) keep their meaning but are harmonized toward the theme hue
 *    (Material 3 style: hue shifted at most 15° toward the seed)
 *  - text on accents = a very dark tone of the theme hue
 * With no seed, the original Material blue palette is used.
 * Material 3 tonal values: "80" tones on dark surfaces, "40" tones on light surfaces.
 */
final class Palette {
    // default dark surfaces (watch is always dark)
    private static final int NEUTRAL_DARK = 0xFFA8C7FA; // blue 80
    private static final int CLOSER_DARK = 0xFF6DD58C;  // green 80
    private static final int FURTHER_DARK = 0xFFFFB4A1; // coral 80
    private static final int ON_ACCENT_DARK = 0xFF0E1A2B;

    // default light surfaces (phone in light mode)
    private static final int NEUTRAL_LIGHT = 0xFF0B57D0; // blue 40
    private static final int CLOSER_LIGHT = 0xFF146C2E;  // green 40
    private static final int FURTHER_LIGHT = 0xFFB3261E; // coral/red 40
    private static final int ON_ACCENT_LIGHT = 0xFFFFFFFF;

    private static final float MAX_HARMONIZE_DEG = 15f;

    /** Theme seed (an 80-tone primary color, as on dark surfaces); 0 = default palette. */
    private static volatile int seed;

    static void setSeed(int c) {
        if (c != seed) Log.i(RangingRunner.TAG, String.format("theme seed=#%08X", c));
        seed = c;
    }

    static int seed() {
        return seed;
    }

    private static final String PREFS = "palette", KEY_SEED = "watch_seed", KEY_SENT = "sent_seed";

    /** Phone: remembers the watch's theme color so every phone screen uses it, search or not. */
    static void rememberSeed(Context c, int s) {
        setSeed(s);
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_SEED, s).apply();
    }

    /** Phone: loads the watch's theme color saved by the last start or theme message. */
    static void loadRememberedSeed(Context c) {
        setSeed(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_SEED, seed));
    }

    /** Watch: sends its theme color to the phone when it differs from what the phone last got. */
    static void sendSeedIfChanged(Context c) {
        android.content.SharedPreferences p = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        int s = seed;
        if (s == 0 || (p.contains(KEY_SENT) && p.getInt(KEY_SENT, 0) == s)) return;
        Messages.sendToAll(c, Messages.PATH_THEME, Messages.intBytes(s), new Messages.SendResult() {
            @Override public void onSent(int nodes) { p.edit().putInt(KEY_SENT, s).apply(); }
            @Override public void onError(String error) { Messages.IGNORE.onError(error); }
        });
    }

    /** The device's own dynamic primary color (dark-theme tone), or 0 if unavailable. */
    static int systemSeed(Context c) {
        try {
            return c.getColor(android.R.color.system_primary_dark);
        } catch (Exception e) {
            return 0;
        }
    }

    static boolean isDark(Context c) {
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    static int accent(Trend.State s, boolean dark) {
        int s0 = seed;
        switch (s) {
            case CLOSER:
                return s0 == 0 ? (dark ? CLOSER_DARK : CLOSER_LIGHT)
                        : harmonize(dark ? CLOSER_DARK : CLOSER_LIGHT, hue(s0));
            case FURTHER:
                return s0 == 0 ? (dark ? FURTHER_DARK : FURTHER_LIGHT)
                        : harmonize(dark ? FURTHER_DARK : FURTHER_LIGHT, hue(s0));
            default:
                if (s0 == 0) return dark ? NEUTRAL_DARK : NEUTRAL_LIGHT;
                return dark ? (0xFF000000 | s0) : withHue(NEUTRAL_LIGHT, hue(s0), saturation(s0));
        }
    }

    /** The neutral accent (idle / searching / steady). */
    static int neutral(boolean dark) {
        return accent(Trend.State.NONE, dark);
    }

    static int onAccent(boolean dark) {
        if (!dark) return ON_ACCENT_LIGHT;
        int s0 = seed;
        return s0 == 0 ? ON_ACCENT_DARK : withHue(ON_ACCENT_DARK, hue(s0), saturation(s0));
    }

    static int background(boolean dark) {
        return dark ? 0xFF111318 : 0xFFF8F9FF;
    }

    static int surfaceContainer(boolean dark) {
        return dark ? 0xFF1E2025 : 0xFFECEEF4;
    }

    static int surfaceContainerHighest(boolean dark) {
        return dark ? 0xFF33353A : 0xFFE1E2E8;
    }

    static int outline(boolean dark) {
        return dark ? 0xFF8E9099 : 0xFF74777F;
    }

    static int onSurface(boolean dark) {
        return dark ? 0xFFE2E2E9 : 0xFF191C20;
    }

    static int onSurfaceVariant(boolean dark) {
        return dark ? 0xFFC4C6D0 : 0xFF44474E;
    }

    // ---------------- color math ----------------

    private static float hue(int c) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        return hsv[0];
    }

    private static float saturation(int c) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        return hsv[1];
    }

    /** Keeps `style`'s brightness, takes the seed's hue; low-saturation (grey) seeds stay grey. */
    private static int withHue(int style, float hue, float seedSaturation) {
        float[] hsv = new float[3];
        Color.colorToHSV(style, hsv);
        hsv[0] = hue;
        if (seedSaturation < 0.12f) hsv[1] = Math.min(hsv[1], seedSaturation * 2f);
        return Color.HSVToColor(Color.alpha(style), hsv);
    }

    /** Rotates `c`'s hue toward `towardHue` by half the difference, at most 15°. */
    private static int harmonize(int c, float towardHue) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        float diff = ((towardHue - hsv[0] + 540f) % 360f) - 180f; // signed, -180..180
        float shift = Math.signum(diff) * Math.min(Math.abs(diff) * 0.5f, MAX_HARMONIZE_DEG);
        hsv[0] = (hsv[0] + shift + 360f) % 360f;
        return Color.HSVToColor(Color.alpha(c), hsv);
    }

    /** Linear ARGB blend, t in [0,1]. */
    static int lerp(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int aa = a >>> 24, ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int ba = b >>> 24, br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return ((int) (aa + (ba - aa) * t) << 24) | ((int) (ar + (br - ar) * t) << 16)
                | ((int) (ag + (bg - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
    }

    /** Multiplies RGB by s (s > 1 blends toward white). */
    static int shade(int c, float s) {
        int a = c >>> 24, r = (c >> 16) & 0xFF, g = (c >> 8) & 0xFF, b = c & 0xFF;
        if (s <= 1f) {
            r = (int) (r * s); g = (int) (g * s); b = (int) (b * s);
        } else {
            float w = Math.min(1f, s - 1f);
            r = (int) (r + (255 - r) * w); g = (int) (g + (255 - g) * w); b = (int) (b + (255 - b) * w);
        }
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    static int withAlpha(int c, float alpha) {
        return ((int) (Math.max(0f, Math.min(1f, alpha)) * 255) << 24) | (c & 0xFFFFFF);
    }

    private Palette() { }
}
