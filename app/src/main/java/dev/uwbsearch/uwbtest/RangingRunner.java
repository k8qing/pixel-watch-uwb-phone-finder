package dev.uwbsearch.uwbtest;

import android.content.Context;
import android.ranging.RangingData;
import android.ranging.RangingDevice;
import android.ranging.RangingManager;
import android.ranging.RangingPreference;
import android.ranging.RangingSession;
import android.ranging.SessionConfig;
import android.ranging.raw.RawInitiatorRangingConfig;
import android.ranging.raw.RawRangingDevice;
import android.ranging.raw.RawResponderRangingConfig;
import android.ranging.uwb.UwbAddress;
import android.ranging.uwb.UwbComplexChannel;
import android.ranging.uwb.UwbRangingParams;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.UUID;

/**
 * One raw UWB session. Phone = initiator/controller, watch = responder/controlee.
 * Channel 9 / preamble 10 / config 1 (unicast DS-TWR, static STS) — supported by both devices.
 */
final class RangingRunner {

    interface Listener {
        void onStatus(String status);
        void onResult(RangingData data);
        /** Session ended (stopped, closed or failed to open). */
        void onEnded(String why);
    }

    static final String TAG = "UWBTEST";

    private static final byte[] PHONE_ADDR = {0x01, 0x00};
    private static final byte[] WATCH_ADDR = {0x02, 0x00};
    private static final UUID PHONE_UUID = UUID.fromString("5557b000-0000-4000-8000-000000000001");
    private static final UUID WATCH_UUID = UUID.fromString("5557b000-0000-4000-8000-000000000002");

    private final Context context;
    private final boolean initiator;
    private final Listener listener;
    private RangingSession session;
    private int results;

    RangingRunner(Context context, boolean initiator, Listener listener) {
        this.context = context;
        this.initiator = initiator;
        this.listener = listener;
    }

    boolean isRunning() {
        return session != null;
    }

    int resultCount() {
        return results;
    }

    boolean start(UwbParams p) {
        stop();
        RangingManager rm = context.getSystemService(RangingManager.class);
        if (rm == null) {
            status("Ranging not available on this device");
            return false;
        }
        results = 0;
        try {
            UwbAddress self = UwbAddress.fromBytes(initiator ? PHONE_ADDR : WATCH_ADDR);
            UwbAddress peer = UwbAddress.fromBytes(initiator ? WATCH_ADDR : PHONE_ADDR);
            UwbRangingParams params = new UwbRangingParams.Builder(
                    p.sessionId, UwbRangingParams.CONFIG_UNICAST_DS_TWR, self, peer)
                    .setComplexChannel(new UwbComplexChannel.Builder()
                            .setChannel(UwbComplexChannel.UWB_CHANNEL_9)
                            .setPreambleIndex(UwbComplexChannel.UWB_PREAMBLE_CODE_INDEX_10)
                            .build())
                    .setSessionKeyInfo(p.sessionKeyInfo)
                    .setRangingUpdateRate(RawRangingDevice.UPDATE_RATE_NORMAL)
                    .build();
            RawRangingDevice raw = new RawRangingDevice.Builder()
                    .setRangingDevice(new RangingDevice.Builder()
                            .setUuid(initiator ? WATCH_UUID : PHONE_UUID).build())
                    .setUwbRangingParams(params)
                    .build();
            // Distance only: the UI no longer uses direction, and skipping AoA saves power.
            SessionConfig sc = new SessionConfig.Builder().setAngleOfArrivalNeeded(false).build();
            RangingPreference pref = initiator
                    ? new RangingPreference.Builder(RangingPreference.DEVICE_ROLE_INITIATOR,
                            new RawInitiatorRangingConfig.Builder().addRawRangingDevice(raw).build())
                            .setSessionConfig(sc).build()
                    : new RangingPreference.Builder(RangingPreference.DEVICE_ROLE_RESPONDER,
                            new RawResponderRangingConfig.Builder().setRawRangingDevice(raw).build())
                            .setSessionConfig(sc).build();

            session = rm.createRangingSession(context.getMainExecutor(), callback);
            session.start(pref);
            status("Starting UWB (" + p + ")");
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "start failed", t);
            status("UWB start failed: " + t.getMessage());
            session = null;
            return false;
        }
    }

    void stop() {
        RangingSession s = session;
        session = null;
        if (s == null) return;
        try {
            s.stop();
            s.close();
        } catch (Throwable t) {
            Log.w(TAG, "stop", t);
        }
        Log.i(TAG, "session stopped after " + results + " results");
    }

    private void status(String s) {
        Log.i(TAG, s);
        listener.onStatus(s);
    }

    private final RangingSession.Callback callback = new RangingSession.Callback() {
        @Override public void onOpened() { status("UWB session open"); }

        @Override public void onOpenFailed(int reason) {
            session = null;
            String why = "UWB open failed: " + reasonName(reason);
            status(why);
            listener.onEnded(why);
        }

        @Override public void onStarted(RangingDevice peer, int technology) {
            status("Looking for " + (initiator ? "watch" : "phone") + "...");
        }

        @Override public void onResults(RangingDevice peer, RangingData data) {
            results++;
            if (results <= 3 || results % 50 == 0) Log.i(TAG, "RESULT #" + results + " " + format(data));
            listener.onResult(data);
        }

        @Override public void onStopped(RangingDevice peer, int technology) {
            Log.i(TAG, "onStopped");
        }

        @Override public void onClosed(int reason) {
            boolean wasOurs = session != null;
            session = null;
            String why = "UWB closed: " + reasonName(reason);
            Log.i(TAG, why + " results=" + results);
            if (wasOurs) listener.onEnded(why);
        }
    };

    static String format(RangingData d) {
        StringBuilder sb = new StringBuilder();
        if (d.getDistance() != null) sb.append(String.format("dist=%.2fm", d.getDistance().getMeasurement()));
        if (d.getAzimuth() != null) sb.append(String.format(" az=%.1fdeg", d.getAzimuth().getMeasurement()));
        if (d.getElevation() != null) sb.append(String.format(" el=%.1fdeg", d.getElevation().getMeasurement()));
        return sb.toString();
    }

    private static String reasonName(int v) {
        for (Field f : RangingSession.Callback.class.getFields()) {
            if (!Modifier.isStatic(f.getModifiers()) || f.getType() != int.class) continue;
            if (!f.getName().startsWith("REASON_")) continue;
            try {
                if (f.getInt(null) == v) return f.getName() + " (" + v + ")";
            } catch (Exception ignored) { }
        }
        return String.valueOf(v);
    }
}
