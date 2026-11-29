package dev.uwbsearch.uwbtest;

import android.content.Context;
import android.util.Log;
import android.view.View;

import java.lang.reflect.Method;
import java.util.function.Consumer;

/**
 * Double pinch ("primary action") on Wear OS 7 watches, e.g. Pixel Watch 4.
 *
 * The API lives in the watch's `wear-sdk` system library (com.google.wear.input.GestureInputManager),
 * which Google doesn't publish as a build-time jar, so it's called through reflection. Signatures
 * were read from /system/framework/wear-sdk.jar on the user's watch:
 *   Sdk.getWearManager(Context, Class) -> Object
 *   GestureInputManager.addGestureEventListener(int[], View, Executor, Consumer<GestureEvent>)
 *   GestureInputManager.removeGestureEventListener(Consumer)
 *   GestureInputManager.isActionEnabled(int), notifyGestureConsumed(String, int)
 *   GestureEvent.getAction(); GestureEvent.ACTION_PRIMARY = 1
 * Events arrive only while the given view's window has focus and the screen is on, and only when
 * the watch is worn (gestures are disabled off-body).
 * On the phone, or any device without the feature, every method is a harmless no-op.
 */
final class PinchGesture {

    static final String FEATURE = "com.google.wear.feature.GESTURE_DETECTION";
    static final int ACTION_PRIMARY = 1;

    private final Object manager;
    private final Class<?> managerClass;
    private Consumer<Object> listener;

    private PinchGesture(Object manager, Class<?> managerClass) {
        this.manager = manager;
        this.managerClass = managerClass;
    }

    /** Returns null when double pinch isn't available on this device. */
    static PinchGesture create(Context ctx) {
        if (!ctx.getPackageManager().hasSystemFeature(FEATURE)) return null;
        try {
            Class<?> sdk = Class.forName("com.google.wear.Sdk");
            Class<?> gim = Class.forName("com.google.wear.input.GestureInputManager");
            Object m = sdk.getMethod("getWearManager", Context.class, Class.class).invoke(null, ctx, gim);
            return m == null ? null : new PinchGesture(m, gim);
        } catch (Throwable t) {
            Log.w(RangingRunner.TAG, "double pinch unavailable: " + t);
            return null;
        }
    }

    /** Subscribes to the primary action (double pinch) while `view`'s window has focus. */
    void listen(View view, Runnable onPinch) {
        stop();
        listener = event -> {
            try {
                int action = (int) event.getClass().getMethod("getAction").invoke(event);
                if (action == ACTION_PRIMARY) onPinch.run();
            } catch (Throwable t) {
                Log.w(RangingRunner.TAG, "gesture event", t);
            }
        };
        try {
            managerClass.getMethod("addGestureEventListener", int[].class, View.class,
                            java.util.concurrent.Executor.class, Consumer.class)
                    .invoke(manager, new int[]{ACTION_PRIMARY}, view, view.getContext().getMainExecutor(), listener);
            Log.i(RangingRunner.TAG, "double pinch listening (enabled=" + isEnabled() + ")");
        } catch (Throwable t) {
            Log.w(RangingRunner.TAG, "double pinch subscribe failed: " + t);
            listener = null;
        }
    }

    void stop() {
        if (listener == null) return;
        try {
            managerClass.getMethod("removeGestureEventListener", Consumer.class).invoke(manager, listener);
        } catch (Throwable t) {
            Log.w(RangingRunner.TAG, "double pinch unsubscribe failed: " + t);
        }
        listener = null;
    }

    /** False when the user turned gestures off, or the watch isn't on a wrist. */
    boolean isEnabled() {
        return callBool("isActionEnabled", new Class<?>[]{int.class}, ACTION_PRIMARY);
    }

    /** Tells the system the gesture was used (it tracks this for its own gesture education). */
    void consumed(String experience) {
        call("notifyGestureConsumed", new Class<?>[]{String.class, int.class}, experience, ACTION_PRIMARY);
    }

    private boolean callBool(String name, Class<?>[] types, Object... args) {
        Object r = call(name, types, args);
        return r instanceof Boolean && (Boolean) r;
    }

    private Object call(String name, Class<?>[] types, Object... args) {
        try {
            Method m = managerClass.getMethod(name, types);
            return m.invoke(manager, args);
        } catch (Throwable t) {
            Log.w(RangingRunner.TAG, "double pinch " + name + " failed: " + t);
            return null;
        }
    }
}
