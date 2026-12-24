package com.oddsouls.dasha;

import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

final class PocketDarknessMonitor implements SensorEventListener {
    private final ResidentService host;
    private final SensorManager sensors;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final PocketState state = new PocketState();
    private final Runnable apply = this::apply;
    private boolean running;
    private Sensor light, proximity;
    private long scheduledAt = -1;
    private long nextRetry;

    PocketDarknessMonitor(ResidentService host) {
        this.host = host;
        sensors = host.getSystemService(SensorManager.class);
    }

    private Sensor connect(int type) {
        if (sensors == null) return null;
        try {
            Sensor sensor = sensors.getDefaultSensor(type);
            if (sensor != null && sensors.registerListener(this, sensor,
                    SensorManager.SENSOR_DELAY_NORMAL, main)) return sensor;
        } catch (RuntimeException unavailable) {
            // Retry this sensor independently while the other one continues reporting.
        }
        return null;
    }

    void start() {
        running = true;
        reconnectMissing();
    }

    void reconnectMissing() {
        if (!running || (light != null && proximity != null)) return;
        long now = SystemClock.uptimeMillis();
        if (now < nextRetry) return;
        nextRetry = now + 15_000;
        if (light == null) light = connect(Sensor.TYPE_LIGHT);
        if (proximity == null) proximity = connect(Sensor.TYPE_PROXIMITY);
        if (light == null || proximity == null)
            ErrorLog.write(host, "Не подключены датчики · " + (light == null ? "свет " : "")
                    + (proximity == null ? "приближение" : ""));
    }

    void stop() {
        running = false;
        main.removeCallbacks(apply);
        if (sensors != null) sensors.unregisterListener(this);
    }

    String details() {
        String lightStatus = light == null ? "недоступен" : state.lightStatus();
        String proximityStatus = proximity == null ? "недоступен" : state.proximityStatus();
        return "Свет — " + lightStatus + " · Датчик приближения — " + proximityStatus;
    }

    @Override public void onSensorChanged(SensorEvent event) {
        if (!running || event.values.length == 0) return;
        if (event.sensor != proximity && event.sensor != light) return;
        long now = SystemClock.uptimeMillis();
        state.sample(event.sensor == proximity, event.values[0], event.sensor.getMaximumRange(), now);
        schedule(now);
    }

    private void schedule(long now) {
        long delay = state.delay(now);
        long due = delay < 0 ? -1 : now + delay;
        if (due == scheduledAt) return;
        main.removeCallbacks(apply);
        scheduledAt = due;
        if (due >= 0) main.postAtTime(apply, due);
    }

    private void apply() {
        scheduledAt = -1;
        if (!running) return;
        long now = SystemClock.uptimeMillis();
        host.setPocket(state.update(now));
        schedule(now);
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}
}
