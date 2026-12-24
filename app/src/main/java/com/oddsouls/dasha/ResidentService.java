package com.oddsouls.dasha;

import android.app.*;
import android.content.*;
import android.os.*;

public final class ResidentService extends Service {
    private static final String CHANNEL = "dasha_resident_v2";
    private static final String STOP = "stop";
    private static final String SHOT = "shot";
    private static ResidentService current;
    private static String last = "Контроль выключен";
    private final Handler main = new Handler(Looper.getMainLooper());
    private PowerManager.WakeLock awake, proximity, cpu;
    private PocketDarknessMonitor sensors;
    private BatteryPowerMonitor powerMeter;

    static void requestPower(java.util.function.BiConsumer<String, Boolean> callback) {
        ResidentService host = current;
        if (host == null || host.powerMeter == null) {
            callback.accept("Измерение недоступно. Запустите контроль Даши.", false);
            return;
        }
        host.powerMeter.request(callback);
    }
    private boolean registered;
    private boolean pocketActive;
    private boolean maskVisible;
    private long checkedAt;
    private String failure = "";
    private long checkedVoice, checkedCommands;
    private int scans;

    static void voiceSeen() {
        if (current != null) current.checkedVoice = SystemClock.elapsedRealtime();
    }

    static void commandsScanned() {
        if (current != null) {
            current.checkedCommands = SystemClock.elapsedRealtime();
            current.scans++;
        }
    }

    private static String age(long stamp) {
        return stamp == 0 ? "пока нет данных" : (SystemClock.elapsedRealtime() - stamp) / 1000 + " с назад";
    }

    static void toolError(String reason) {
        ResidentService host = current;
        if (host == null) return;
        ErrorLog.write(host, reason);
        if (host.failure.equals(reason)) return;
        host.failure = reason;
        host.refresh();
    }

    private String withFailure() {
        return failure.isEmpty() ? last : last + "\nПоследняя ошибка Даши\n" + failure;
    }

    static void checkNow() {
        ResidentService host = current;
        if (host == null || host.sensors == null) return;
        host.main.removeCallbacks(host.monitor);
        host.main.post(host.monitor);
    }

