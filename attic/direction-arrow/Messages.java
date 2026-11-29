package dev.uwbsearch.uwbtest;

import android.content.Context;
import android.util.Log;

import com.google.android.gms.wearable.Node;
import com.google.android.gms.wearable.Wearable;

import java.nio.ByteBuffer;

/** Wearable Data Layer paths and helpers. */
final class Messages {
    static final String PATH_START = "/uwb/start"; // watch -> phone, payload = UwbParams
    static final String PATH_STOP = "/uwb/stop";   // either direction
    static final String PATH_DIR = "/uwb/dir";     // phone -> watch, payload = Direction

    /** Local broadcast (same package only) telling the phone's Finding screen to close. */
    static final String ACTION_STOP_FINDING = "dev.uwbsearch.uwbtest.STOP_FINDING";

    interface SendResult {
        void onSent(int nodes);
        void onError(String error);
    }

    static final SendResult IGNORE = new SendResult() {
        @Override public void onSent(int nodes) { }
        @Override public void onError(String error) { Log.w(RangingRunner.TAG, "send: " + error); }
    };

    static void sendToAll(Context ctx, String path, byte[] payload, SendResult cb) {
        Wearable.getNodeClient(ctx).getConnectedNodes()
                .addOnSuccessListener(nodes -> {
                    if (nodes.isEmpty()) {
                        cb.onError("no connected device");
                        return;
                    }
                    for (Node n : nodes) {
                        Wearable.getMessageClient(ctx).sendMessage(n.getId(), path, payload)
                                .addOnSuccessListener(id -> Log.i(RangingRunner.TAG,
                                        "sent " + path + " to " + n.getDisplayName()))
                                .addOnFailureListener(e -> cb.onError(e.getMessage()));
                    }
                    cb.onSent(nodes.size());
                })
                .addOnFailureListener(e -> cb.onError(e.getMessage()));
    }

    /**
     * Direction from the WATCH to the PHONE as a unit vector in the world frame
     * (x = East, y = North, z = Up), plus the phone's distance reading.
     */
    static final class Direction {
        final float east, north, up, distance;

        Direction(float east, float north, float up, float distance) {
            this.east = east; this.north = north; this.up = up; this.distance = distance;
        }

        byte[] toBytes() {
            return ByteBuffer.allocate(16).putFloat(east).putFloat(north).putFloat(up)
                    .putFloat(distance).array();
        }

        static Direction fromBytes(byte[] b) {
            if (b == null || b.length != 16) return null;
            ByteBuffer buf = ByteBuffer.wrap(b);
            return new Direction(buf.getFloat(), buf.getFloat(), buf.getFloat(), buf.getFloat());
        }
    }

    private Messages() { }
}
