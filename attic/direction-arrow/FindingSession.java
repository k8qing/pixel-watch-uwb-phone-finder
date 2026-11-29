package dev.uwbsearch.uwbtest;

import android.content.Context;
import android.os.SystemClock;
import android.ranging.RangingData;
import android.ranging.RangingMeasurement;
import android.util.Log;

import com.google.android.gms.wearable.Wearable;

/**
 * Phone-side search, one per process (owned by FindingService while it runs).
 *  - ranges with the watch (initiator, AoA on)
 *  - turns AoA + the phone's own orientation into a world-frame direction WATCH -> PHONE
 *    and sends it to the watch, which draws the arrow
 *  - computes the closer/further trend for the phone's own UI
 * Screens attach as listeners and never own the session, so duplicate or stale launches
 * can't restart it.
 */
final class FindingSession {

    interface Listener {
        void onStatus(String status);
        void onDistance(double meters, Trend.State trend);
        void onEnded(String why);
    }

    /**
     * Sign of the reported azimuth relative to the phone's +x (right edge, seen from the screen
     * side). Assumed: positive azimuth = to the right. Flip to -1 if the left/right check fails.
     */
    static final float AZ_SIGN = 1f;

    private static final long ANGLE_FRESH_MS = 1200;
    private static final long DIR_SEND_INTERVAL_MS = 160; // ~6 Hz

    private static Context app;
    private static RangingRunner runner;
    private static int sessionId;
    /** Latest session the watch asked for; null when none is active. */
    private static UwbParams requested;
    private static String watchNodeId;

    private static OrientationTracker orientation;
    private static final Trend trend = new Trend();
    private static double azDeg, elDeg;
    private static long azTime, elTime, lastDirSent;
    private static int dirSent;

    private static Listener ui;
    private static Object owner;
    private static String lastStatus = "";
    private static double lastDistance = Double.NaN;

    static void setRequested(UwbParams p, String nodeId) {
        requested = p;
        watchNodeId = nodeId;
    }

    /** Launch intents can be stale, so only the watch's latest request counts. */
    static UwbParams requested() {
        return requested;
    }

    static boolean isActive() {
        return requested != null;
    }

    /** Starts ranging for these params unless that exact session is already running. */
    static void start(Context ctx, UwbParams p) {
        app = ctx.getApplicationContext();
        if (runner != null && runner.isRunning() && sessionId == p.sessionId) {
            Log.i(RangingRunner.TAG, "already ranging " + p + ", reusing");
            return;
        }
        if (runner != null) runner.stop();
        sessionId = p.sessionId;
        trend.reset();
        lastDistance = Double.NaN;
        azTime = elTime = 0;
        if (orientation == null) {
            orientation = new OrientationTracker(app);
            boolean ok = orientation.start(() -> { });
            Log.i(RangingRunner.TAG, "phone orientation sensor started=" + ok);
        }
        runner = new RangingRunner(app, true, relay);
        runner.start(p);
    }

    /** Ends the search locally (and the foreground service, if running). */
    static void stop() {
        boolean wasActive = runner != null || requested != null;
        if (runner != null) runner.stop();
        runner = null;
        sessionId = 0;
        requested = null;
        if (orientation != null) orientation.stop();
        orientation = null;
        if (app != null) FindingService.stop(app);
        if (wasActive && ui != null) ui.onEnded("Search ended");
    }

    /** "Found it" on the phone: tell the watch, then stop. */
    static void stopAndNotifyWatch(Context ctx) {
        Messages.sendToAll(ctx, Messages.PATH_STOP, new byte[0], Messages.IGNORE);
        stop();
    }

    /** The screen currently showing the search; the newest one wins. */
    static void attach(Object screen, Listener listener) {
        owner = screen;
        ui = listener;
        listener.onStatus(lastStatus);
        if (!Double.isNaN(lastDistance)) listener.onDistance(lastDistance, trend.state());
    }

    static void detach(Object screen) {
        if (owner != screen) return;
        owner = null;
        ui = null;
    }

    private static void status(String s) {
        lastStatus = s;
        if (ui != null) ui.onStatus(s);
    }

