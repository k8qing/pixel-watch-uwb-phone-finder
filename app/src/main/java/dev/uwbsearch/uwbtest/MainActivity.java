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
    private boolean nearPhone; // "Right here", with hysteresis
    private final MessageClient.OnMessageReceivedListener messageListener = this::onWatchMessage;

    // ---- phone ----
    private boolean dark;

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
        proximity.setState(t);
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
                proximity.refreshTheme();
                ringButton.setColors(Palette.surfaceContainerHigh(true), Palette.onSurface(true),
                        Palette.neutral(true), Palette.onAccent(true));
                Ui.setPillColors(findButton, Palette.surfaceContainerHigh(true), Palette.onSurface(true));
            }
            // Cheap, and heals a blank tile whenever the app is opened (also when it was only
            // brought back from the background, which skips onCreate).
            FindTileService.requestRefresh(this);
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
        proximity.pop(0.03f);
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
        nearPhone = false;
        proximity.setIdle(false);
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
            double raw = Math.max(0, d.getDistance().getMeasurement()); // can dip below 0 up close
            double m = trend.filter(raw); // median of 3: no single-sample spikes
            Trend.State t = trend.update(m, SystemClock.elapsedRealtime());
            // "Right here" with hysteresis (enter <= 0.3 m, leave > 0.5 m), same as the haptics
            if (!nearPhone && m <= ProximityView.NEAR_M) nearPhone = true;
            else if (nearPhone && m > ProximityView.NEAR_EXIT_M) nearPhone = false;
            proximity.setDistance(m);
            proximity.setState(nearPhone ? Trend.State.CLOSER : t);
            haptics.onDistance(m, t);
            proximity.setStatus(nearPhone ? "Right here"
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
                controls.animate().cancel();
                controls.setAlpha(1f);
                controls.setScaleX(1f);
                controls.setScaleY(1f);
                controls.setTranslationY(0f);
                controls.setVisibility(View.VISIBLE);
                // after the shape has started morphing: Stop at 250 ms, the bell 50 ms later
                Ui.enter(findButton, 250, 12);
                Ui.enter(ringButton, 300, 12);
            }
        } else {
            ringButton.setOn(false);
            if (controls.getVisibility() == View.VISIBLE) {
                controls.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f)
                        .translationY(Ui.dp(this, 8)).setStartDelay(0).setDuration(140)
                        .setInterpolator(Motion.EMPHASIZED)
                        .withEndAction(() -> controls.setVisibility(View.GONE)).start();
            }
        }
    }

    private void buildWatchUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF000000);

        proximity = new ProximityView(this);
        proximity.setOnShapeClick(this::startFinding);
        root.addView(proximity, new FrameLayout.LayoutParams(-1, -1));

        // Stop: seed-tinted neutral (not a cold grey hole), readable on black and on the container.
        findButton = Ui.pill(this, "Stop", Palette.surfaceContainerHigh(true), Palette.onSurface(true), () -> {
            if (runner.isRunning()) stopFinding(true);
        });
        findButton.setTextSize(15);
        findButton.setMinHeight(Ui.dp(this, 40));
        findButton.setMinimumHeight(Ui.dp(this, 40));
        findButton.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);

        ringButton = new RingButton(this);
        // Off = same tonal neutral as Stop; on = theme tone 80 with a dark bell (the shape behind
        // is a dark container now, so the bright button reads clearly).
        ringButton.setColors(Palette.surfaceContainerHigh(true), Palette.onSurface(true),
                Palette.neutral(true), Palette.onAccent(true));
        ringButton.setOnClickListener(v -> toggleRing());

        // Bottom row during a search: [ Stop ] (bell)
        controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER_VERTICAL);
        int rowH = Ui.dp(this, 40);
        controls.addView(findButton, new LinearLayout.LayoutParams(-2, rowH));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(rowH, rowH);
        blp.leftMargin = Ui.dp(this, 8);
        controls.addView(ringButton, blp);
        controls.setVisibility(View.GONE);
        FrameLayout.LayoutParams bottom = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bottom.bottomMargin = Ui.dp(this, 16);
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
    // Built once; refreshSetup() only updates what changed (no rebuild, no replayed entrance).

    /** One permission row in the segmented setup group. */
    private static final class PermRow {
        FrameLayout action;
        TextView allow;
        CheckBadge badge;
        boolean ok, initialized;
    }

    private final PermRow[] perms = new PermRow[3];
    private TextView setupFooter;
    private boolean setupBuilt;

    private void refreshSetup() {
        if (!setupBuilt) return;
        boolean[] ok = {
                granted(Manifest.permission.RANGING),
                granted(Manifest.permission.POST_NOTIFICATIONS),
                Settings.canDrawOverlays(this)};
        boolean all = true;
        for (int i = 0; i < perms.length; i++) {
            setPermState(perms[i], ok[i]);
            all &= ok[i];
        }
        crossfadeText(setupFooter, all
                ? "All set. Press Find phone on your watch. This phone answers even when it's locked."
                : "Turn these on so your watch can find this phone.");
    }

    private void setPermState(PermRow row, boolean ok) {
        boolean animate = row.initialized && ok && !row.ok; // just granted: celebrate a little
        row.ok = ok;
        row.initialized = true;
        if (ok) {
            if (animate && Motion.on()) {
                row.allow.animate().alpha(0f).scaleX(0.8f).scaleY(0.8f).setDuration(120)
                        .setInterpolator(Motion.EMPHASIZED)
                        .withEndAction(() -> row.allow.setVisibility(View.GONE)).start();
                row.badge.show(true);
                row.badge.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);
            } else {
                row.allow.setVisibility(View.GONE);
                row.badge.show(false);
            }
        } else {
            row.badge.hide();
            row.allow.animate().cancel();
            row.allow.setAlpha(1f);
            row.allow.setScaleX(1f);
            row.allow.setScaleY(1f);
            row.allow.setVisibility(View.VISIBLE);
        }
    }

    private static void crossfadeText(TextView v, String text) {
        if (text.contentEquals(v.getText())) return;
        if (!Motion.on() || v.getText().length() == 0) { v.setText(text); return; }
        v.animate().cancel();
        v.animate().alpha(0f).setStartDelay(0).setDuration(120).setInterpolator(Motion.EMPHASIZED)
                .withEndAction(() -> {
                    v.setText(text);
                    v.animate().alpha(1f).setDuration(180).setInterpolator(Motion.EMPHASIZED).start();
                }).start();
    }

    /** Card background for position i of n in a segmented group: 24 dp outside, 6 dp inside. */
    private android.graphics.drawable.GradientDrawable segment(int i, int n) {
        float big = Ui.dp(this, 24), small = Ui.dp(this, 6);
        float top = i == 0 ? big : small, bottom = i == n - 1 ? big : small;
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setColor(Palette.surfaceContainer(dark));
        d.setCornerRadii(new float[]{top, top, top, top, bottom, bottom, bottom, bottom});
        return d;
    }

    private View permRow(PermRow row, String title, String body, Runnable fix, int i, int n) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setMinimumHeight(Ui.dp(this, 72));
        card.setPadding(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16));
        card.setBackground(segment(i, n));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(Ui.text(this, title, 16, Ui.W_LABEL, Palette.onSurface(dark)));
        TextView b = Ui.text(this, body, 14, 400, Palette.onSurfaceVariant(dark));
        b.setLineSpacing(0f, 1.15f);
        b.setPadding(0, Ui.dp(this, 2), 0, 0);
        texts.addView(b);
        card.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));

        // The action slot holds either the Allow button or the check badge (same place).
        row.action = new FrameLayout(this);
        row.allow = Ui.pill(this, "Allow", Palette.accent(Trend.State.NONE, dark), Palette.onAccent(dark), fix);
        row.allow.setTextSize(14);
        row.allow.setMinHeight(Ui.dp(this, 40));
        row.allow.setPadding(Ui.dp(this, 20), 0, Ui.dp(this, 20), 0);
        row.action.addView(row.allow, new FrameLayout.LayoutParams(-2, Ui.dp(this, 40), Gravity.CENTER));
        row.badge = new CheckBadge(this, Palette.container(Trend.State.NONE, dark),
                Palette.onContainer(Trend.State.NONE, dark));
        int s = Ui.dp(this, 32);
        row.action.addView(row.badge, new FrameLayout.LayoutParams(s, s, Gravity.CENTER));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-2, -2);
        alp.leftMargin = Ui.dp(this, 12);
        card.addView(row.action, alp);
        return card;
    }

    // ---- Ring card: volume slider + vibrate switch + "Try it" ----

    private TextView ringTry, ringBody, ringVolumeValue;

    private View ringCard() {
        int accent = Palette.accent(Trend.State.NONE, dark);
        int container = Palette.container(Trend.State.NONE, dark);
        int onContainer = Palette.onContainer(Trend.State.NONE, dark);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 20);
        card.setPadding(pad, pad, pad, Ui.dp(this, 8));
        card.setBackground(Ui.rounded(Palette.surfaceContainer(dark), Ui.dp(this, 24)));

        // header: title + description, "Try it" on the right (top-aligned with the title)
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.TOP);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(Ui.text(this, "Ring", 16, Ui.W_LABEL, Palette.onSurface(dark)));
        ringBody = Ui.text(this, "", 14, 400, Palette.onSurfaceVariant(dark));
        ringBody.setLineSpacing(0f, 1.15f);
        ringBody.setPadding(0, Ui.dp(this, 2), 0, 0);
        texts.addView(ringBody);
        head.addView(texts, new LinearLayout.LayoutParams(0, -2, 1f));
        ringTry = Ui.pill(this, "Try it", container, onContainer, () -> {
            if (Ringer.isPreview()) Ringer.stop(this, false);
            else Ringer.preview(this);
        });
        ringTry.setTextSize(14);
        ringTry.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
        // same width for "Try it" and "Stop", so the button doesn't jump when it changes
        float wTry = ringTry.getPaint().measureText("Try it"), wStop = ringTry.getPaint().measureText("Stop");
        ringTry.setMinWidth((int) Math.ceil(Math.max(wTry, wStop)) + Ui.dp(this, 32));
        ringTry.setMinimumWidth(ringTry.getMinWidth());
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, Ui.dp(this, 40));
        tlp.leftMargin = Ui.dp(this, 12);
        head.addView(ringTry, tlp);
        card.addView(head);

        // volume label row
        LinearLayout labels = new LinearLayout(this);
        labels.setGravity(Gravity.CENTER_VERTICAL);
        labels.setPadding(0, Ui.dp(this, 20), 0, 0);
        labels.addView(Ui.text(this, "Volume", 16, Ui.W_BODY, Palette.onSurface(dark)),
                new LinearLayout.LayoutParams(0, -2, 1f));
        // Right-aligned, so changing digit widths don't shift anything; no 'tnum' needed (in this
        // font tabular figures look like a typewriter face next to "Volume").
        ringVolumeValue = Ui.text(this, "", 14, Ui.W_LABEL, Palette.onSurfaceVariant(dark));
        labels.addView(ringVolumeValue);
        card.addView(labels);

        ExpressiveSlider slider = new ExpressiveSlider(this, accent, container);
        slider.setValue(Ringer.volume(this));
        slider.setOnChange((v, done) -> {
            Ringer.setVolume(this, v);
            updateRingTexts();
        });
        card.addView(slider, new LinearLayout.LayoutParams(-1, Ui.dp(this, 44)));

        // vibrate row
        LinearLayout vib = new LinearLayout(this);
        vib.setGravity(Gravity.CENTER_VERTICAL);
        vib.setMinimumHeight(Ui.dp(this, 56));
        vib.addView(Ui.text(this, "Vibrate", 16, Ui.W_BODY, Palette.onSurface(dark)),
                new LinearLayout.LayoutParams(0, -2, 1f));
        ExpressiveSwitch sw = new ExpressiveSwitch(this, accent, Palette.onAccent(dark),
                Palette.surfaceContainerHighest(dark), Palette.outline(dark),
                dark ? Palette.onContainer(Trend.State.NONE, true) : Palette.accent(Trend.State.NONE, false));
        sw.setContentDescription("Vibrate");
        sw.setChecked(Ringer.vibrate(this));
        sw.setOnToggle(on -> {
            Ringer.setVibrate(this, on);
            updateRingTexts();
        });
        vib.addView(sw);
        vib.setOnClickListener(v -> sw.toggle());
        card.addView(vib);

        updateRingTexts();
        updateRingTry();
        return card;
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
        crossfadeText(ringTry, playing ? "Stop" : "Try it");
        Ui.setPillColors(ringTry,
                playing ? Palette.accent(Trend.State.NONE, dark) : Palette.container(Trend.State.NONE, dark),
                playing ? Palette.onAccent(dark) : Palette.onContainer(Trend.State.NONE, dark));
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
        int side = Ui.dp(this, 16);
        col.setPadding(side, Ui.dp(this, 24), side, Ui.dp(this, 24));

        LookingView hero = new LookingView(this, dark);
        hero.setStatic(true);
        col.addView(hero, new LinearLayout.LayoutParams(-1, Ui.dp(this, 200)));

        TextView title = Ui.text(this, "UWB Find", 36, Ui.W_DISPLAY, Palette.onSurface(dark));
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, Ui.dp(this, 8), 0, 0);
        col.addView(title);
        TextView sub = Ui.text(this, "Your watch can lead you to this phone.", 16, Ui.W_BODY,
                Palette.onSurfaceVariant(dark));
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 24));
        col.addView(sub);

        String[][] info = {
                {"Nearby devices", "Lets this phone measure its distance to your watch."},
                {"Notifications", "Shows a quiet notification with a stop button while a search runs."},
                {"Display over other apps", "Opens the finder by itself when you're using the phone."}};
        Runnable askRuntime = () -> requestPermissions(neededPermissions(), REQ_PERMS);
        Runnable[] fixes = {askRuntime, askRuntime, () -> startActivity(new Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())))};
        java.util.List<View> stagger = new java.util.ArrayList<>();
        stagger.add(hero);
        stagger.add(title);
        stagger.add(sub);
        for (int i = 0; i < perms.length; i++) {
            perms[i] = new PermRow();
            View row = permRow(perms[i], info[i][0], info[i][1], fixes[i], i, perms.length);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            if (i > 0) lp.topMargin = Ui.dp(this, 2);
            col.addView(row, lp);
            stagger.add(row);
        }

        setupFooter = Ui.text(this, "", 14, Ui.W_BODY, Palette.onSurfaceVariant(dark));
        setupFooter.setLineSpacing(0f, 1.15f);
        setupFooter.setPadding(Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 20), Ui.dp(this, 28));
        col.addView(setupFooter);
        stagger.add(setupFooter);

        View ring = ringCard();
        col.addView(ring, new LinearLayout.LayoutParams(-1, -2));
        stagger.add(ring);

        scroll.addView(col);
        setContentView(scroll);
        setupBuilt = true;
        refreshSetup();
        // Entrance plays once, when the screen is first built.
        for (int i = 0; i < stagger.size(); i++) Ui.enter(stagger.get(i), i);
    }
}
