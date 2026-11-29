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
        status.setText(friendly(s));
    }

    @Override public void onDistance(double m, Trend.State t) {
        looking.setDistance(m < 10 ? String.format("%.1f", m) : String.format("%.0f", m), "m");
        looking.setAccent(Palette.accent(t, dark));
        trendLabel.setTextColor(Palette.accent(t, dark));
        trendLabel.setText(t == Trend.State.CLOSER ? "Your watch is getting closer"
                : t == Trend.State.FURTHER ? "Your watch is moving away" : "Your watch is nearby");
    }

    @Override public void onEnded(String why) {
        showIdle();
    }

    private void showIdle() {
        headline.setText("Not searching");
        status.setText("Press Find phone on your watch to start");
        trendLabel.setText("");
        looking.setDistance("", "");
        looking.setAccent(Palette.accent(Trend.State.NONE, dark));
        button.setText("Close");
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
        col.setPadding(side, Ui.dp(this, 28), side, Ui.dp(this, 28));

        headline = Ui.text(this, "Looking for your watch", 32, 800, on);
        headline.setGravity(Gravity.CENTER);
        col.addView(headline);

        status = Ui.text(this, "Starting…", 15, 500, onVar);
        status.setGravity(Gravity.CENTER);
        status.setPadding(0, Ui.dp(this, 8), 0, 0);
        col.addView(status);

        looking = new LookingView(this, dark);
        col.addView(looking, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        trendLabel = Ui.text(this, "", 18, 700, Palette.accent(Trend.State.NONE, dark));
        trendLabel.setGravity(Gravity.CENTER);
        trendLabel.setPadding(0, 0, 0, Ui.dp(this, 20));
        col.addView(trendLabel);

        button = Ui.pill(this, "Found it", Palette.accent(Trend.State.NONE, dark), Palette.onAccent(dark), () -> {
            if (FindingSession.isActive()) FindingSession.stopAndNotifyWatch(this);
            finishAndRemoveTask();
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        col.addView(button, lp);

        root.addView(col);
        setContentView(root);
        Ui.enter(headline, 0);
        Ui.enter(status, 1);
        Ui.enter(trendLabel, 2);
        Ui.enter(button, 3);
    }
}