    private static final RangingRunner.Listener relay = new RangingRunner.Listener() {
        @Override public void onStatus(String s) {
            status(s);
        }

        @Override public void onResult(RangingData d) {
            long now = SystemClock.elapsedRealtime();
            RangingMeasurement az = d.getAzimuth(), el = d.getElevation();
            // The Pixel 8 Pro alternates azimuth-only and elevation-only reports.
            // Angles outside the antennas' field of view (behind the phone) are not trustworthy.
            if (az != null && az.getConfidence() >= RangingMeasurement.CONFIDENCE_MEDIUM
                    && Math.abs(az.getMeasurement()) <= 90) {
                azDeg = az.getMeasurement();
                azTime = now;
            }
            if (el != null && el.getConfidence() >= RangingMeasurement.CONFIDENCE_MEDIUM
                    && Math.abs(el.getMeasurement()) <= 90) {
                elDeg = el.getMeasurement();
                elTime = now;
            }
            if (d.getDistance() == null) return;
            double m = Math.max(0, d.getDistance().getMeasurement()); // can dip below 0 up close
            lastDistance = m;
            Trend.State t = trend.update(m, now);
            status("Watch found");
            if (ui != null) ui.onDistance(m, t);
            maybeSendDirection(m, now);
            diag(m, now);
        }

        @Override public void onEnded(String why) {
            Log.i(RangingRunner.TAG, "phone session ended: " + why);
            status(why);
            stop();
        }
    };

    private static void maybeSendDirection(double distance, long now) {
        if (watchNodeId == null || orientation == null || !orientation.isValid()) return;
        if (now - azTime > ANGLE_FRESH_MS) return; // no usable angle -> watch falls back
        if (now - lastDirSent < DIR_SEND_INTERVAL_MS) return;
        lastDirSent = now;

        double a = Math.toRadians(AZ_SIGN * azDeg);
        double e = now - elTime <= ANGLE_FRESH_MS ? Math.toRadians(elDeg) : 0;
        // Watch direction in phone coordinates: the UWB antennas look out of the BACK (-z).
        float[] toWatch = {
                (float) (Math.sin(a) * Math.cos(e)),
                (float) Math.sin(e),
                (float) (-Math.cos(a) * Math.cos(e))};
        float[] w = orientation.deviceToWorld(toWatch);
        // Arrow on the watch points the other way: watch -> phone.
        Messages.Direction dir = new Messages.Direction(-w[0], -w[1], -w[2], (float) distance);
        Wearable.getMessageClient(app).sendMessage(watchNodeId, Messages.PATH_DIR, dir.toBytes());
        if (++dirSent % 25 == 1) {
            Log.i(RangingRunner.TAG, String.format("dir #%d az=%.0f el=%.0f -> watch->phone ENU=(%.2f,%.2f,%.2f)",
                    dirSent, azDeg, elDeg, dir.east, dir.north, dir.up));
        }
    }

    private static long lastDiag;

    /**
     * Twice a second: which way the phone's back faces, the raw UWB angles, and the compass
     * bearing to the watch they imply. Used to debug the arrow ("DIAG phone").
     */
    private static void diag(double distance, long now) {
        if (now - lastDiag < 500 || orientation == null || !orientation.isValid()) return;
        lastDiag = now;
        float[] back = orientation.deviceToWorld(new float[]{0, 0, -1});
        float[] top = orientation.deviceToWorld(new float[]{0, 1, 0});
        boolean azOk = now - azTime <= ANGLE_FRESH_MS, elOk = now - elTime <= ANGLE_FRESH_MS;
        String bearing = "-";
        if (azOk) {
            double a = Math.toRadians(AZ_SIGN * azDeg), e = elOk ? Math.toRadians(elDeg) : 0;
            float[] w = orientation.deviceToWorld(new float[]{
                    (float) (Math.sin(a) * Math.cos(e)), (float) Math.sin(e), (float) (-Math.cos(a) * Math.cos(e))});
            bearing = String.format("%.0f/%.0f", heading(w), Math.toDegrees(Math.asin(clamp1(w[2]))));
        }
        Log.i(RangingRunner.TAG, String.format(
                "DIAG phone back=%.0f/%.0f top=%.0f/%.0f az=%s el=%s dist=%.2f bearingToWatch=%s",
                heading(back), Math.toDegrees(Math.asin(clamp1(back[2]))),
                heading(top), Math.toDegrees(Math.asin(clamp1(top[2]))),
                azOk ? String.format("%.0f", azDeg) : "-", elOk ? String.format("%.0f", elDeg) : "-",
                distance, bearing));
    }

    /** Compass heading (deg, 0 = North, 90 = East) of a world-frame vector. */
    static double heading(float[] w) {
        double h = Math.toDegrees(Math.atan2(w[0], w[1]));
        return h < 0 ? h + 360 : h;
    }

    static double clamp1(double v) {
        return Math.max(-1, Math.min(1, v));
    }

    private FindingSession() { }
}
