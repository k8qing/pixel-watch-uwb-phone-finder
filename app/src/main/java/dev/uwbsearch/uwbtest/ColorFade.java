package dev.uwbsearch.uwbtest;

/**
 * A color that fades to a new target on a spring, blending in Lab. It always interpolates from
 * the color it had when the target changed (never compounding per frame), so it lands exactly.
 */
final class ColorFade {
    private int from, to;
    private final Spring p;

    ColorFade(int initial, Motion.Token token) {
        from = to = initial;
        p = new Spring(1f, token);
    }

    void set(int target) {
        if (target == to) return;
        from = current();
        to = target;
        p.value = 0f;
        p.velocity = 0f;
        p.target = 1f;
    }

    /** Jumps straight to the target (no fade). */
    void snap(int target) {
        from = to = target;
        p.snap();
    }

    void step(float dt) {
        p.step(dt);
    }

    int current() {
        return Palette.lerp(from, to, Math.max(0f, Math.min(1f, p.value)));
    }

    int target() {
        return to;
    }

    boolean settled() {
        return p.settled(0.002f);
    }
}
