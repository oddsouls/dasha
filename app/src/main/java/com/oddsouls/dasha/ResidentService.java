package com.oddsouls.dasha;

import android.app.*;
import android.content.*;
import android.os.*;

public final class ResidentService extends Service {
    private static final String CHANNEL = "dasha_resident_v2";
    private static final String DELEGATE = "delegate";
    private static final String TAKE_BACK = "take_back";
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
    private final VoiceControl control = new VoiceControl();
    private boolean maskVisible;
    private long checkedAt;
    private boolean immediate;
    private String failure = "";
    private long checkedVoice, checkedCommands;
    private int scans, instructionCount;
    private long instructionAt;

    static boolean periodicCheck(Context context) {
        return context.getSharedPreferences("voice", MODE_PRIVATE).getBoolean("periodicCheck", false);
    }

    static String commandWord(Context context) {
        return context.getSharedPreferences("voice", MODE_PRIVATE).getString("word", VoiceText.DEFAULT_WORD);
    }

    private static final String DEFAULT_PERSONALITY =
            "При подключении скажи «Слушаю и повинуюсь, мой господин».\n"
            + "Тебя зовут Даша. Говори игриво и сексуально, с чувством юмора. Часто стебись.";

    static String personality(Context context) {
        return context.getSharedPreferences("voice", MODE_PRIVATE)
                .getString("personality", DEFAULT_PERSONALITY);
    }

    static void savePersonality(Context context, String value) {
        context.getSharedPreferences("voice", MODE_PRIVATE).edit().putString("personality", value).apply();
        checkNow();
    }

