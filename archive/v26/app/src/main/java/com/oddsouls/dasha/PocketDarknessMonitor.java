package com.oddsouls.dasha;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.Looper;

/**
 * User-enabled pocket mask with hysteresis. Actual display power-off remains
 * controlled by Android's proximity wake lock, not the black overlay.
 */
final class PocketDarknessMonitor implements SensorEventListener {
    private static final float DARK_LUX = 3f;
    private static final float BRIGHT_LUX = 10f;
    private static final long ENTER_DELAY_MS = 700;
    private static final long EXIT_DELAY_MS = 1800;
    private final SensorManager sensors;
    private final Sensor proximity;
    private final Sensor light;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean running;
    private boolean near;
    private boolean dark;
    private boolean maskRequested;
    private final Runnable apply = () -> {
        if (!running) return;
        maskRequested = near || dark;
        VoiceLaunchService.setPocketMask(maskRequested);
    };

    PocketDarknessMonitor(Context context) {
        sensors = context.getSystemService(SensorManager.class);
        proximity = sensors == null ? null : sensors.getDefaultSensor(Sensor.TYPE_PROXIMITY);
        light = sensors == null ? null : sensors.getDefaultSensor(Sensor.TYPE_LIGHT);
    }

    void start() {
        if (running) return;
        running = true;
        if (sensors == null) return;
        if (proximity != null) {
            try { sensors.registerListener(this, proximity, SensorManager.SENSOR_DELAY_NORMAL, main); }
            catch (RuntimeException ignored) {}
        }
        if (light != null) {
            try { sensors.registerListener(this, light, SensorManager.SENSOR_DELAY_NORMAL, main); }
            catch (RuntimeException ignored) {}
        }
    }

    void stop() {
        running = false;
        main.removeCallbacks(apply);
        if (sensors != null) sensors.unregisterListener(this);
        near = false;
        dark = false;
        maskRequested = false;
        VoiceLaunchService.setPocketMask(false);
    }

    @Override public void onSensorChanged(SensorEvent event) {
        if (!running || event.values.length == 0) return;
        float value = event.values[0];
        if (Float.isNaN(value) || Float.isInfinite(value) || value < 0f) return;
        boolean old = near || dark;
        if (event.sensor == proximity) near = value < proximity.getMaximumRange();
        else if (event.sensor == light) {
            if (value <= DARK_LUX) dark = true;
            else if (value >= BRIGHT_LUX) dark = false;
        }
        boolean desired = near || dark;
        if (old == desired) return;
        main.removeCallbacks(apply);
        if (desired != maskRequested)
            main.postDelayed(apply, desired ? ENTER_DELAY_MS : EXIT_DELAY_MS);
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
