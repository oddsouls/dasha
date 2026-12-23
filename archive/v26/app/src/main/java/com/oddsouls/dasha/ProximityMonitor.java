package com.oddsouls.dasha;

import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.SystemClock;
import org.json.JSONException;
import org.json.JSONObject;

/** Reads the app-level sensor API, not the privileged SensorService dump. */
final class ProximityMonitor implements SensorEventListener {
    private final SensorManager sensors;
    private final Sensor proximity;
    private boolean listening;
    private float distance = Float.NaN;
    private long sampleElapsedMs = -1;
    private long sampleWallMs = -1;

    ProximityMonitor(Context context) {
        sensors = context.getSystemService(SensorManager.class);
        proximity = sensors == null ? null : sensors.getDefaultSensor(Sensor.TYPE_PROXIMITY);
    }

    synchronized void start() {
        if (listening || proximity == null) return;
        try {
            listening = sensors.registerListener(this, proximity, SensorManager.SENSOR_DELAY_NORMAL);
        } catch (RuntimeException ignored) {
            listening = false;
        }
    }

    synchronized void stop() {
        if (listening) sensors.unregisterListener(this);
        listening = false;
        distance = Float.NaN;
        sampleElapsedMs = -1;
        sampleWallMs = -1;
    }

    @Override public synchronized void onSensorChanged(SensorEvent event) {
        if (!listening || event.sensor != proximity || event.values.length == 0) return;
        float value = event.values[0];
        if (Float.isNaN(value) || Float.isInfinite(value) || value < 0f) return;
        distance = value;
        sampleElapsedMs = event.timestamp / 1000000L;
        sampleWallMs = System.currentTimeMillis();
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {}

    synchronized JSONObject status() throws JSONException {
        boolean known = listening && !Float.isNaN(distance) && proximity.getMaximumRange() > 0;
        JSONObject result = new JSONObject();
        result.put("available", proximity != null);
        result.put("listening", listening);
        result.put("state", !known ? "unknown" : distance < proximity.getMaximumRange() ? "near" : "far");
        result.put("distanceCm", known ? distance : JSONObject.NULL);
        result.put("maximumRangeCm", proximity != null ? proximity.getMaximumRange() : JSONObject.NULL);
        result.put("lastSampleUnixMs", known ? sampleWallMs : JSONObject.NULL);
        result.put("lastSampleAgeMs", known ?
                Math.max(0L, SystemClock.elapsedRealtime() - sampleElapsedMs) : JSONObject.NULL);
        return result;
    }
}
