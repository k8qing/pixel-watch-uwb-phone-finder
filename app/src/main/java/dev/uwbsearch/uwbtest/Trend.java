package dev.uwbsearch.uwbtest;

/**
 * Closer / further / steady from a stream of distances. Same algorithm on watch and phone,
 * and both see the same UWB session, so their color accents agree.
 */
final class Trend {
    enum State { NONE, CLOSER, STEADY, FURTHER }

    private static final long WINDOW_MS = 1500;
    private static final double THRESHOLD_M = 0.12;

    private double smoothed = Double.NaN, ref = Double.NaN;
    private long refTime;
    private State state = State.NONE;

    void reset() {
        smoothed = ref = Double.NaN;
        state = State.NONE;
    }

    State state() {
        return state;
    }

    /** Feeds one distance (meters) measured at now (ms); returns the current state. */
    State update(double meters, long now) {
        smoothed = Double.isNaN(smoothed) ? meters : 0.7 * smoothed + 0.3 * meters;
        if (Double.isNaN(ref)) {
            ref = smoothed;
            refTime = now;
            state = State.STEADY;
            return state;
        }
        if (now - refTime >= WINDOW_MS) {
            double delta = smoothed - ref;
            state = delta < -THRESHOLD_M ? State.CLOSER
                    : delta > THRESHOLD_M ? State.FURTHER : State.STEADY;
            ref = smoothed;
            refTime = now;
        }
        return state;
    }

    double smoothed() {
        return smoothed;
    }
}
