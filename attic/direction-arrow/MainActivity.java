package dev.uwbsearch.uwbtest;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.ranging.RangingData;
import android.util.Log;
import android.view.Gravity;
import android.view.Surface;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.google.android.gms.wearable.MessageClient;
import com.google.android.gms.wearable.MessageEvent;
import com.google.android.gms.wearable.Wearable;

/**
 * Launcher screen, one APK for both devices.
 *  - Watch: the finder - a 3D arrow pointing at the phone with the distance on it.
 *  - Phone: one-time setup; jumps to the Finding screen while a search is running.
 *
 * adb test hook (watch): am start -n dev.uwbsearch.uwbtest/.MainActivity --ez find true
 */
public class MainActivity extends Activity {

    private static final int REQ_PERMS = 1;
    private static final long DIRECTION_FRESH_MS = 1500;

    private boolean isWatch;
    private boolean autoFind;

    // ---- watch ----
    private RangingRunner runner;
    private Arrow3DView arrow;
    private TextView statusView, findButton;
    private Haptics haptics;
    private OrientationTracker orientation;
    private final Trend trend = new Trend();
    private Messages.Direction lastDir;
    private long lastDirTime;
    private final MessageClient.OnMessageReceivedListener messageListener = this::onWatchMessage;

    // ---- phone ----
    private boolean dark;
    private LinearLayout setupList;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        isWatch = getPackageManager().hasSystemFeature(PackageManager.FEATURE_WATCH);
        // adb test hook; one-shot so a recreated activity doesn't press Find again.
        autoFind = savedInstanceState == null && getIntent().getBooleanExtra("find", false);
        getIntent().removeExtra("find");
        if (isWatch) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            runner = new RangingRunner(this, false, watchListener);
            haptics = new Haptics(this);
            orientation = new OrientationTracker(this);
            buildWatchUi();
            Wearable.getMessageClient(this).addListener(messageListener);
        } else {
            dark = Palette.isDark(this);
            buildPhoneUi();
        }
        requestMissingPermissions();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        boolean find = intent.getBooleanExtra("find", false);
        intent.removeExtra("find");
        if (isWatch && find && !runner.isRunning()) startFinding();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!isWatch) {
            if (FindingSession.isActive()) { // opened manually during a search
                startActivity(new Intent(this, FindingActivity.class));
                finish(); // so Back from the finder doesn't bounce straight back into it
                return;
            }
            refreshSetup();
        }
    }

    @Override
    protected void onDestroy() {
        if (isWatch) {
            Wearable.getMessageClient(this).removeListener(messageListener);
            if (runner.isRunning()) stopFinding(true);
        }
        super.onDestroy();
    }

    private String[] neededPermissions() {
        return isWatch
                ? new String[]{Manifest.permission.RANGING, Manifest.permission.UWB_RANGING}
                : new String[]{Manifest.permission.RANGING, Manifest.permission.UWB_RANGING,
                        Manifest.permission.POST_NOTIFICATIONS};
    }

    private void requestMissingPermissions() {
        for (String p : neededPermissions()) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(neededPermissions(), REQ_PERMS);
                return;
            }
        }
        onPermissionsSettled();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        onPermissionsSettled();
    }

    private void onPermissionsSettled() {
        if (!isWatch) { refreshSetup(); return; }
        if (autoFind && !runner.isRunning()) { autoFind = false; startFinding(); }
    }

    // ======================= watch =======================

    private void startFinding() {
        if (checkSelfPermission(Manifest.permission.RANGING) != PackageManager.PERMISSION_GRANTED) {
            statusView.setText("Allow Nearby devices first");
            requestMissingPermissions();
            return;
        }
        UwbParams p = UwbParams.random();
        trend.reset();
        haptics.reset();
        haptics.start();
        lastDir = null;
        arrow.setIdle(false);
        arrow.setDistance("", "");
        arrow.setAccent(Palette.accent(Trend.State.NONE, true));
        arrow.pop(2f);
        setFindButton(true);
        statusView.setText("Waking phone…");
        orientation.start(this::updateArrow);
        Messages.sendToAll(this, Messages.PATH_START, p.toBytes(), new Messages.SendResult() {
            @Override public void onSent(int nodes) { Log.i(RangingRunner.TAG, "start sent to " + nodes + " node(s)"); }
            @Override public void onError(String error) {
                Log.w(RangingRunner.TAG, "start send failed: " + error);
                statusView.setText("Can't reach phone");
            }
        });
        runner.start(p);
    }

    private void stopFinding(boolean tellPhone) {
        runner.stop();
        orientation.stop();
        lastDir = null;
        arrow.setIdle(true);
        arrow.setDistance("", "");
        arrow.setAccent(Palette.accent(Trend.State.NONE, true));
        setFindButton(false);
        if (tellPhone) Messages.sendToAll(this, Messages.PATH_STOP, new byte[0], Messages.IGNORE);
    }

    private void onWatchMessage(MessageEvent e) {
        if (Messages.PATH_DIR.equals(e.getPath())) {
            Messages.Direction d = Messages.Direction.fromBytes(e.getData());
            if (d != null && runner.isRunning()) {
                lastDir = d;
                lastDirTime = SystemClock.elapsedRealtime();
                updateArrow();
            }
        } else if (Messages.PATH_STOP.equals(e.getPath()) && runner.isRunning()) {
            stopFinding(false);
            statusView.setText("Found it on the phone");
        }
    }

    /** World-frame direction (from the phone) -> this watch's screen, using the watch's orientation. */
    private void updateArrow() {
        if (!runner.isRunning()) return;
        boolean fresh = lastDir != null && SystemClock.elapsedRealtime() - lastDirTime < DIRECTION_FRESH_MS;
        if (!fresh || !orientation.isValid()) {
            arrow.clearDirection();
            return;
        }
        float[] d = orientation.worldToDevice(new float[]{lastDir.east, lastDir.north, lastDir.up});
        if (getDisplay() != null && getDisplay().getRotation() == Surface.ROTATION_180) {
            d[0] = -d[0]; // watch worn with the crown on the other side
            d[1] = -d[1];
        }
        arrow.setDirection(d[0], d[1], d[2]);
        if (++arrowUpdates % 60 == 1) {
            Log.i(RangingRunner.TAG, String.format("arrow on screen: x=%.2f y=%.2f z=%.2f", d[0], d[1], d[2]));
        }
    }

    private int arrowUpdates;
    private long lastDiag;

    /**
     * Twice a second: which way the watch's 12 o'clock faces, the bearing received from the
     * phone, and where the arrow is drawn ("DIAG watch").
     */
    private void watchDiag(double m) {
        long now = SystemClock.elapsedRealtime();
        if (now - lastDiag < 500 || !orientation.isValid()) return;
        lastDiag = now;
        float[] top = orientation.worldToDevice(new float[]{0, 0, 0}); // placeholder for symmetry
        float[] twelve = orientationDeviceToWorld(new float[]{0, 1, 0});
        float[] face = orientationDeviceToWorld(new float[]{0, 0, 1});
        String dir = "-", arrowStr = "-";
        if (lastDir != null && now - lastDirTime < DIRECTION_FRESH_MS) {
            float[] w = {lastDir.east, lastDir.north, lastDir.up};
            dir = String.format("%.0f/%.0f", FindingSession.heading(w),
                    Math.toDegrees(Math.asin(FindingSession.clamp1(w[2]))));
            float[] d = orientation.worldToDevice(w);
            double clock = Math.toDegrees(Math.atan2(d[0], d[1]));
            arrowStr = String.format("%.0f(z=%.2f)", clock < 0 ? clock + 360 : clock, d[2]);
        }
        Log.i(RangingRunner.TAG, String.format(
                "DIAG watch twelve=%.0f/%.0f faceUp=%.2f dist=%.2f dirToPhone=%s arrowClock=%s",
                FindingSession.heading(twelve), Math.toDegrees(Math.asin(FindingSession.clamp1(twelve[2]))),
                face[2], m, dir, arrowStr));
    }

    /** device -> world for the watch: (R^T)^T, i.e. the inverse of worldToDevice. */
    private float[] orientationDeviceToWorld(float[] v) {
        return orientation.deviceToWorld(v);
    }

    private final RangingRunner.Listener watchListener = new RangingRunner.Listener() {
        @Override public void onStatus(String s) {
            if (s.startsWith("Looking for")) statusView.setText("Searching…");
            else if (s.startsWith("UWB open failed")) statusView.setText("Couldn't start UWB");
        }

        @Override public void onResult(RangingData d) {
            if (d.getDistance() == null) return;
            double m = Math.max(0, d.getDistance().getMeasurement()); // can dip below 0 up close
            Trend.State t = trend.update(m, SystemClock.elapsedRealtime());
            int accent = Palette.accent(t, true);
            arrow.setDistance(m < 10 ? String.format("%.1f", m) : String.format("%.0f", m), "m");
            arrow.setAccent(accent);
            haptics.onDistance(m, t);
            updateArrow();
            watchDiag(m);
            boolean hasDir = lastDir != null && SystemClock.elapsedRealtime() - lastDirTime < DIRECTION_FRESH_MS;
            statusView.setTextColor(t == Trend.State.CLOSER || t == Trend.State.FURTHER
                    ? accent : Palette.onSurfaceVariant(true));
            statusView.setText(t == Trend.State.CLOSER ? "Getting closer"
                    : t == Trend.State.FURTHER ? "Moving away"
                    : hasDir ? "Phone found" : "Finding direction…");
        }

        @Override public void onEnded(String why) {
            Log.i(RangingRunner.TAG, "watch session ended: " + why);
            stopFinding(false);
            statusView.setTextColor(Palette.onSurfaceVariant(true));
            statusView.setText("Search ended");
        }
    };

    private void setFindButton(boolean finding) {
        findButton.setText(finding ? "Stop" : "Find phone");
        Ui.setPillColors(findButton,
                finding ? Palette.surfaceContainer(true) : Palette.NEUTRAL_DARK,
                finding ? Palette.onSurface(true) : Palette.ON_ACCENT_DARK);
        if (!finding) {
            statusView.setTextColor(Palette.onSurfaceVariant(true));
            statusView.setText("Tap to find your phone");
        }
    }

    private void buildWatchUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);

        arrow = new Arrow3DView(this);
        arrow.setIdle(true);
        root.addView(arrow, new FrameLayout.LayoutParams(-1, -1));

        statusView = Ui.text(this, "Tap to find your phone", 13, 600, Palette.onSurfaceVariant(true));
        statusView.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams top = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        top.topMargin = Ui.dp(this, 20);
        root.addView(statusView, top);

        findButton = Ui.pill(this, "Find phone", Palette.NEUTRAL_DARK, Palette.ON_ACCENT_DARK, () -> {
            if (runner.isRunning()) {
                stopFinding(true);
                statusView.setText("Stopped");
            } else {
                startFinding();
            }
        });
        findButton.setTextSize(14);
        findButton.setMinHeight(Ui.dp(this, 40));
        findButton.setPadding(Ui.dp(this, 20), Ui.dp(this, 9), Ui.dp(this, 20), Ui.dp(this, 9));
        FrameLayout.LayoutParams bottom = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bottom.bottomMargin = Ui.dp(this, 14);
        root.addView(findButton, bottom);

        setContentView(root);
        Ui.enter(statusView, 0);
        Ui.enter(findButton, 1);
    }

    // ======================= phone =======================

    private void refreshSetup() {
        if (setupList == null) return;
        setupList.removeAllViews();
        boolean nearby = granted(Manifest.permission.RANGING);
        boolean notif = granted(Manifest.permission.POST_NOTIFICATIONS);
        boolean overlay = Settings.canDrawOverlays(this);
        int i = 0;
        addSetupCard("Nearby devices", "Lets this phone measure distance and direction to your watch.",
                nearby, () -> requestPermissions(neededPermissions(), REQ_PERMS), i++);
        addSetupCard("Notifications", "Shows a quiet notification with a stop button while a search runs.",
                notif, () -> requestPermissions(neededPermissions(), REQ_PERMS), i++);
        addSetupCard("Display over other apps", "Opens the finder by itself when you're using the phone.",
                overlay, () -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()))), i++);

        boolean all = nearby && notif && overlay;
        TextView footer = Ui.text(this, all
                        ? "All set. Press Find phone on your watch — this phone answers even when it's locked."
                        : "Turn these on so your watch can find this phone.",
                15, 500, Palette.onSurfaceVariant(dark));
        footer.setPadding(Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 4), 0);
        setupList.addView(footer);
        Ui.enter(footer, i);
    }

    private void addSetupCard(String title, String body, boolean ok, Runnable fix, int index) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        int pad = Ui.dp(this, 18);
        card.setPadding(pad, pad, pad, pad);
        card.setBackground(Ui.rounded(Palette.surfaceContainer(dark), Ui.dp(this, 28)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(Ui.text(this, title, 18, 700, Palette.onSurface(dark)));
        TextView b = Ui.text(this, body, 14, 400, Palette.onSurfaceVariant(dark));
        b.setPadding(0, Ui.dp(this, 4), 0, 0);
        texts.addView(b);
        card.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView action;
        if (ok) {
            action = Ui.text(this, "✓", 22, 800, Palette.onAccent(dark));
            action.setGravity(Gravity.CENTER);
            action.setBackground(Ui.rounded(Palette.accent(Trend.State.CLOSER, dark), Ui.dp(this, 100)));
            int s = Ui.dp(this, 44);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(s, s);
            lp.leftMargin = Ui.dp(this, 12);
            card.addView(action, lp);
        } else {
            action = Ui.pill(this, "Allow", Palette.accent(Trend.State.NONE, dark), Palette.onAccent(dark), fix);
            action.setTextSize(15);
            action.setMinHeight(Ui.dp(this, 44));
            action.setPadding(Ui.dp(this, 20), Ui.dp(this, 10), Ui.dp(this, 20), Ui.dp(this, 10));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.leftMargin = Ui.dp(this, 12);
            card.addView(action, lp);
        }

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.bottomMargin = Ui.dp(this, 12);
        setupList.addView(card, clp);
        Ui.enter(card, index);
    }

    private boolean granted(String p) {
        return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    private void buildPhoneUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Palette.background(dark));
        scroll.setFillViewport(true);
        Ui.padForSystemBars(scroll);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int side = Ui.dp(this, 20);
        col.setPadding(side, Ui.dp(this, 36), side, Ui.dp(this, 24));

        LookingView hero = new LookingView(this, dark);
        hero.setAccent(Palette.accent(Trend.State.NONE, dark));
        col.addView(hero, new LinearLayout.LayoutParams(-1, Ui.dp(this, 220)));

        TextView title = Ui.text(this, "UWB Find", 40, 800, Palette.onSurface(dark));
        title.setPadding(Ui.dp(this, 4), Ui.dp(this, 8), 0, 0);
        col.addView(title);
        TextView sub = Ui.text(this, "Your watch can point you to this phone.", 17, 500,
                Palette.onSurfaceVariant(dark));
        sub.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), 0, Ui.dp(this, 24));
        col.addView(sub);

        setupList = new LinearLayout(this);
        setupList.setOrientation(LinearLayout.VERTICAL);
        col.addView(setupList);

        scroll.addView(col);
        setContentView(scroll);
        Ui.enter(title, 0);
        Ui.enter(sub, 1);
    }
}
