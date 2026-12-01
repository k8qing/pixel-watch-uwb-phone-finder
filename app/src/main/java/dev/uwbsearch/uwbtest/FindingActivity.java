package dev.uwbsearch.uwbtest;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Phone screen for an active search: shown when the phone is in use when the watch starts a
 * search, or when opened manually (launcher / notification). The search itself runs in
 * FindingService; this screen only displays it.
 */
public class FindingActivity extends Activity implements FindingSession.Listener {

    private boolean dark;
    private LookingView looking;
    private TextView headline, status, trendLabel, button;

    private final BroadcastReceiver stopReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            Log.i(RangingRunner.TAG, "stop from watch");
            finishAndRemoveTask();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setShowWhenLocked(true); // e.g. opened from the notification on the lock screen
        dark = Palette.isDark(this);
        Palette.loadRememberedSeed(this); // the watch's color theme
        buildUi();
        registerReceiver(stopReceiver, new IntentFilter(Messages.ACTION_STOP_FINDING),
                Context.RECEIVER_NOT_EXPORTED);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (FindingSession.isActive()) {
            FindingSession.attach(this, this);
        } else {
            showIdle();
        }
    }

    @Override
    protected void onStop() {
        FindingSession.detach(this);
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(stopReceiver);
        super.onDestroy();
    }

    // ---------------- FindingSession.Listener ----------------

    @Override public void onStatus(String s) {
        crossfade(status, friendly(s), Palette.onSurfaceVariant(dark));
    }

    @Override public void onDistance(double m, Trend.State t) {
        looking.setDistance(m);
        looking.setState(t);
        crossfade(trendLabel, t == Trend.State.CLOSER ? "Your watch is getting closer"
                : t == Trend.State.FURTHER ? "Your watch is moving away" : "Your watch is nearby",
                Palette.accent(t, dark));
    }

    @Override public void onEnded(String why) {
        showIdle();
    }

    private void showIdle() {
        crossfade(headline, "Not searching", Palette.onSurface(dark));
        crossfade(status, "Press Find phone on your watch to start", Palette.onSurfaceVariant(dark));
        crossfade(trendLabel, "", Palette.accent(Trend.State.NONE, dark));
        looking.clearDistance();
        button.setText("Close");
    }

    /** Swaps a label's text with a quick fade out / fade in (no hard cut). */
    private static void crossfade(TextView v, String text, int color) {
        if (text.contentEquals(v.getText()) && v.getCurrentTextColor() == color) return;
        if (!Motion.on() || v.getText().length() == 0) {
            v.setText(text);
            v.setTextColor(color);
            v.setAlpha(1f);
            return;
        }
        v.animate().cancel();
        v.animate().alpha(0f).setStartDelay(0).setDuration(120).setInterpolator(Motion.EMPHASIZED)
                .withEndAction(() -> {
                    v.setText(text);
                    v.setTextColor(color);
                    v.animate().alpha(1f).setDuration(180).setInterpolator(Motion.EMPHASIZED).start();
                }).start();
    }

    private static String friendly(String s) {
        if (s == null || s.isEmpty()) return "Starting…";
        if (s.startsWith("Starting UWB") || s.startsWith("UWB session open")) return "Starting ultra-wideband…";
        if (s.startsWith("Looking for")) return "Listening for your watch…";
        if (s.equals("Watch found")) return "Connected to your watch";
        return s;
    }

    // ---------------- UI ----------------

    private void buildUi() {
        int bg = Palette.background(dark), on = Palette.onSurface(dark), onVar = Palette.onSurfaceVariant(dark);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(bg);
        Ui.padForSystemBars(root);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        int side = Ui.dp(this, 24);
        col.setPadding(side, Ui.dp(this, 32), side, Ui.dp(this, 24));

        headline = Ui.text(this, "Looking for your watch", 28, Ui.W_DISPLAY, on);
        headline.setGravity(Gravity.CENTER);
        col.addView(headline);

        status = Ui.text(this, "Starting…", 14, Ui.W_BODY, onVar);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, Ui.dp(this, 8), 0, 0);
        col.addView(status);

        looking = new LookingView(this, dark);
        col.addView(looking, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        trendLabel = Ui.text(this, "", 16, Ui.W_LABEL, Palette.accent(Trend.State.NONE, dark));
        trendLabel.setGravity(Gravity.CENTER);
        trendLabel.setPadding(0, 0, 0, Ui.dp(this, 16));
        col.addView(trendLabel);

        button = Ui.pill(this, "Found it", Palette.accent(Trend.State.NONE, dark), Palette.onAccent(dark), () -> {
            if (FindingSession.isActive()) FindingSession.stopAndNotifyWatch(this);
            finishAndRemoveTask();
        });
        button.setMinHeight(Ui.dp(this, 56));
        button.setPadding(Ui.dp(this, 24), 0, Ui.dp(this, 24), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 56));
        col.addView(button, lp);

        root.addView(col);
        setContentView(root);
        Ui.enter(headline, 0);
        Ui.enter(status, 1);
        Ui.enter(trendLabel, 2);
        Ui.enter(button, 3);
    }
}
