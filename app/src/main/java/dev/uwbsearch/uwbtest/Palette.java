package dev.uwbsearch.uwbtest;

import android.content.Context;
import android.content.res.Configuration;
import android.util.Log;
import android.util.SparseIntArray;

/**
 * App colors: a small Material 3-style tonal system generated from the WATCH's theme color.
 *
 * The watch reads its dynamic primary color (system_primary_dark) as the "seed" and sends it to
 * the phone, so both devices match. From the seed's hue and chroma (CIE Lab / LCh) we build:
 *  - P: primary (seed hue)            - idle, steady, searching
 *  - G: green, harmonized toward seed - getting closer
 *  - K: coral, harmonized toward seed - moving away
 *  - N / NV: neutrals tinted with the seed hue at very low chroma - surfaces and text
 * Each family has tones (Lab lightness 0-100). Eye-comfort rule: tone 80 only for small things
 * (buttons, rims, text); big fills use the container tone 30, so the watch never floods the
 * screen with a bright slab.
 */
final class Palette {

    /** Fallback seed when the device has no dynamic color: Material blue 80. */
    private static final int DEFAULT_SEED = 0xFFA8C7FA;
    private static final int GREEN_REF = 0xFF6DD58C;
    private static final int CORAL_REF = 0xFFFFB4A1;
    private static final float MAX_HARMONIZE_DEG = 15f;

    private static final int P = 0, G = 1, K = 2, N = 3, NV = 4;

    /** Theme seed (an 80-tone primary color, as on dark surfaces); 0 = default palette. */
    private static volatile int seed;
    private static float seedHue, seedChroma;
    private static final SparseIntArray cache = new SparseIntArray();
    private static final float GREEN_HUE, GREEN_CHROMA, CORAL_HUE, CORAL_CHROMA;

    static {
        float[] g = lch(GREEN_REF), k = lch(CORAL_REF);
        GREEN_HUE = g[2]; GREEN_CHROMA = g[1];
        CORAL_HUE = k[2]; CORAL_CHROMA = k[1];
        applySeed(DEFAULT_SEED);
    }

    static void setSeed(int c) {
        if (c != seed) Log.i(RangingRunner.TAG, String.format("theme seed=#%08X", c));
        seed = c;
        applySeed(c == 0 ? DEFAULT_SEED : c);
    }

    private static synchronized void applySeed(int c) {
        float[] l = lch(c);
        seedChroma = l[1];
        seedHue = l[2];
        cache.clear();
    }

    static int seed() {
        return seed;
    }

    // ---------------- seed sharing (watch -> phone) ----------------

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

    // ---------------- roles ----------------

    private static int family(Trend.State s) {
        return s == Trend.State.CLOSER ? G : s == Trend.State.FURTHER ? K : P;
    }

    /** Small accents: buttons, rims, status text, slider. Tone 80 dark / 40 light. */
    static int accent(Trend.State s, boolean dark) {
        return tone(family(s), dark ? 80 : 40);
    }

    /** Text/icons on an accent. Tone 20 dark / white light. */
    static int onAccent(Trend.State s, boolean dark) {
        return dark ? tone(family(s), 20) : 0xFFFFFFFF;
    }

    /** Large fills (the watch shape while searching, the phone finder shape). Tone 30 / 90. */
    static int container(Trend.State s, boolean dark) {
        return tone(family(s), dark ? 30 : 90);
    }

    /** Text on a container (the distance). Tone 90 / 10. */
    static int onContainer(Trend.State s, boolean dark) {
        return tone(family(s), dark ? 90 : 10);
    }

    /** The neutral accent (idle / steady). */
    static int neutral(boolean dark) {
        return accent(Trend.State.NONE, dark);
    }

    static int onAccent(boolean dark) {
        return onAccent(Trend.State.NONE, dark);
    }

    static int background(boolean dark) {
        return tone(N, dark ? 6 : 98);
    }

    static int surfaceContainer(boolean dark) {
        return tone(N, dark ? 12 : 94);
    }

    static int surfaceContainerHigh(boolean dark) {
        return tone(N, dark ? 17 : 92);
    }

    static int surfaceContainerHighest(boolean dark) {
        return tone(N, dark ? 22 : 90);
    }

    static int onSurface(boolean dark) {
        return tone(N, dark ? 90 : 10);
    }

    static int onSurfaceVariant(boolean dark) {
        return tone(NV, dark ? 80 : 30);
    }

    static int outline(boolean dark) {
        return tone(N, dark ? 60 : 50);
    }

    // ---------------- tonal generation ----------------

    private static synchronized int tone(int fam, int t) {
        int key = fam * 1000 + t;
        int cached = cache.get(key, 0);
        if (cached != 0) return cached;
        float h, c;
        boolean big = t <= 30 || t >= 90; // container / on-container tones get a little less chroma
        switch (fam) {
            case G:
                h = harmonizeHue(GREEN_HUE, seedHue);
                c = Math.min(GREEN_CHROMA, big ? 32f : 40f);
                break;
            case K:
                h = harmonizeHue(CORAL_HUE, seedHue);
                c = Math.min(CORAL_CHROMA, big ? 32f : 40f);
                break;
            case N:
                h = seedHue;
                c = Math.min(seedChroma, 4f);
                break;
            case NV:
                h = seedHue;
                c = Math.min(seedChroma, 8f);
                break;
            default:
                h = seedHue;
                c = seedChroma < 8f ? seedChroma : Math.max(16f, Math.min(36f, seedChroma));
        }
        int color = fromLch(t, c, h);
        cache.put(key, color);
        return color;
    }

