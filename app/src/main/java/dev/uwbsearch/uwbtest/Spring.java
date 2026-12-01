package dev.uwbsearch.uwbtest;

/**
 * Damped spring (Material 3 Expressive motion is spring-based). A damping ratio below 1
 * overshoots and settles - the "bounce". Presets live in {@link Motion}.
 */
final class Spring {
    float value, target, velocity;
    private float stiffness, damping;

    Spring(float initial, float stiffness, float dampingRatio) {
        value = target = initial;
        set(stiffness, dampingRatio);
    }

    Spring(float initial, Motion.Token t) {
        this(initial, t.stiffness, t.dampingRatio);
    }

    /** Switches the feel mid-flight (e.g. bouncy first jump, then critically damped tracking). */
    void set(float stiffness, float dampingRatio) {
        this.stiffness = stiffness;
        this.damping = 2f * dampingRatio * (float) Math.sqrt(stiffness);
    }

    void set(Motion.Token t) {
        set(t.stiffness, t.dampingRatio);
    }

    /** Advances by dt seconds (sub-stepped for stability). With animations off it jumps to target. */
    void step(float dt) {
        if (!Motion.on()) { snap(); return; }
        int n = Math.max(1, (int) Math.ceil(dt / (1f / 240f)));
        float h = dt / n;
        for (int i = 0; i < n; i++) {
            float a = stiffness * (target - value) - damping * velocity;
            velocity += a * h;
            value += velocity * h;
        }
    }

    void snap() {
        value = target;
        velocity = 0f;
    }

    boolean settled() {
        return settled(1e-3f);
    }

    boolean settled(float eps) {
        return Math.abs(target - value) < eps && Math.abs(velocity) < eps * 4f;
    }
}
