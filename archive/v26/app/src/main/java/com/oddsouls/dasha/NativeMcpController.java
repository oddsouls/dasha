package com.oddsouls.dasha;

import android.app.KeyguardManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.security.SecureRandom;
import java.io.IOException;

/** Owns the experimental embedded listener and its sensors for the resident service. */
final class NativeMcpController {
    private final Context context;
    private final Runnable changed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ProximityMonitor proximity;
    private NativeMcpServer server;
    private String detail = "выключен";

    NativeMcpController(Context context, Runnable changed) {
        this.context = context.getApplicationContext();
        this.changed = changed;
        proximity = new ProximityMonitor(this.context);
    }

    static boolean enabled(Context context) {
        return context.getSharedPreferences("native_mcp", Context.MODE_PRIVATE).getBoolean("enabled", true);
    }

    static void setEnabled(Context context, boolean enabled) {
        context.getSharedPreferences("native_mcp", Context.MODE_PRIVATE).edit().putBoolean("enabled", enabled).apply();
    }

    private boolean unlocked() {
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        return keyguard != null && !keyguard.isKeyguardLocked() && !keyguard.isDeviceLocked();
    }

    private String token() {
        android.content.SharedPreferences prefs = context.getSharedPreferences("native_mcp", Context.MODE_PRIVATE);
        String value = prefs.getString("token", "");
        if (value.matches("[a-f0-9]{64}")) return value;
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        StringBuilder text = new StringBuilder(64);
        for (byte b : bytes) {
            text.append(Character.forDigit((b & 255) >>> 4, 16));
            text.append(Character.forDigit(b & 15, 16));
        }
        value = text.toString();
        if (!prefs.edit().putString("token", value).commit())
            throw new IllegalStateException("Pairing key could not be saved");
        return value;
    }

    synchronized String pairingToken() {
        // Only the explicit, secure settings dialog may call this.
        return unlocked() && server != null && server.isListening() ? token() : null;
    }

    synchronized boolean requested() { return server != null; }

    synchronized String status() {
        if (server != null && server.isListening())
            return "локально 127.0.0.1:" + NativeMcpServer.PORT + " · удалённое соединение не подключено";
        return detail;
    }

    synchronized void start() {
        if (server != null) return;
        if (!unlocked()) { detail = "ошибка: разблокируйте телефон"; changed.run(); return; }
        final NativeMcpServer candidate;
        try {
            proximity.start();
            candidate = new NativeMcpServer(context, proximity, token());
            server = candidate;
        } catch (RuntimeException error) {
            proximity.stop();
            detail = "ошибка подготовки: " + error.getClass().getSimpleName();
            changed.run();
            return;
        }
        detail = "запуск локального порта";
        changed.run();
        new Thread(() -> {
            String failure = null;
            synchronized (NativeMcpController.this) {
                if (server != candidate) return;
                try { candidate.start(); }
                catch (IOException | RuntimeException error) {
                    failure = "ошибка открытия локального порта: " + error.getClass().getSimpleName()
                            + " · проверьте, свободен ли порт " + NativeMcpServer.PORT;
                }
            }
            final String lastFailure = failure;
            main.post(() -> {
                synchronized (NativeMcpController.this) {
                    if (server != candidate) return;
                    if (lastFailure != null) {
                        candidate.close();
                        server = null;
                        proximity.stop();
                        detail = lastFailure;
                    } else detail = "локальный запуск завершён";
                }
                changed.run();
            });
        }, "DashaMcpStart").start();
    }

    synchronized void stop() {
        NativeMcpServer old = server;
        server = null;
        if (old != null) old.close();
        proximity.stop();
        detail = "выключен";
        changed.run();
    }
}
