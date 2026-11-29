package dev.uwbsearch.uwbtest;

/**
 * Damped spring (Material 3 Expressive motion is spring-based). A damping ratio below 1
 * overshoots and settles - the "bounce".
 */
final class Spring {
    float value, target, velocity;
    private final float stiffness, damping;

    Spring(float initial, float stiffness, float dampingRatio) {
        value = target = initial;
        this.stiffness = stiffness;
        this.damping = 2f * dampingRatio * (float) Math.sqrt(stiffness);
    }

    /** Advances by dt seconds (sub-stepped for stability). */
    void step(float dt) {
        int n = Math.max(1, (int) Math.ceil(dt / (1f / 240f)));
        float h = dt / n;
        for (int i = 0; i < n; i++) {
            float a = stiffness * (target - value) - damping * velocity;
            velocity += a * h;
            value += velocity * h;
        }
    }

    boolean settled() {
        return Math.abs(target - value) < 1e-3f && Math.abs(velocity) < 1e-3f;
    }
}
