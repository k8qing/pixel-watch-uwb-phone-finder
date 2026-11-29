package dev.uwbsearch.uwbtest;

import android.content.Context;
import android.util.Log;

import com.google.android.gms.wearable.Node;
import com.google.android.gms.wearable.Wearable;

/** Wearable Data Layer paths and helpers. */
final class Messages {
    static final String PATH_START = "/uwb/start"; // watch -> phone, payload = UwbParams
    static final String PATH_STOP = "/uwb/stop";   // either direction
    static final String PATH_THEME = "/uwb/theme"; // watch -> phone, payload = 4-byte theme color
    /** Watch -> phone: [1] ring, [0] stop ringing. Phone -> watch: [0] when it stopped by itself. */
    static final String PATH_RING = "/uwb/ring";

    static byte[] intBytes(int v) {
        return new byte[]{(byte) (v >>> 24), (byte) (v >>> 16), (byte) (v >>> 8), (byte) v};
    }

    static int bytesInt(byte[] b) {
        if (b == null || b.length != 4) return 0;
        return ((b[0] & 0xFF) << 24) | ((b[1] & 0xFF) << 16) | ((b[2] & 0xFF) << 8) | (b[3] & 0xFF);
    }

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

    private Messages() { }
}
