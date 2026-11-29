package dev.uwbsearch.uwbtest;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;

/**
 * Device orientation from the fused rotation-vector sensor (compass + gyro + accelerometer).
 * World frame: x = East, y = North, z = Up. Device frame: x = right, y = top, z = out of screen.
 */
final class OrientationTracker implements SensorEventListener {

    interface Callback { void onOrientation(); }

    private final SensorManager sm;
    private final float[] r = new float[9];
    private volatile boolean valid;
    private Callback callback;

    OrientationTracker(Context ctx) {
        sm = ctx.getSystemService(SensorManager.class);
    }

    boolean start(Callback cb) {
        callback = cb;
        Sensor s = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR);
        if (s == null) return false;
        return sm.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME);
    }

    void stop() {
        sm.unregisterListener(this);
        valid = false;
        callback = null;
    }

    boolean isValid() {
        return valid;
    }

    /** world = R * device */
    float[] deviceToWorld(float[] d) {
        return new float[]{
                r[0] * d[0] + r[1] * d[1] + r[2] * d[2],
                r[3] * d[0] + r[4] * d[1] + r[5] * d[2],
                r[6] * d[0] + r[7] * d[1] + r[8] * d[2]};
    }

    /** device = R^T * world */
    float[] worldToDevice(float[] w) {
        return new float[]{
                r[0] * w[0] + r[3] * w[1] + r[6] * w[2],
                r[1] * w[0] + r[4] * w[1] + r[7] * w[2],
                r[2] * w[0] + r[5] * w[1] + r[8] * w[2]};
    }

    @Override public void onSensorChanged(SensorEvent e) {
        SensorManager.getRotationMatrixFromVector(r, e.values);
        valid = true;
        if (callback != null) callback.onOrientation();
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }
}
