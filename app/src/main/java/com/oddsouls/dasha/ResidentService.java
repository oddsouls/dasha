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
        startForeground(10, notification());
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(screenReceiver, filter);
        screenReceiverRegistered = true;
    }
    private Notification notification() {
        Intent open = new Intent(this, MainActivity.class);
        open.setAction("com.oddsouls.dasha.SHOW_MENU");
        open.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pending = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_dasha_notification)
            .setContentTitle("Даша")
            .setContentText(pocketActive ? ("Карманный режим · " + (sessionMinutes == 0 ? "бессрочно" : sessionMinutes + " мин") + " · остановить в меню") : "Фоновая служба · открыть меню")
            .setContentIntent(pending)
            .setOnlyAlertOnce(true)
            .setOngoing(true);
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
        } catch (RuntimeException error) {
            releaseLocks();
            android.util.Log.e("DashaResident", "Pocket mode unavailable", error);
        }
        refreshNotification();
    }
    private void releaseLocks() {
        handler.removeCallbacks(expire);
        pocketActive = false;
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
        return START_STICKY;
    }
    @Override public void onDestroy() {
        releaseLocks();
        if (screenReceiverRegistered) {
            unregisterReceiver(screenReceiver);
            screenReceiverRegistered = false;
        }
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
