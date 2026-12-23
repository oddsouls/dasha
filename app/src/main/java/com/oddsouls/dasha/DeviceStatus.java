package com.oddsouls.dasha;

import android.app.KeyguardManager;
import android.content.Context;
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
        result.put("sampleUnixMs", System.currentTimeMillis());
        result.put("displayState", stateName(state));
        result.put("displayStateCode", display == null ? JSONObject.NULL : state);
        result.put("displayReportedOff", state == Display.STATE_UNKNOWN ? JSONObject.NULL : state == Display.STATE_OFF);
        result.put("interactive", power == null ? JSONObject.NULL : power.isInteractive());
        result.put("keyguardLocked", keyguard == null ? JSONObject.NULL : keyguard.isKeyguardLocked());
        result.put("deviceLocked", keyguard == null ? JSONObject.NULL : keyguard.isDeviceLocked());
        result.put("pocketModeActive", ResidentService.isPocketActive());
        result.put("proximityWakeLockSupported", ResidentService.supportsPocket(context));
        result.put("proximity", proximity == null ? JSONObject.NULL : proximity.status());
        // Android's logical display state and a proximity reading are not a physical luminance measurement.
        return result;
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
