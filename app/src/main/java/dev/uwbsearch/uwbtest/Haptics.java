package dev.uwbsearch.uwbtest;

import android.content.Context;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;

/**
 * Watch haptics: small ticks while getting closer, faster and stronger as the distance shrinks,
 * and a firmer "thud" when you're right next to the phone.
 */
final class Haptics {

    private static final double NEAR_M = ProximityView.NEAR_M; // thud when the shape fills the screen

    private final Vibrator vibrator;
    private final boolean primitives;
    private long lastTick;
    private boolean nearFired;

    Haptics(Context ctx) {
        vibrator = ctx.getSystemService(VibratorManager.class).getDefaultVibrator();
        primitives = vibrator.areAllPrimitivesSupported(
                VibrationEffect.Composition.PRIMITIVE_TICK,
                VibrationEffect.Composition.PRIMITIVE_THUD,
                VibrationEffect.Composition.PRIMITIVE_QUICK_RISE);
    }

    void reset() {
        nearFired = false;
        lastTick = 0;
    }

    /** Search started (tap, double pinch or tile): a rising swell that lands on a firm click. */
    void start() {
        compose(VibrationEffect.EFFECT_HEAVY_CLICK,
                new int[]{VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, VibrationEffect.Composition.PRIMITIVE_CLICK},
                new float[]{0.8f, 1.0f},
                new int[]{0, 0});
    }

    /** Search stopped: a crisp double click, clearly different from the start and the closer-ticks. */
    void stop() {
        compose(VibrationEffect.EFFECT_DOUBLE_CLICK,
                new int[]{VibrationEffect.Composition.PRIMITIVE_CLICK, VibrationEffect.Composition.PRIMITIVE_CLICK},
                new float[]{1.0f, 0.7f},
                new int[]{0, 90});
    }

    /** Plays a primitive composition if the vibrator supports all of it, else a predefined effect. */
    private void compose(int fallbackEffect, int[] primitivesSeq, float[] scales, int[] delaysMs) {
        if (vibrator.areAllPrimitivesSupported(primitivesSeq)) {
            VibrationEffect.Composition c = VibrationEffect.startComposition();
            for (int i = 0; i < primitivesSeq.length; i++) c.addPrimitive(primitivesSeq[i], scales[i], delaysMs[i]);
            vibrator.vibrate(c.compose());
        } else {
            vibrator.vibrate(VibrationEffect.createPredefined(fallbackEffect));
        }
    }

    void onDistance(double meters, Trend.State trend) {
        long now = SystemClock.elapsedRealtime();
        if (meters <= NEAR_M) {
            if (!nearFired) {
                nearFired = true;
                play(VibrationEffect.Composition.PRIMITIVE_THUD, 1f, VibrationEffect.EFFECT_HEAVY_CLICK);
            }
            return;
        }
        if (meters > ProximityView.NEAR_EXIT_M) nearFired = false; // same hysteresis as the visuals
        if (trend != Trend.State.CLOSER) return;
        // 0.5 m -> every ~0.4 s, 5 m -> every ~1.6 s
        long interval = (long) Math.max(380, Math.min(1600, 250 + meters * 270));
        if (now - lastTick < interval) return;
        lastTick = now;
        float strength = (float) Math.max(0.35, Math.min(1.0, 1.1 - meters * 0.12));
        play(VibrationEffect.Composition.PRIMITIVE_TICK, strength, VibrationEffect.EFFECT_TICK);
    }

    private void play(int primitive, float scale, int fallbackEffect) {
        if (primitives) {
            vibrator.vibrate(VibrationEffect.startComposition().addPrimitive(primitive, scale).compose());
        } else {
            vibrator.vibrate(VibrationEffect.createPredefined(fallbackEffect));
        }
    }
}