    static void chatChanged() {
        ResidentService host = current;
        if (host == null) return;
        long elapsed = SystemClock.uptimeMillis() - host.checkedAt;
        long interval = host.pocket() ? 750 : 250;
        host.main.removeCallbacks(host.monitor);
        host.main.postDelayed(host.monitor, Math.max(0, interval - elapsed));
    }
    private final BroadcastReceiver sleep = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent i) {
            if (!VoiceLaunchService.unlocked(context)) halt();
        }
    };
    private final Runnable monitor = new Runnable() {
        @Override public void run() {
            if (current != ResidentService.this) return;
            checkedAt = SystemClock.uptimeMillis();
            VoiceLaunchService voice = VoiceLaunchService.connected();
            if (!VoiceLaunchService.unlocked(ResidentService.this)) {
                halt();
                return;
            }
            sensors.reconnectMissing();
            if (pocketActive && !maskVisible && voice != null) {
                maskVisible = voice.showPocketMask();
            }
            String text;
            try {
                text = voice == null ? getString(R.string.voice_access)
                        : CompanionFlow.active() ? CompanionFlow.status
                        : ChargeBridge.current != null ? ChargeBridge.current.status : voice.checkVoice();
            } catch (RuntimeException unavailable) {
                text = "Ошибка проверки ChatGPT · " + unavailable.getClass().getSimpleName();
                ErrorLog.write(ResidentService.this, text);
            }
            if (!text.equals(last)) {
                last = text;
                refresh();
            }
            main.postDelayed(this, pocket() ? 4000 : 2000);
        }
    };

    static boolean start(Context context) {
        try {
            context.startForegroundService(new Intent(context, ResidentService.class));
            return true;
        } catch (RuntimeException blocked) {
            ErrorLog.write(context, "Запуск службы · " + blocked.getClass().getSimpleName());
            return false;
        }
    }

    static boolean running() { return current != null; }
    static void stop(Context context) {
        if (current != null) current.halt();
        else context.stopService(new Intent(context, ResidentService.class));
    }

    static void accessibilityDisconnected() {
        ResidentService host = current;
        if (host == null) return;
        ErrorLog.write(host, "Android отключил службу Accessibility Даши.");
        host.maskVisible = false;
        host.main.removeCallbacks(host.monitor);
        host.main.post(host.monitor);
    }

    private boolean pocket() { return pocketActive; }

    private String displayStatus() {
        if (pocketActive && !maskVisible && (proximity == null || !proximity.isHeld()))
            return "Android не разрешил погасить или затемнить экран.";
        if (pocketActive && maskVisible && (proximity == null || !proximity.isHeld()))
            return "Включено резервное затемнение.";
        if (proximity == null) return "Для затемнения используется Accessibility.";
        return "";
    }

    static String details() {
        ResidentService host = current;
        if (host == null || host.sensors == null) return last;
        String wake = host.awake != null && host.awake.isHeld() ? "" : "\nУдержание экрана недоступно.";
        String display = host.displayStatus();
        VoiceLaunchService voice = VoiceLaunchService.connected();
        return host.withFailure() + "\n" + (host.pocket() ? "В кармане" : "Обычный режим") + " · "
                + host.sensors.details() + wake + (display.isEmpty() ? "" : "\n" + display)
                + (host.powerMeter == null ? "" : "\n" + host.powerMeter.status())
                + (voice == null ? "\nСлужба Accessibility не подключена" : voice.diagnostics())
                + "\nГолос подтверждён — " + age(host.checkedVoice)
                + "\nПроверок команд — " + host.scans + " · последняя — " + age(host.checkedCommands);
    }

    @SuppressWarnings("deprecation")
    @Override public void onCreate() {
        super.onCreate();
        current = this;
        last = "Проверяю ChatGPT";
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "Даша", NotificationManager.IMPORTANCE_LOW));
        startForeground(10, notification());
        if (!VoiceLaunchService.unlocked(this)) {
            halt();
            return;
        }
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(sleep, filter, RECEIVER_NOT_EXPORTED);
        else registerReceiver(sleep, filter);
        registered = true;
        PowerManager power = getSystemService(PowerManager.class);
        // A window flag on Dasha alone has no effect while ChatGPT is in front.
        awake = createLock(power, PowerManager.SCREEN_DIM_WAKE_LOCK, "Dasha:Conversation");
        cpu = createLock(power, PowerManager.PARTIAL_WAKE_LOCK, "Dasha:PocketMonitor");
        proximity = createLock(power, PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "Dasha:Pocket");
        acquire(awake);
        powerMeter = new BatteryPowerMonitor(this);
        powerMeter.start();
        sensors = new PocketDarknessMonitor(this);
        sensors.start();
        main.post(monitor);
    }

    private PowerManager.WakeLock createLock(PowerManager power, int level, String tag) {
        try {
            if (!power.isWakeLockLevelSupported(level)) {
                ErrorLog.write(this, "Android не поддерживает удержание · " + tag);
                return null;
            }
            PowerManager.WakeLock lock = power.newWakeLock(level, tag);
            lock.setReferenceCounted(false);
            return lock;
        } catch (RuntimeException unavailable) {
            ErrorLog.write(this, "Не удалось создать удержание · " + tag);
            return null;
        }
    }

    private void acquire(PowerManager.WakeLock lock) {
        if (lock == null) return;
        try {
            lock.acquire();
        } catch (RuntimeException unavailable) {
            ErrorLog.write(this, "Ошибка удержания экрана или процессора · " + unavailable.getClass().getSimpleName());
        }
    }

    void setPocket(boolean active) {
        if (current != this || active == pocketActive) return;
        if (active) {
            if (!VoiceLaunchService.unlocked(this)) return;
            pocketActive = true;
            acquire(cpu);
            VoiceLaunchService voice = VoiceLaunchService.connected();
            maskVisible = voice != null && voice.showPocketMask();
            acquire(proximity);
            ErrorLog.write(this, displayStatus());
        } else {
            releasePocket();
            chatChanged();
        }
        if (powerMeter != null) powerMeter.modeChanged();
        refresh();
    }

    private Notification notification() {
        int flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent menu = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).setAction(MainActivity.MENU), flags);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, ResidentService.class)
                .setAction(STOP), flags);
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_dasha_notification).setContentIntent(menu)
                .setOngoing(true).setOnlyAlertOnce(true)
                .setContentTitle(pocket() ? "Даша · В кармане" : "Даша · Контроль голоса")
                .setContentText(failure.isEmpty() ? last : "Ошибка Даши · раскройте уведомление")
                .setStyle(new Notification.BigTextStyle().bigText(withFailure()
                        + "\nНажмите для управления."));
        if (Build.VERSION.SDK_INT >= 34) builder.addAction(new Notification.Action.Builder(null,
                "Снимок в ChatGPT", PendingIntent.getService(this, 2,
                new Intent(this, ResidentService.class).setAction(SHOT), flags)).build());
        builder.addAction(new Notification.Action.Builder(null, "Остановить", stop).build());
        return builder.build();
    }

    private void refresh() {
        if (current == this) getSystemService(NotificationManager.class).notify(10, notification());
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (current == this && intent != null) {
            if (intent.getAction() == null) checkNow();
            else if (STOP.equals(intent.getAction())) halt();
            else if (SHOT.equals(intent.getAction()) && Build.VERSION.SDK_INT >= 34)
                WindowShot.request(VoiceLaunchService.connected());
        }
        return START_NOT_STICKY;
    }

    private void releasePocket() {
        pocketActive = false;
        VoiceLaunchService voice = VoiceLaunchService.connected();
        if (voice != null) voice.hidePocketMask();
        maskVisible = false;
        if (proximity != null && proximity.isHeld()) proximity.release();
        if (cpu != null && cpu.isHeld()) cpu.release();
    }

    private void release() {
        releasePocket();
        if (awake != null && awake.isHeld()) awake.release();
    }

    private void halt() {
        if (current != this) return;
        current = null;
        last = "Контроль выключен";
        main.removeCallbacks(monitor);
        VoiceAppAction.cancel();
        if (Build.VERSION.SDK_INT >= 34) WindowShot.cancel();
        ShotProvider.discard();
        if (sensors != null) sensors.stop();
        if (powerMeter != null) powerMeter.stop();
        release();
        ChargeBridge.finishTest(this, "Контроль остановлен.");
        CompanionFlow.cancel("Контроль остановлен.");
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override public void onDestroy() {
        halt();
        if (registered) unregisterReceiver(sleep);
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
}
