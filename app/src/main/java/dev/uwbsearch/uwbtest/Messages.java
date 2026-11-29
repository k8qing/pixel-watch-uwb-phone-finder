package dev.uwbsearch.uwbtest;

import android.content.Context;
import android.util.Log;

import com.google.android.gms.wearable.Node;
import com.google.android.gms.wearable.Wearable;

/** Wearable Data Layer paths and helpers. */
final class Messages {
    static final String PATH_START = "/uwb/start"; // watch -> phone, payload = UwbParams
    static final String PATH_STOP = "/uwb/stop";   // either direction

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
