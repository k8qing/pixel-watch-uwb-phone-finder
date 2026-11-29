package dev.uwbsearch.uwbtest;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

/**
 * Keeps the phone search running with no screen open (e.g. phone locked in a pocket):
 * foreground service so ranging and the orientation sensor keep working, plus a short
 * wake lock so the CPU keeps processing while the screen is off.
 */
public class FindingService extends Service {

    static final String CHANNEL_ID = "finding_status";
    static final int NOTIFICATION_ID = 2;
    private static final String ACTION_STOP = "dev.uwbsearch.uwbtest.action.STOP";
    private static final long MAX_SEARCH_MS = 10 * 60 * 1000;

    private static boolean running;
    private PowerManager.WakeLock wakeLock;

    /** Throws ForegroundServiceStartNotAllowedException if Android refuses a background start. */
    static void start(Context ctx) {
        ctx.startForegroundService(new Intent(ctx, FindingService.class));
    }

    static void stop(Context ctx) {
        if (running) ctx.stopService(new Intent(ctx, FindingService.class));
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Palette.loadRememberedSeed(this); // notification color = the watch's color theme
        startForeground(NOTIFICATION_ID, buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
        running = true;
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            Log.i(RangingRunner.TAG, "stop from notification");
            FindingSession.stopAndNotifyWatch(this);
            return START_NOT_STICKY;
        }
        if (wakeLock == null) {
            wakeLock = getSystemService(PowerManager.class)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "uwbfind:search");
            wakeLock.acquire(MAX_SEARCH_MS);
        }
        UwbParams p = FindingSession.requested();
        if (p == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        Log.i(RangingRunner.TAG, "FindingService running (" + p + ")");
        FindingSession.start(this, p);
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        running = false;
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        FindingSession.stop();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    private Notification buildNotification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Search in progress",
                NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        nm.createNotificationChannel(ch);
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, FindingActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1,
                new Intent(this, FindingService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_arrow)
                .setContentTitle("Your watch is looking for this phone")
                .setContentText("Ultra-wideband search in progress")
                .setColor(Palette.neutral(false))
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "Found it", stop).build())
                .setOngoing(true)
                .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                .build();
    }
}
