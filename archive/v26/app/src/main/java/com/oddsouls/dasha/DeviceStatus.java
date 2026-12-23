package com.oddsouls.dasha;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import android.hardware.display.DisplayManager;
import android.os.PowerManager;
import android.view.Display;
import org.json.JSONException;
import org.json.JSONObject;

/** Public Android APIs; no Shizuku, root, or permission escalation. */
final class DeviceStatus {
    private DeviceStatus() {}

    static JSONObject read(Context context, ProximityMonitor proximity) throws JSONException {
        PowerManager power = context.getSystemService(PowerManager.class);
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        DisplayManager displays = context.getSystemService(DisplayManager.class);
        Display display = displays == null ? null : displays.getDisplay(Display.DEFAULT_DISPLAY);
        int state = display == null ? Display.STATE_UNKNOWN : display.getState();
        JSONObject result = new JSONObject();
        long sampleUnixMs = System.currentTimeMillis();
        result.put("sampleUnixMs", sampleUnixMs);
        result.put("deviceTime", timeStatus(sampleUnixMs));
        result.put("displayState", stateName(state));
        result.put("displayStateCode", display == null ? JSONObject.NULL : state);
        result.put("displayReportedOff", state == Display.STATE_UNKNOWN ? JSONObject.NULL : state == Display.STATE_OFF);
        result.put("interactive", power == null ? JSONObject.NULL : power.isInteractive());
        result.put("keyguardLocked", keyguard == null ? JSONObject.NULL : keyguard.isKeyguardLocked());
        result.put("deviceLocked", keyguard == null ? JSONObject.NULL : keyguard.isDeviceLocked());
        result.put("pocketModeActive", ResidentService.isPocketActive());
        result.put("blackMaskVisible", VoiceLaunchService.isPocketMaskVisible());
        result.put("proximityWakeLockSupported", ResidentService.supportsPocket(context));
        result.put("proximity", proximity == null ? JSONObject.NULL : proximity.status());
        result.put("battery", batteryStatus(context));
        // Android's logical display state and a proximity reading are not a physical luminance measurement.
        return result;
    }

    /** BatteryManager values can be absent or unsupported on a particular fuel gauge. */
    static JSONObject timeStatus(long sampleUnixMs) throws JSONException {
        ZonedDateTime local = Instant.ofEpochMilli(sampleUnixMs).atZone(ZoneId.systemDefault());
        return new JSONObject().put("unixMs", sampleUnixMs)
                .put("localIso", local.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
                .put("zoneId", local.getZone().getId())
                .put("utcOffset", local.getOffset().getId());
    }

    static Integer batteryPercent(Context context) {
        BatteryManager bm = context.getSystemService(BatteryManager.class);
        if (bm == null) return null;
        Integer percent = property(bm, BatteryManager.BATTERY_PROPERTY_CAPACITY);
        return percent != null && percent >= 0 && percent <= 100 ? percent : null;
    }

    static JSONObject batteryStatus(Context context) throws JSONException {
        JSONObject battery = new JSONObject();
        battery.put("available", false);
        BatteryManager bm = context.getSystemService(BatteryManager.class);
        if (bm == null) return battery.put("errorCode", "BATTERY_MANAGER_UNAVAILABLE");
        battery.put("available", true);
        try {
            Integer capacity = batteryPercent(context);
            Integer now = property(bm, BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
            Integer average = property(bm, BatteryManager.BATTERY_PROPERTY_CURRENT_AVERAGE);
            Integer charge = property(bm, BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER);
            Intent info = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            int voltage = info == null ? -1 : info.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
            int plugged = info == null ? -1 : info.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1);
            battery.put("percent", capacity != null ? capacity : JSONObject.NULL);
            battery.put("currentNowMa", now == null ? JSONObject.NULL : now / 1000.0);
            battery.put("currentAverageMa", average == null ? JSONObject.NULL : average / 1000.0);
            battery.put("chargeCounterMicroAh", charge == null ? JSONObject.NULL : charge);
            battery.put("voltageMv", voltage > 0 ? voltage : JSONObject.NULL);
            battery.put("netBatteryPowerMwApprox", now == null || voltage <= 0
                    ? JSONObject.NULL : ((double) now * voltage) / 1000000.0);
            battery.put("charging", bm.isCharging());
            battery.put("plugged", plugged < 0 ? JSONObject.NULL : plugged != 0);
            battery.put("currentSign", "negative=discharging; positive=charging");
            battery.put("sampleUnixMs", System.currentTimeMillis());
        } catch (RuntimeException error) {
            battery.put("errorCode", "BATTERY_READ_FAILED");
            battery.put("exceptionType", error.getClass().getSimpleName());
        }
        return battery;
    }

    private static Integer property(BatteryManager bm, int property) {
        try {
            int value = bm.getIntProperty(property);
            return value == Integer.MIN_VALUE ? null : value;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static String stateName(int state) {
        switch (state) {
            case Display.STATE_OFF: return "off";
            case Display.STATE_ON: return "on";
            case Display.STATE_DOZE: return "doze";
            case Display.STATE_DOZE_SUSPEND: return "doze_suspend";
            case Display.STATE_VR: return "vr";
            case Display.STATE_ON_SUSPEND: return "on_suspend";
            default: return "unknown";
        }
    }
}
