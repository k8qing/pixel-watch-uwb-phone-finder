package dev.uwbsearch.uwbtest;

/**
 * Closer / further / steady from a stream of distances. Same algorithm on watch and phone,
 * and both see the same UWB session, so their color accents agree.
 *
 * Calm by design: a new trend is only shown after it shows up in two windows in a row, so the
 * colors and labels don't flicker with measurement noise.
 */
final class Trend {
    enum State { NONE, CLOSER, STEADY, FURTHER }

    private static final long WINDOW_MS = 1500;
    private static final double THRESHOLD_M = 0.12;

    private double smoothed = Double.NaN, ref = Double.NaN;
    private long refTime;
    private State state = State.NONE, candidate = State.NONE;
    private final double[] last = new double[3];
    private int count;

    void reset() {
        smoothed = ref = Double.NaN;
        state = candidate = State.NONE;
        count = 0;
    }

    State state() {
        return state;
    }

    /** Median of the last three readings: removes single-sample spikes for about one sample of lag. */
    double filter(double meters) {
        last[count % 3] = meters;
        count++;
        if (count < 3) return meters;
        double a = last[0], b = last[1], c = last[2];
        return Math.max(Math.min(a, b), Math.min(Math.max(a, b), c));
    }

    /** Feeds one distance (meters) measured at now (ms); returns the current (debounced) state. */
    State update(double meters, long now) {
        smoothed = Double.isNaN(smoothed) ? meters : 0.7 * smoothed + 0.3 * meters;
        if (Double.isNaN(ref)) {
            ref = smoothed;
            refTime = now;
            state = candidate = State.STEADY;
            return state;
        }
        if (now - refTime >= WINDOW_MS) {
            double delta = smoothed - ref;
            State raw = delta < -THRESHOLD_M ? State.CLOSER
                    : delta > THRESHOLD_M ? State.FURTHER : State.STEADY;
            if (raw == candidate) state = raw; // seen twice in a row: commit
            candidate = raw;
            ref = smoothed;
            refTime = now;
        }
        return state;
    }

    double smoothed() {
        return smoothed;
    }
}
