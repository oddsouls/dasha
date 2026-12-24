package com.oddsouls.dasha;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

/** Sample independently of voice, UI traffic and the pocket-mode polling frequency. */
final class BatteryPowerMonitor {
    private final Context host;
    private final BatteryManager battery;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor();
    private final PowerWindow window = new PowerWindow();
    private int plugged = -1;
    private int millivolts;
    private ScheduledFuture<?> sampling;
    private int generation;
    private long modeChangedAt = -1;
    private long sampledAt = -1;
    private boolean registered;
    private boolean stopped;
    private BiConsumer<String, Boolean> waiting;
    private final Runnable timeout = () -> respond("Не удалось собрать 15 секунд непрерывных измерений. Повторите запрос.", false);

    BatteryPowerMonitor(Context host) {
        this.host = host;
        battery = host.getSystemService(BatteryManager.class);
    }

    private final BroadcastReceiver supply = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            updateSupply(intent);
        }
    };

    private void updateSupply(Intent data) {
        if (stopped) return;
        plugged = data == null ? -1 : data.getIntExtra(BatteryManager.EXTRA_PLUGGED, -1);
        millivolts = data == null ? -1 : data.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1);
        if (plugged != 0 || millivolts <= 0) {
            generation++;
            if (sampling != null) sampling.cancel(false);
            sampling = null;
            accept(SystemClock.elapsedRealtime(), Integer.MIN_VALUE);
        } else if (sampling == null) {
            window.invalidate(null);
            sampledAt = -1;
            int session = ++generation;
            sampling = worker.scheduleWithFixedDelay(() -> measure(session), 0, 1000, TimeUnit.MILLISECONDS);
        }
    }

    void start() {
        IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        try {
            Intent initial = Build.VERSION.SDK_INT >= 33
                    ? host.registerReceiver(supply, filter, Context.RECEIVER_NOT_EXPORTED)
                    : host.registerReceiver(supply, filter);
            registered = true;
            updateSupply(initial);
        } catch (RuntimeException unavailable) {
            window.invalidate("Android не разрешил получить состояние аккумулятора.");
            ErrorLog.write(host, status());
        }
    }

    private void measure(int session) {
        long time = SystemClock.elapsedRealtime();
        int reading;
        try {
            reading = battery == null ? Integer.MIN_VALUE
                    : battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
        } catch (RuntimeException unavailable) {
            reading = Integer.MIN_VALUE;
        }
        int current = reading;
        main.post(() -> {
            if (session == generation && SystemClock.elapsedRealtime() - time < 2000) accept(time, current);
        });
    }

    private void accept(long time, int current) {
        if (stopped || time < sampledAt) return;
        sampledAt = time;
        window.sample(time, current, millivolts, plugged);
        if (waiting != null && (window.ready() || window.failed())) respond(status(), window.ready());
    }

    void modeChanged() { modeChangedAt = SystemClock.elapsedRealtime(); }

    String status() {
        if (window.ready() && SystemClock.elapsedRealtime() - sampledAt > 2500)
            return "Показания мощности устарели. Жду новых данных аккумулятора.";
        return window.description(modeChangedAt);
    }

    void request(BiConsumer<String, Boolean> callback) {
        if (window.failed()) {
            callback.accept(status(), false);
        } else if (waiting != null) {
            callback.accept("Предыдущий замер ещё не завершён.", false);
        } else {
            waiting = callback;
            main.postDelayed(timeout, PowerWindow.DURATION_MS + 3000);
            // Close the trailing interval at the request instead of waiting for the next tick.
            int session = generation;
            worker.execute(() -> measure(session));
        }
    }

    private void respond(String report, boolean success) {
        BiConsumer<String, Boolean> pending = waiting;
        waiting = null;
        main.removeCallbacks(timeout);
        if (pending != null) pending.accept(report, success);
    }

    void stop() {
        stopped = true;
        waiting = null;
        main.removeCallbacks(timeout);
        worker.shutdownNow();
        if (registered) host.unregisterReceiver(supply);
    }
}
