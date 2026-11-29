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
import android.view.View;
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
 *  - Watch: the finder - a Material 3 shape that grows to fill the screen as you approach the phone.
 *    When idle, the shape itself is the Find phone button.
 *  - Phone: one-time setup; jumps to the Finding screen while a search is running.
 *
 * Extra "find"=true starts a search right away: used by the Find phone tile, and over adb:
 *   am start -n dev.uwbsearch.uwbtest/.MainActivity --ez find true
 */
public class MainActivity extends Activity {

    private static final int REQ_PERMS = 1;

    private boolean isWatch;
    private boolean autoFind;

    // ---- watch ----
    private RangingRunner runner;
    private ProximityView proximity;
    private TextView findButton;
    private RingButton ringButton;
    private LinearLayout controls; // Stop + Ring, shown only during a search
    private Haptics haptics;
    private PinchGesture pinch; // null when the watch has no double pinch
    private static final String HINT_START = "find_start", HINT_STOP = "find_stop";
    private final Trend trend = new Trend();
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
            pinch = PinchGesture.create(this);
            Palette.setSeed(Palette.systemSeed(this)); // follow the watch's color theme
            Palette.sendSeedIfChanged(this);            // ...and let the phone match it
            buildWatchUi();
            Wearable.getMessageClient(this).addListener(messageListener);
            // Heals a blank tile: if the app was force-stopped or updated, the system can keep
            // showing an empty cached tile until it's asked to re-fetch it.
            FindTileService.requestRefresh(this);
        } else {
            dark = Palette.isDark(this);
            Palette.loadRememberedSeed(this); // the watch's color theme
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
        if (isWatch && intent.hasExtra("demo")) showDemo(intent.getFloatExtra("demo", 3f));
    }

    /** adb screenshot hook: --ef demo <meters> shows the UI at a pretend distance (no ranging). */
    private void showDemo(float m) {
        proximity.setIdle(false);
        proximity.setDistance(m);
        Trend.State t = m <= ProximityView.NEAR_M ? Trend.State.CLOSER : m < 2 ? Trend.State.CLOSER
                : m > 6 ? Trend.State.FURTHER : Trend.State.STEADY;
        proximity.setAccent(Palette.accent(t, true));
        proximity.setStatus(m <= ProximityView.NEAR_M ? "Right here"
                : t == Trend.State.CLOSER ? "Getting closer"
                : t == Trend.State.FURTHER ? "Moving away" : "Phone nearby");
        setFindButton(true);
    }

    @Override
    protected void onPause() {
        if (isWatch && pinch != null) pinch.stop();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isWatch) {
            if (pinch != null) pinch.listen(proximity, this::onDoublePinch);
            // Watch theme changed while we were in the background (new watch face / theme)?
            int themeSeed = Palette.systemSeed(this);
            if (themeSeed != Palette.seed()) {
                Palette.setSeed(themeSeed);
                Palette.sendSeedIfChanged(this);
                if (!runner.isRunning()) proximity.setAccent(Palette.neutral(true));
                FindTileService.requestRefresh(this);
            }
        } else {
            if (FindingSession.isActive()) { // opened manually during a search
                startActivity(new Intent(this, FindingActivity.class));
                finish(); // so Back from the finder doesn't bounce straight back into it
                return;
            }
            Ringer.setListener(ringing -> runOnUiThread(this::updateRingTry));
            refreshSetup();
        }
    }

    @Override
    protected void onStop() {
        if (!isWatch) {
            Ringer.setListener(null);
            if (Ringer.isPreview()) Ringer.stop(this, false); // leaving the screen ends the sample
        }
        super.onStop();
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

    /** Double pinch = the same as tapping the visible control: start when idle, stop when searching. */
    private void onDoublePinch() {
        Log.i(RangingRunner.TAG, "double pinch (" + (runner.isRunning() ? "stop" : "start") + ")");
        proximity.pop(2.5f);
        if (runner.isRunning()) {
            pinch.consumed(HINT_STOP);
            stopFinding(true);
        } else {
            pinch.consumed(HINT_START);
            startFinding();
        }
    }

    private void startFinding() {
        if (checkSelfPermission(Manifest.permission.RANGING) != PackageManager.PERMISSION_GRANTED) {
            proximity.flashStatus("Allow Nearby devices", 3000);
            requestMissingPermissions();
            return;
        }
        UwbParams p = UwbParams.random(Palette.seed()); // carries the watch theme to the phone
        trend.reset();
        haptics.reset();
        haptics.start();
        proximity.setIdle(false);
        proximity.setAccent(Palette.accent(Trend.State.NONE, true));
        proximity.setStatus("Waking phone…");
        setFindButton(true);
        Messages.sendToAll(this, Messages.PATH_START, p.toBytes(), new Messages.SendResult() {
            @Override public void onSent(int nodes) { Log.i(RangingRunner.TAG, "start sent to " + nodes + " node(s)"); }
            @Override public void onError(String error) {
                Log.w(RangingRunner.TAG, "start send failed: " + error);
                proximity.setStatus("Can't reach phone");
            }
        });
        runner.start(p);
    }

    private void stopFinding(boolean tellPhone) {
        boolean wasRunning = runner.isRunning();
        runner.stop();
        // Same "stopped" buzz whether it was a tap, a double pinch, or the phone saying Found it.
        if (wasRunning && !isFinishing()) haptics.stop();
        proximity.setStatus(""); // idle screen has no status line (callers may flash one after)
        proximity.setIdle(true);
        proximity.setAccent(Palette.accent(Trend.State.NONE, true));
        setFindButton(false);
        if (tellPhone) Messages.sendToAll(this, Messages.PATH_STOP, new byte[0], Messages.IGNORE);
    }

    private void onWatchMessage(MessageEvent e) {
        if (Messages.PATH_RING.equals(e.getPath())) { // phone stopped ringing by itself
            runOnUiThread(() -> ringButton.setOn(false));
            return;
        }
        if (Messages.PATH_STOP.equals(e.getPath()) && runner.isRunning()) {
            stopFinding(false);
            proximity.flashStatus("Found it on the phone", 3500);
        }
    }

    private final RangingRunner.Listener watchListener = new RangingRunner.Listener() {
        @Override public void onStatus(String s) {
            if (s.startsWith("Looking for")) proximity.setStatus("Searching…");
            else if (s.startsWith("UWB open failed")) proximity.setStatus("Couldn't start UWB");
        }

        @Override public void onResult(RangingData d) {
            if (d.getDistance() == null) return;
            double m = Math.max(0, d.getDistance().getMeasurement()); // can dip below 0 up close
            Trend.State t = trend.update(m, SystemClock.elapsedRealtime());
            proximity.setDistance(m);
            proximity.setAccent(m <= ProximityView.NEAR_M
                    ? Palette.accent(Trend.State.CLOSER, true) : Palette.accent(t, true));
            haptics.onDistance(m, t);
            proximity.setStatus(m <= ProximityView.NEAR_M ? "Right here"
                    : t == Trend.State.CLOSER ? "Getting closer"
                    : t == Trend.State.FURTHER ? "Moving away" : "Phone nearby");
        }

        @Override public void onEnded(String why) {
            Log.i(RangingRunner.TAG, "watch session ended: " + why);
            stopFinding(false);
            proximity.flashStatus(why.startsWith("UWB open failed") ? "Couldn't start UWB" : "Search ended", 3000);
        }
    };

    /** Stop + Ring only exist during a search; when idle the shape itself is the button. */
    private void setFindButton(boolean finding) {
        if (finding) {
            if (controls.getVisibility() != View.VISIBLE) {
                controls.setVisibility(View.VISIBLE);
                Ui.enter(findButton, 0);
                Ui.enter(ringButton, 1);
            }
        } else {
            ringButton.setOn(false);
            if (controls.getVisibility() == View.VISIBLE) {
                controls.animate().alpha(0f).scaleX(0.8f).scaleY(0.8f).setStartDelay(0).setDuration(180)
                        .withEndAction(() -> {
                            controls.setVisibility(View.GONE);
                            controls.setAlpha(1f);
                            controls.setScaleX(1f);
                            controls.setScaleY(1f);
                        }).start();
            }
        }
    }

    private void buildWatchUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);

        proximity = new ProximityView(this);
        proximity.setOnShapeClick(this::startFinding);
        root.addView(proximity, new FrameLayout.LayoutParams(-1, -1));

        findButton = Ui.pill(this, "Stop", Palette.surfaceContainer(true), Palette.onSurface(true), () -> {
            if (runner.isRunning()) stopFinding(true);
        });
        findButton.setTextSize(14);
        findButton.setMinHeight(Ui.dp(this, 40));
        findButton.setPadding(Ui.dp(this, 20), Ui.dp(this, 9), Ui.dp(this, 20), Ui.dp(this, 9));
        findButton.setPadding(Ui.dp(this, 18), Ui.dp(this, 9), Ui.dp(this, 18), Ui.dp(this, 9));

        ringButton = new RingButton(this);
        // On = deep theme-tinted fill with a theme-colored bell, so it stands out both on black and
        // on the theme-colored shape behind it (a theme-filled button would vanish into the shape).
        ringButton.setColors(Palette.surfaceContainer(true), Palette.onSurface(true),
                Palette.onAccent(true), Palette.neutral(true));
        ringButton.setOnClickListener(v -> toggleRing());

        // Bottom row during a search: [ Stop ] (bell)
        controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.addView(findButton);
        int bell = Ui.dp(this, 40);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(bell, bell);
        blp.leftMargin = Ui.dp(this, 6);
        controls.addView(ringButton, blp);
        controls.setVisibility(View.GONE);
        FrameLayout.LayoutParams bottom = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bottom.bottomMargin = Ui.dp(this, 14);
        root.addView(controls, bottom);

        setContentView(root);
    }

    /** Bell: make the phone ring (sound at its set volume + vibration), tap again to stop. */
    private void toggleRing() {
        if (!runner.isRunning()) return;
        boolean ring = !ringButton.isOn();
        ringButton.setOn(ring);
        ringButton.performHapticFeedback(ring ? android.view.HapticFeedbackConstants.TOGGLE_ON
                : android.view.HapticFeedbackConstants.TOGGLE_OFF);
        Messages.sendToAll(this, Messages.PATH_RING, new byte[]{(byte) (ring ? 1 : 0)},
                new Messages.SendResult() {
                    @Override public void onSent(int nodes) { }
                    @Override public void onError(String error) {
                        Log.w(RangingRunner.TAG, "ring send failed: " + error);
                        ringButton.setOn(false);
                        proximity.flashStatus("Can't reach phone", 2500);
                    }
                });
    }

    // ======================= phone =======================

    private void refreshSetup() {
        if (setupList == null) return;
        setupList.removeAllViews();
        boolean nearby = granted(Manifest.permission.RANGING);
        boolean notif = granted(Manifest.permission.POST_NOTIFICATIONS);
        boolean overlay = Settings.canDrawOverlays(this);
        int i = 0;
        addSetupCard("Nearby devices", "Lets this phone measure its distance to your watch.",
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
        Ui.enter(footer, i++);

        addRingCard(i);
    }

    // ---- Ring card: volume slider + vibrate switch + "Try it" ----

    private TextView ringTry, ringBody, ringVolumeValue;

    private void addRingCard(int index) {
        int accent = Palette.accent(Trend.State.NONE, dark);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 18);
        card.setPadding(pad, pad, pad, Ui.dp(this, 10));
        card.setBackground(Ui.rounded(Palette.surfaceContainer(dark), Ui.dp(this, 28)));

        // header: title + description, "Try it" on the right
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(Ui.text(this, "Ring", 18, 700, Palette.onSurface(dark)));
        ringBody = Ui.text(this, "", 14, 400, Palette.onSurfaceVariant(dark));
        ringBody.setPadding(0, Ui.dp(this, 4), 0, 0);
        texts.addView(ringBody);
        head.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        ringTry = Ui.pill(this, "Try it", Palette.surfaceContainerHighest(dark), Palette.onSurface(dark), () -> {
            if (Ringer.isPreview()) Ringer.stop(this, false);
            else Ringer.preview(this);
        });
        ringTry.setTextSize(15);
        ringTry.setMinHeight(Ui.dp(this, 44));
        ringTry.setPadding(Ui.dp(this, 20), Ui.dp(this, 10), Ui.dp(this, 20), Ui.dp(this, 10));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        tlp.leftMargin = Ui.dp(this, 12);
        head.addView(ringTry, tlp);
        card.addView(head);

        // volume label row
        LinearLayout labels = new LinearLayout(this);
        labels.setPadding(0, Ui.dp(this, 18), 0, Ui.dp(this, 2));
        labels.addView(Ui.text(this, "Volume", 14, 600, Palette.onSurfaceVariant(dark)),
                new LinearLayout.LayoutParams(0, -2, 1f));
        ringVolumeValue = Ui.text(this, "", 14, 600, Palette.onSurface(dark));
        labels.addView(ringVolumeValue);
        card.addView(labels);

        ExpressiveSlider slider = new ExpressiveSlider(this, accent, Palette.surfaceContainerHighest(dark));
        slider.setValue(Ringer.volume(this));
        slider.setOnChange((v, done) -> {
            Ringer.setVolume(this, v);
            updateRingTexts();
        });
        card.addView(slider, new LinearLayout.LayoutParams(-1, Ui.dp(this, 44)));

        // vibrate row
        LinearLayout vib = new LinearLayout(this);
        vib.setGravity(Gravity.CENTER_VERTICAL);
        vib.setPadding(0, Ui.dp(this, 6), 0, 0);
        vib.addView(Ui.text(this, "Vibrate", 16, 600, Palette.onSurface(dark)),
                new LinearLayout.LayoutParams(0, -2, 1f));
        ExpressiveSwitch sw = new ExpressiveSwitch(this, accent, Palette.onAccent(dark),
                Palette.surfaceContainerHighest(dark), Palette.outline(dark));
        sw.setContentDescription("Vibrate");
        sw.setChecked(Ringer.vibrate(this));
        sw.setOnToggle(on -> {
            Ringer.setVibrate(this, on);
            updateRingTexts();
        });
        vib.addView(sw);
        vib.setOnClickListener(v -> sw.toggle());
        card.addView(vib);

        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.topMargin = Ui.dp(this, 20);
        clp.bottomMargin = Ui.dp(this, 12);
        setupList.addView(card, clp);
        Ui.enter(card, index);
        updateRingTexts();
        updateRingTry();
    }

    private void updateRingTexts() {
        if (ringBody == null) return;
        int v = Ringer.volume(this);
        boolean vibe = Ringer.vibrate(this);
        ringVolumeValue.setText(v == 0 ? "Off" : v + "%");
        ringBody.setText(v == 0 && !vibe
                ? "Turn on sound or vibration so this phone can ring."
                : "Tap the bell on your watch during a search. Rings even on silent.");
    }

    private void updateRingTry() {
        if (ringTry == null) return;
        boolean playing = Ringer.isPreview();
        ringTry.setText(playing ? "Stop" : "Try it");
        Ui.setPillColors(ringTry,
                playing ? Palette.accent(Trend.State.NONE, dark) : Palette.surfaceContainerHighest(dark),
                playing ? Palette.onAccent(dark) : Palette.onSurface(dark));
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
        TextView sub = Ui.text(this, "Your watch can lead you to this phone.", 17, 500,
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
