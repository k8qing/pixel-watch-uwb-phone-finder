package dev.uwbsearch.uwbtest;

import android.content.Context;
import android.os.SystemClock;
import android.ranging.RangingData;
import android.util.Log;

/**
 * Phone-side search, one per process (owned by FindingService while it runs).
 * Ranges with the watch (initiator) and computes the closer/further trend for the phone's UI.
 * Screens attach as listeners and never own the session, so duplicate or stale launches
 * can't restart it.
 */
final class FindingSession {

    interface Listener {
        void onStatus(String status);
        void onDistance(double meters, Trend.State trend);
        void onEnded(String why);
    }

    private static Context app;
    private static RangingRunner runner;
    private static int sessionId;
    /** Latest session the watch asked for; null when none is active. */
    private static UwbParams requested;

    private static final Trend trend = new Trend();
    private static Listener ui;
    private static Object owner;
    private static String lastStatus = "";
    private static double lastDistance = Double.NaN;

    static void setRequested(UwbParams p) {
        requested = p;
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
        if (app != null) {
            Ringer.stop(app, false); // Found it / Stop ends the ringing too
            FindingService.stop(app);
        }
        if (wasActive && ui != null) ui.onEnded("Search ended");
    }

    /** "Found it" on the phone: tell the watch, then stop. */
    static void stopAndNotifyWatch(Context ctx) {
        app = ctx.getApplicationContext();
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
            if (d.getDistance() == null) return;
            double m = trend.filter(Math.max(0, d.getDistance().getMeasurement())); // median of 3
            lastDistance = m;
            Trend.State t = trend.update(m, SystemClock.elapsedRealtime());
            status("Watch found");
            if (ui != null) ui.onDistance(m, t);
        }

        @Override public void onEnded(String why) {
            Log.i(RangingRunner.TAG, "phone session ended: " + why);
            status(why);
            stop();
        }
    };

    private FindingSession() { }
}
