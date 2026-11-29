package dev.uwbsearch.uwbtest;

import android.app.KeyguardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;

import com.google.android.gms.wearable.MessageEvent;
import com.google.android.gms.wearable.WearableListenerService;

/**
 * Woken by Play Services when the watch sends a message, even if the app isn't running.
 * /uwb/start: run the search in a foreground service (no UI). If the phone is unlocked and in
 * use, also open the Finding screen. /uwb/stop: end the search.
 */
public class PhoneMessageService extends WearableListenerService {

    @Override
    public void onMessageReceived(MessageEvent event) {
        if (getPackageManager().hasSystemFeature(PackageManager.FEATURE_WATCH)) return; // phone only
        String path = event.getPath();
        Log.i(RangingRunner.TAG, "message " + path + " from " + event.getSourceNodeId());
        Ringer.restoreAlarmVolume(this); // heals the alarm volume if the app was killed mid-ring

        if (Messages.PATH_START.equals(path)) {
            UwbParams p = UwbParams.fromBytes(event.getData());
            if (p == null) {
                Log.w(RangingRunner.TAG, "bad start payload");
                return;
            }
            FindingSession.setRequested(p);
            if (p.themeSeed != 0) Palette.rememberSeed(this, p.themeSeed); // phone uses the watch's color theme

            boolean service = false;
            try {
                FindingService.start(this);
                service = true;
            } catch (Exception e) {
                Log.w(RangingRunner.TAG, "foreground service start refused: " + e);
            }
            if (!service) {
                // Fallback: range without the service (this phone supports background UWB
                // ranging, but the process is easier for Android to kill).
                FindingSession.start(this, p);
            }

            boolean locked = getSystemService(KeyguardManager.class).isKeyguardLocked()
                    || !getSystemService(PowerManager.class).isInteractive();
            Log.i(RangingRunner.TAG, "search started: service=" + service + " locked=" + locked);
            if (!locked && Settings.canDrawOverlays(this)) {
                // Phone is in use: show the finder (allowed from the background via
                // "Display over other apps").
                startActivity(new Intent(this, FindingActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            }
        } else if (Messages.PATH_RING.equals(path)) {
            byte[] d = event.getData();
            if (d != null && d.length == 1 && d[0] == 1) Ringer.start(this);
            else Ringer.stop(this, false);
        } else if (Messages.PATH_THEME.equals(path)) {
            int s = Messages.bytesInt(event.getData());
            if (s != 0) Palette.rememberSeed(this, s); // watch theme changed
        } else if (Messages.PATH_STOP.equals(path)) {
            sendBroadcast(new Intent(Messages.ACTION_STOP_FINDING).setPackage(getPackageName()));
            FindingSession.stop();
        }
    }
}
