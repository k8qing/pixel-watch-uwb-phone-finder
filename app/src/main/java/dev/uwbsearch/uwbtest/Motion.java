package dev.uwbsearch.uwbtest;

import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.view.animation.PathInterpolator;

/**
 * Motion tokens (Material 3 Expressive: spatial springs for position/size/shape, effects springs
 * for color/opacity). Rule: bounce only for discrete events (a tap, a state change); anything that
 * follows live data (the distance) is critically damped so noisy readings never wobble.
 */
final class Motion {

    static final class Token {
        final float stiffness, dampingRatio;
        final long durationMs; // ValueAnimator equivalent
        Token(float k, float zeta, long ms) { stiffness = k; dampingRatio = zeta; durationMs = ms; }
    }

    /** ~250 ms, one small bounce: presses, switch thumb, bell squish, pops. */
    static final Token SPATIAL_FAST = new Token(800f, 0.6f, 250);
    /** ~400 ms, barely bouncy: entrances, bell shape morph, first distance jump. */
    static final Token SPATIAL_DEFAULT = new Token(380f, 0.8f, 400);
    /** ~550 ms, calm: idle <-> searching morph. */
    static final Token SPATIAL_SLOW = new Token(200f, 0.85f, 500);
    /** Critically damped follower for live distance (no overshoot = no wobble). */
    static final Token TRACK = new Token(120f, 1.0f, 450);
    /** ~150 ms: alpha, text crossfades, button colors. */
    static final Token EFFECTS = new Token(1600f, 1.0f, 150);
    /** ~400 ms: accent color shifts (closer / further). */
    static final Token EFFECTS_SLOW = new Token(200f, 1.0f, 400);

    /** M3 "emphasized decelerate"-like curve for ValueAnimators. */
    static final TimeInterpolator EMPHASIZED = new PathInterpolator(0.2f, 0f, 0f, 1f);
    static final TimeInterpolator DECELERATE = new PathInterpolator(0.05f, 0.7f, 0.1f, 1f);

    /** False when the user turned off animations (Settings > Accessibility > Remove animations). */
    static boolean on() {
        return ValueAnimator.areAnimatorsEnabled();
    }

    private Motion() { }
}