    /** Rotates `hue` toward `toward` by half the difference, at most 15 degrees. */
    private static float harmonizeHue(float hue, float toward) {
        float diff = ((toward - hue + 540f) % 360f) - 180f;
        float shift = Math.signum(diff) * Math.min(Math.abs(diff) * 0.5f, MAX_HARMONIZE_DEG);
        return (hue + shift + 360f) % 360f;
    }

    // ---------------- color math (CIE Lab, D65) ----------------

    private static double toLinear(double c) {
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    private static double toGamma(double c) {
        return c <= 0.0031308 ? 12.92 * c : 1.055 * Math.pow(c, 1 / 2.4) - 0.055;
    }

    private static double f(double t) {
        return t > 0.008856 ? Math.cbrt(t) : 7.787 * t + 16.0 / 116.0;
    }

    private static double finv(double t) {
        double t3 = t * t * t;
        return t3 > 0.008856 ? t3 : (t - 16.0 / 116.0) / 7.787;
    }

    /** sRGB int -> {L, a, b}. */
    private static float[] lab(int argb) {
        double r = toLinear(((argb >> 16) & 0xFF) / 255.0);
        double g = toLinear(((argb >> 8) & 0xFF) / 255.0);
        double b = toLinear((argb & 0xFF) / 255.0);
        double x = (0.4124564 * r + 0.3575761 * g + 0.1804375 * b) / 0.95047;
        double y = 0.2126729 * r + 0.7151522 * g + 0.0721750 * b;
        double z = (0.0193339 * r + 0.1191920 * g + 0.9503041 * b) / 1.08883;
        double fx = f(x), fy = f(y), fz = f(z);
        return new float[]{(float) (116 * fy - 16), (float) (500 * (fx - fy)), (float) (200 * (fy - fz))};
    }

    /** sRGB int -> {L, C, H(deg)}. */
    private static float[] lch(int argb) {
        float[] l = lab(argb);
        float c = (float) Math.hypot(l[1], l[2]);
        float h = (float) Math.toDegrees(Math.atan2(l[2], l[1]));
        return new float[]{l[0], c, (h + 360f) % 360f};
    }

    /** Lab -> linear-light check + sRGB int; returns null when out of gamut (and !clamp). */
    private static Integer fromLab(double L, double a, double b, boolean clamp) {
        double fy = (L + 16) / 116.0, fx = fy + a / 500.0, fz = fy - b / 200.0;
        double x = finv(fx) * 0.95047, y = finv(fy), z = finv(fz) * 1.08883;
        double r = 3.2404542 * x - 1.5371385 * y - 0.4985314 * z;
        double g = -0.9692660 * x + 1.8760108 * y + 0.0415560 * z;
        double bl = 0.0556434 * x - 0.2040259 * y + 1.0572252 * z;
        if (!clamp && (r < -0.001 || r > 1.001 || g < -0.001 || g > 1.001 || bl < -0.001 || bl > 1.001)) {
            return null;
        }
        int ri = (int) Math.round(255 * Math.max(0, Math.min(1, toGamma(Math.max(0, r)))));
        int gi = (int) Math.round(255 * Math.max(0, Math.min(1, toGamma(Math.max(0, g)))));
        int bi = (int) Math.round(255 * Math.max(0, Math.min(1, toGamma(Math.max(0, bl)))));
        return 0xFF000000 | (ri << 16) | (gi << 8) | bi;
    }

    /** Color at Lab lightness L, chroma C, hue H; chroma is reduced until it fits sRGB. */
    private static int fromLch(float L, float C, float H) {
        double hr = Math.toRadians(H);
        for (float c = C; c >= 0; c -= 0.5f) {
            Integer col = fromLab(L, c * Math.cos(hr), c * Math.sin(hr), false);
            if (col != null) return col;
        }
        return fromLab(L, 0, 0, true);
    }

    /** Perceptual blend (Lab), t in [0,1]; no muddy midpoints, lands exactly on b. */
    static int lerp(int a, int b, float t) {
        if (t <= 0f) return a;
        if (t >= 1f || a == b) return b;
        float[] la = lab(a), lb = lab(b);
        int rgb = fromLab(la[0] + (lb[0] - la[0]) * t, la[1] + (lb[1] - la[1]) * t,
                la[2] + (lb[2] - la[2]) * t, true);
        int alpha = Math.round((a >>> 24) + ((b >>> 24) - (a >>> 24)) * t);
        return (alpha << 24) | (rgb & 0xFFFFFF);
    }

    static int withAlpha(int c, float alpha) {
        return ((int) (Math.max(0f, Math.min(1f, alpha)) * 255) << 24) | (c & 0xFFFFFF);
    }

    private Palette() { }
}
