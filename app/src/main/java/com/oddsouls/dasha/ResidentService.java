package com.oddsouls.dasha;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.content.Intent;
import android.os.Handler;
import android.os.Build;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

public final class ResidentService extends Service {
    private static final String CHANNEL = "dasha_resident_v2";
    private static final String START_POCKET = "com.oddsouls.dasha.START_POCKET";
    private static final String STOP_POCKET = "com.oddsouls.dasha.STOP_POCKET";
    private static final String EXTRA_MINUTES = "duration_minutes";
    private static final String START_NATIVE_MCP = "com.oddsouls.dasha.START_NATIVE_MCP";
    private static final String ENSURE_NATIVE_MCP = "com.oddsouls.dasha.ENSURE_NATIVE_MCP";
    private static final String STOP_NATIVE_MCP = "com.oddsouls.dasha.STOP_NATIVE_MCP";
    private NativeMcpController nativeMcp;
    private PocketDarknessMonitor pocketMaskMonitor;
    private int sessionMinutes;
    private static volatile boolean pocketActive;
    private PowerManager.WakeLock cpuLock;
    private PowerManager.WakeLock proximityLock;
    private PowerManager.WakeLock displayAwakeLock;
    private boolean screenReceiverRegistered;
    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            PowerManager pm = getSystemService(PowerManager.class);
            // Proximity blanking normally leaves Android interactive; actual sleep does not.
            if (pocketActive && Intent.ACTION_SCREEN_OFF.equals(intent.getAction())
                    && pm != null && !pm.isInteractive()) stopPocketMode();
        }
    };
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable expire = () -> stopPocketMode();
    
    public static boolean start(Context context) { return dispatch(context, null); }
    public static boolean startPocket(Context context, int minutes) {
        Intent intent = new Intent(context, ResidentService.class).setAction(START_POCKET);
        intent.putExtra(EXTRA_MINUTES, minutes);
        return dispatchIntent(context, intent);
    }
    public static boolean stopPocket(Context context) { return dispatch(context, STOP_POCKET); }
    static boolean startNativeMcp(Context context) {
        NativeMcpController.setEnabled(context, true);
        return dispatch(context, START_NATIVE_MCP);
    }
    static boolean stopNativeMcp(Context context) {
        NativeMcpController.setEnabled(context, false);
        return dispatch(context, STOP_NATIVE_MCP);
    }
    static boolean ensureNativeMcp(Context context) {
        return !NativeMcpController.enabled(context) || dispatch(context, ENSURE_NATIVE_MCP);
    }
    static boolean nativeMcpRequested() { return current != null && current.nativeMcp != null && current.nativeMcp.requested(); }
    static String nativeMcpStatus() { return current == null || current.nativeMcp == null ? "служба не запущена" : current.nativeMcp.status(); }
    static String nativePairingToken() { return current == null || current.nativeMcp == null ? null : current.nativeMcp.pairingToken(); }
    public static boolean isPocketActive() { return pocketActive; }
    public static boolean supportsPocket(Context context) {
        PowerManager pm = context.getSystemService(PowerManager.class);
        return pm != null && pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK);
    }
    private static boolean dispatch(Context context, String action) {
        Intent intent = new Intent(context, ResidentService.class);
        intent.setAction(action);
        return dispatchIntent(context, intent);
    }
    private static boolean dispatchIntent(Context context, Intent intent) {
        try { context.startForegroundService(intent); return true; }
        catch (Exception error) { android.util.Log.e("DashaResident", "Unable to start foreground service", error); return false; }
    }
    @Override public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Даша работает", NotificationManager.IMPORTANCE_LOW));
        current = this;
        nativeMcp = new NativeMcpController(this, this::refreshNotification);
        pocketMaskMonitor = new PocketDarknessMonitor(this);
        startForeground(10, notification());
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(screenReceiver, filter);
        screenReceiverRegistered = true;
    }

    private static ResidentService current;
    private static String detail = "";

    static void report(String text) {
        detail = text;
        if (current != null) current.refreshNotification();
    }

    private Notification notification() {
        boolean enabled = ModeTile.usesAccessibility(this);
        Intent open = new Intent(this, MainActivity.class);
        open.setAction("com.oddsouls.dasha.SHOW_MENU");
        open.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pending = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent change = new Intent(this, ResidentService.class).setAction(enabled ? "DIRECT" : "ACCESS");
        PendingIntent toggle = PendingIntent.getService(this, 1, change, PendingIntent.FLAG_IMMUTABLE);
        String text = detail.isEmpty() ? "Открыть меню" : detail;
        text += "\nMCP " + (NativeMcpController.enabled(this) ? "включён" : "отключён") + " · " + nativeMcpStatus();
        if (pocketActive) {
            text = "Карманный режим · " + (sessionMinutes == 0 ? "бессрочно" : sessionMinutes + " мин") + "\n" + text;
        }
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_dasha_notification)
            .setContentTitle("Даша · " + ModeTile.label(enabled))
            .setContentText(text)
            .setStyle(new Notification.BigTextStyle().bigText(text))
            .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null, ModeTile.label(!enabled), toggle).build())
            .setContentIntent(pending)
            .setOnlyAlertOnce(true)
            .setOngoing(true);
        Intent nativeToggleIntent = new Intent(this, ResidentService.class)
                .setAction(NativeMcpController.enabled(this) ? STOP_NATIVE_MCP : START_NATIVE_MCP);
        PendingIntent nativeToggle = PendingIntent.getService(this, 5, nativeToggleIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        builder.addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null,
                NativeMcpController.enabled(this) ? "Отключить MCP" : "Включить MCP", nativeToggle).build());
        Intent mcp = getPackageManager().getLaunchIntentForPackage(VoiceLaunchService.MCP);
        if (mcp != null) {
            PendingIntent manual = PendingIntent.getActivity(this, 2, mcp, PendingIntent.FLAG_IMMUTABLE);
            builder.addAction(new Notification.Action.Builder((android.graphics.drawable.Icon) null, "Открыть MCP", manual).build());
        }
        if (pocketActive) {
            Intent stop = new Intent(this, ResidentService.class).setAction(STOP_POCKET);
            PendingIntent stopPending = PendingIntent.getService(this, 1, stop, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            builder.addAction(new Notification.Action.Builder(null, "Выключить режим", stopPending).build());
        }
        return builder.build();
    }
    private void refreshNotification() {
        getSystemService(NotificationManager.class).notify(10, notification());
    }
    private void startPocketMode(int minutes) {
        if (minutes < 0 || minutes > 1440) return;
        KeyguardManager keyguard = getSystemService(KeyguardManager.class);
        PowerManager pm = getSystemService(PowerManager.class);
        // Only start in an already unlocked user session; never dismiss the keyguard.
        if (keyguard == null || keyguard.isKeyguardLocked() || !supportsPocket(this)) {
            android.util.Log.w("DashaResident", "Pocket mode requires an unlocked device and supported proximity wake lock");
            return;
        }
        releaseLocks();
        try {
            cpuLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Dasha:PocketCpu");
            // Keep the unlocked session awake when the proximity sensor is clear.
            // The proximity lock should still blank the panel when covered (verify on Vivo).
            displayAwakeLock = pm.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "Dasha:PocketInteractive");
            displayAwakeLock.setReferenceCounted(false);
            proximityLock = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "Dasha:PocketDisplay");
            cpuLock.setReferenceCounted(false);
            proximityLock.setReferenceCounted(false);
            sessionMinutes = minutes;
            if (minutes == 0) {
                cpuLock.acquire();
                displayAwakeLock.acquire();
                proximityLock.acquire();
            } else {
                long durationMs = minutes * 60_000L;
                cpuLock.acquire(durationMs);
                displayAwakeLock.acquire(durationMs);
                proximityLock.acquire(durationMs);
                handler.postDelayed(expire, durationMs);
            }
            pocketActive = true;
            pocketMaskMonitor.start();
        } catch (RuntimeException error) {
            releaseLocks();
            android.util.Log.e("DashaResident", "Pocket mode unavailable", error);
        }
        refreshNotification();
    }
    private void releaseLocks() {
        handler.removeCallbacks(expire);
        pocketActive = false;
        if (pocketMaskMonitor != null) pocketMaskMonitor.stop();
        if (displayAwakeLock != null && displayAwakeLock.isHeld()) displayAwakeLock.release();
        if (proximityLock != null && proximityLock.isHeld()) proximityLock.release();
        if (cpuLock != null && cpuLock.isHeld()) cpuLock.release();
        displayAwakeLock = null;
        proximityLock = null;
        cpuLock = null;
    }
    private void stopPocketMode() {
        releaseLocks();
        refreshNotification();
    }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (START_POCKET.equals(action)) startPocketMode(intent.getIntExtra(EXTRA_MINUTES, 0));
        else if (STOP_POCKET.equals(action)) stopPocketMode();
        else if (START_NATIVE_MCP.equals(action)) {
            NativeMcpController.setEnabled(this, true);
            nativeMcp.start();
        }
        else if (ENSURE_NATIVE_MCP.equals(action)) {
            if (NativeMcpController.enabled(this)) nativeMcp.start();
        }
        else if (STOP_NATIVE_MCP.equals(action)) {
            NativeMcpController.setEnabled(this, false);
            nativeMcp.stop();
        }
        if ("ACCESS".equals(action) || "DIRECT".equals(action)) {
            ModeTile.select(this, "ACCESS".equals(action));
        }
        return START_STICKY;
    }
    @Override public void onDestroy() {
        current = null;
        if (nativeMcp != null) nativeMcp.stop();
        releaseLocks();
        if (screenReceiverRegistered) {
            unregisterReceiver(screenReceiver);
            screenReceiverRegistered = false;
        }
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
