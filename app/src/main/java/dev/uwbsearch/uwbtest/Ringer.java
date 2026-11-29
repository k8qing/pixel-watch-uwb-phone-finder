package dev.uwbsearch.uwbtest;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.util.Log;

/**
 * Phone: makes the phone ring (and/or vibrate) so you can hear where it is.
 * Started from the watch's Ring button during a search; stops on its own after a minute, when the
 * watch says so, or when the search ends (Found it / Stop).
 *
 * The sound plays on the alarm stream, so it's heard even when the phone is on silent. The alarm
 * volume is set to the user's chosen level while ringing and put back afterwards.
 */
final class Ringer {

    private static final String PREFS = "ring", KEY_VOLUME = "volume", KEY_VIBRATE = "vibrate",
            KEY_RESTORE = "restore_alarm_volume";
    static final int DEFAULT_VOLUME = 80;
    private static final long AUTO_STOP_MS = 60_000;
    static final long PREVIEW_MS = 3_000;

    interface Listener {
        void onRingingChanged(boolean ringing);
    }

    private static final Handler main = new Handler(Looper.getMainLooper());
    private static MediaPlayer player;
    private static Vibrator vibrator;
    private static boolean ringing, preview;
    private static Listener listener;

    // ---------------- settings ----------------

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Ring volume, 0..100 (0 = no sound). */
    static int volume(Context c) {
        return prefs(c).getInt(KEY_VOLUME, DEFAULT_VOLUME);
    }

    static void setVolume(Context c, int v) {
        prefs(c).edit().putInt(KEY_VOLUME, Math.max(0, Math.min(100, v))).apply();
        if (ringing) applyVolume(c); // live update while ringing / previewing
    }

    static boolean vibrate(Context c) {
        return prefs(c).getBoolean(KEY_VIBRATE, true);
    }

    static void setVibrate(Context c, boolean on) {
        prefs(c).edit().putBoolean(KEY_VIBRATE, on).apply();
    }

    static boolean isRinging() {
        return ringing;
    }

    static boolean isPreview() {
        return ringing && preview;
    }

    static void setListener(Listener l) {
        listener = l;
    }

    // ---------------- ringing ----------------

    /** Rings until stopped (or for a minute), at the saved volume, vibrating if enabled. */
    static void start(Context ctx) {
        begin(ctx.getApplicationContext(), false, AUTO_STOP_MS);
    }

    /** Short sample on the phone's own setup screen ("Try it"). */
    static void preview(Context ctx) {
        begin(ctx.getApplicationContext(), true, PREVIEW_MS);
    }

    private static void begin(Context app, boolean isPreview, long autoStopMs) {
        stopInternal(app, false);
        ringing = true;
        preview = isPreview;
        rememberAlarmVolume(app);
        applyVolume(app);

        if (volume(app) > 0) {
            try {
                player = new MediaPlayer();
                player.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
                player.setDataSource(app, soundUri(app));
                player.setLooping(true);
                player.prepare();
                player.start();
            } catch (Exception e) {
                Log.w(RangingRunner.TAG, "ring sound failed", e);
                if (player != null) player.release();
                player = null;
            }
        }
        if (vibrate(app)) {
            vibrator = app.getSystemService(VibratorManager.class).getDefaultVibrator();
            // buzz-buzz ... pause, repeating
            long[] timings = {0, 450, 180, 450, 900};
            int[] amps = {0, 255, 0, 200, 0};
            vibrator.vibrate(VibrationEffect.createWaveform(timings, amps, 0),
                    new VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_ALARM).build());
        }
        Log.i(RangingRunner.TAG, "ringing: volume=" + volume(app) + " vibrate=" + vibrate(app)
                + (isPreview ? " (preview)" : ""));
        main.postDelayed(() -> stop(app, !isPreview), autoStopMs);
        if (listener != null) listener.onRingingChanged(true);
    }

    /** Stops ringing. If tellWatch, the watch's Ring button turns off too. */
    static void stop(Context ctx, boolean tellWatch) {
        Context app = ctx.getApplicationContext();
        boolean was = ringing;
        stopInternal(app, true);
        if (was && tellWatch) {
            Messages.sendToAll(app, Messages.PATH_RING, new byte[]{0}, Messages.IGNORE);
        }
    }

    private static void stopInternal(Context app, boolean notify) {
        main.removeCallbacksAndMessages(null);
        boolean was = ringing;
        ringing = false;
        preview = false;
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) { }
            player.release();
            player = null;
        }
        if (vibrator != null) {
            vibrator.cancel();
            vibrator = null;
        }
        restoreAlarmVolume(app);
        if (was) Log.i(RangingRunner.TAG, "ringing stopped");
        if (was && notify && listener != null) listener.onRingingChanged(false);
    }

    // ---------------- alarm volume ----------------

    private static void applyVolume(Context app) {
        AudioManager am = app.getSystemService(AudioManager.class);
        int max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM);
        int v = volume(app);
        int idx = v == 0 ? am.getStreamMinVolume(AudioManager.STREAM_ALARM) : Math.max(1, Math.round(max * v / 100f));
        try {
            am.setStreamVolume(AudioManager.STREAM_ALARM, idx, 0);
        } catch (SecurityException e) {
            Log.w(RangingRunner.TAG, "can't set alarm volume: " + e);
        }
    }

    private static void rememberAlarmVolume(Context app) {
        SharedPreferences p = prefs(app);
        if (p.contains(KEY_RESTORE)) return; // keep the user's real level from before
        int cur = app.getSystemService(AudioManager.class).getStreamVolume(AudioManager.STREAM_ALARM);
        p.edit().putInt(KEY_RESTORE, cur).commit();
    }

    /** Puts the alarm volume back; also heals it if the app was killed mid-ring. */
    static void restoreAlarmVolume(Context ctx) {
        Context app = ctx.getApplicationContext();
        SharedPreferences p = prefs(app);
        if (ringing || !p.contains(KEY_RESTORE)) return;
        try {
            app.getSystemService(AudioManager.class)
                    .setStreamVolume(AudioManager.STREAM_ALARM, p.getInt(KEY_RESTORE, 0), 0);
        } catch (SecurityException e) {
            Log.w(RangingRunner.TAG, "can't restore alarm volume: " + e);
        }
        p.edit().remove(KEY_RESTORE).apply();
    }

    private static Uri soundUri(Context c) {
        Uri u = RingtoneManager.getActualDefaultRingtoneUri(c, RingtoneManager.TYPE_ALARM);
        if (u == null) u = RingtoneManager.getActualDefaultRingtoneUri(c, RingtoneManager.TYPE_RINGTONE);
        if (u == null) u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        return u;
    }

    private Ringer() { }
}