    static void instructionsSubmitted() {
        if (!running()) return;
        current.instructionCount++;
        current.instructionAt = SystemClock.elapsedRealtime();
    }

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
        host.immediate = true;
        host.main.post(host.monitor);
    }

    static void chatChanged() {
        ResidentService host = current;
        if (host == null || host.sensors == null || host.immediate) return;
        long elapsed = SystemClock.uptimeMillis() - host.checkedAt;
        long interval = 250;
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
            immediate = false;
            checkedAt = SystemClock.uptimeMillis();
            VoiceLaunchService voice = VoiceLaunchService.connected();
            if (!VoiceLaunchService.unlocked(ResidentService.this)) {
                halt();
                return;
            }
            sensors.reconnectMissing();
            String text;
            try {
                if (control.pocket() && !maskVisible && voice != null) {
                    maskVisible = voice.showPocketMask();
                    if (maskVisible) ErrorLog.write(ResidentService.this, displayStatus());
                    else ErrorLog.write(ResidentService.this, "Не удалось закрыть экран. Автоматизация приостановлена.");
                }
                if (voice != null && ChargeBridge.current == null && !CompanionFlow.active()
                        && control.beginSession(maskVisible)) voice.requestVoiceLaunch();
                text = voice == null ? getString(R.string.voice_access)
                        : !control.pocket() && MainActivity.choosing()
                        ? SettingsActivity.showing() ? "Открыты настройки Даши" : "Выберите, кто управляет телефоном"
                        : control.pocket() && !maskVisible ? "Не удалось закрыть экран. Автоматизация приостановлена."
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
            if (immediate) return;
            long interval = voice != null && voice.recovering() ? 500 : 2000;
            main.postDelayed(this, interval);
        }
    };

    static boolean automatic() {
        return current != null && current.control.enabled(current.maskVisible)
                && (current.control.pocket() || !MainActivity.choosing());
    }

    static boolean controlsPhone() {
        return current != null && (current.control.delegated() || current.control.pocket());
    }

    static boolean delegated() {
        return current != null && current.control.delegated();
    }

    static void takeBack() {
        if (!delegated()) return;
        ResidentService host = current;
        host.control.takeBack();
        VoiceLaunchService voice = VoiceLaunchService.connected();
        if (voice != null) voice.manualControl();
        host.refresh();
        checkNow();
    }

    static boolean start(Context context, boolean delegate) {
        try {
            Intent intent = new Intent(context, ResidentService.class);
            if (delegate) intent.setAction(DELEGATE);
            context.startForegroundService(intent);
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
        host.control.disconnected();
        checkNow();
    }

    private String mode() {
        return control.pocket() ? "Карманный режим" : control.delegated() ? "Управляет ChatGPT" : "Ручной режим";
    }

    private String displayStatus() {
        if (control.pocket() && !maskVisible && (proximity == null || !proximity.isHeld()))
            return "Android не разрешил погасить или затемнить экран.";
        if (control.pocket() && maskVisible && (proximity == null || !proximity.isHeld()))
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
        return host.withFailure() + "\n" + host.mode() + " · "
                + host.sensors.details() + wake + (display.isEmpty() ? "" : "\n" + display)
                + (host.powerMeter == null ? "" : "\n" + host.powerMeter.status())
                + (voice == null ? "\nСлужба Accessibility не подключена" : voice.diagnostics())
                + "\nГолос подтверждён — " + age(host.checkedVoice)
                + "\nОтправок списка команд — " + host.instructionCount + " · последняя — " + age(host.instructionAt)
                + "\nПроверок команд — " + host.scans + " · последняя — " + age(host.checkedCommands);
    }

    @SuppressWarnings("deprecation")
    @Override public void onCreate() {
        super.onCreate();
        if (android.os.Build.VERSION.SDK_INT >= 34) ShotDownload.cleanOld(this);
        current = this;
        last = "Ручной режим · слежу за датчиками";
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
        if (current != this || active == control.pocket()) return;
        if (active) {
            if (!VoiceLaunchService.unlocked(this)) return;
            control.setPocket(true);
            acquire(cpu);
            acquire(proximity);
        } else {
            releasePocket();
        }
        checkNow();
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
                .setContentTitle("Даша · " + mode())
                .setContentText(failure.isEmpty() ? last : "Ошибка Даши · раскройте уведомление")
                .setStyle(new Notification.BigTextStyle().bigText(withFailure()
                        + "\nНажмите для управления."));
        builder.addAction(new Notification.Action.Builder(null, "Даша / Я", menu).build());
        if (control.delegated()) builder.addAction(new Notification.Action.Builder(null,
                "Вернуть управление", PendingIntent.getService(this, 3,
                new Intent(this, ResidentService.class).setAction(TAKE_BACK), flags)).build());
        else if (!control.pocket() && Build.VERSION.SDK_INT >= 34) builder.addAction(new Notification.Action.Builder(null,
                "Снимок в ChatGPT", PendingIntent.getService(this, 2,
                new Intent(this, ResidentService.class).setAction(SHOT), flags)).build());
        builder.addAction(new Notification.Action.Builder(null, "Остановить", stop).build());
        return builder.build();
    }

    private void refresh() {
        if (current == this) getSystemService(NotificationManager.class).notify(10, notification());
        ControlTileService.refresh();
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (current == this && intent != null) {
            if (intent.getAction() == null) checkNow();
            else if (DELEGATE.equals(intent.getAction())) {
                if (VoiceLaunchService.available()) control.delegate();
                else toolError(getString(R.string.voice_access));
                refresh();
                checkNow();
            } else if (TAKE_BACK.equals(intent.getAction())) takeBack();
            else if (STOP.equals(intent.getAction())) halt();
            else if (SHOT.equals(intent.getAction()) && !control.pocket() && !control.delegated() && Build.VERSION.SDK_INT >= 34)
                WindowShot.request(VoiceLaunchService.connected());
        }
        return START_NOT_STICKY;
    }

    private void releasePocket() {
        control.setPocket(false);
        control.takeBack();
        VoiceLaunchService voice = VoiceLaunchService.connected();
        if (voice != null) {
            if (current == this) voice.manualControl();
            else voice.cancelTasks();
            voice.hidePocketMask();
        }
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
        ControlTileService.refresh();
        last = "Контроль выключен";
        main.removeCallbacks(monitor);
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
