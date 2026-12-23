package com.oddsouls.dasha;

import android.content.ComponentName;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;

import rikka.shizuku.Shizuku;

final class DirectLaunch {
    private static DirectLaunch current;
    private final MainActivity activity;
    private volatile boolean done;
    private boolean voiceSent;

    static void start(MainActivity activity) {
        if (current != null) return;
        current = new DirectLaunch(activity);
        current.start();
    }

    static void cancel() {
        if (current != null) current.finish();
    }

    private void log(String message) {
        activity.appendLog(message);
        ResidentService.report(message);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean bound, waitingPermission, commandStarted;
    private final Shizuku.UserServiceArgs args;
    private final Runnable timeout = () -> fail("Тайм-аут запуска MCP. Проверь Shizuku и приложение MCP.");
    private final Shizuku.OnRequestPermissionResultListener permission = (code, grant) -> {
        if (code != 701 || done || !waitingPermission) return;
        waitingPermission = false;
        if (grant == PackageManager.PERMISSION_GRANTED) bind();
        else fail("Разрешение Shizuku отклонено.");
    };
    private final ServiceConnection connection = new ServiceConnection() {
        public void onServiceConnected(ComponentName name, IBinder binder) {
            if (done || commandStarted) return;
            commandStarted = true;
            log("Проверяю голосовую службу ChatGPT.");
            new Thread(() -> runCommand(binder), "mcp-start").start();
        }
        public void onServiceDisconnected(ComponentName name) {
            if (!done) fail("Соединение с Shizuku потеряно.");
        }
    };
    private DirectLaunch(MainActivity activity) {
        this.activity = activity;
        args = new Shizuku.UserServiceArgs(new ComponentName(activity, McpStartService.class))
            .processNameSuffix("mcp_start").daemon(false).version(12);
    }
    private void start() {
        log("Проверяю Shizuku.");
        main.postDelayed(timeout, 45000);
        try {
            Shizuku.addRequestPermissionResultListener(permission);
            // The provider may still be receiving its binder on a cold launch.
            waitForBinder(8);
        } catch (Exception e) { fail("Shizuku: " + e); }
    }
    private void waitForBinder(int attempts) {
        if (done) return;
        try {
            if (!Shizuku.pingBinder()) {
                if (attempts > 0) main.postDelayed(() -> waitForBinder(attempts - 1), 250);
                else fail("Shizuku не запущен или недоступен. Открой Shizuku и запусти его.");
                return;
            }
            if (Shizuku.isPreV11()) { fail("Устаревшая версия Shizuku."); return; }
            log("Проверяю разрешение Shizuku.");
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) bind();
            else {
                waitingPermission = true;
                log("Ожидание разрешения Shizuku для Даши.");
                Shizuku.requestPermission(701);
            }
        } catch (Exception e) { fail("Ошибка Shizuku: " + e); }
    }
    private void bind() {
        if (done) return;
        try {
            log("Разрешение Shizuku получено.");
            bound = true;
            Shizuku.bindUserService(args, connection);
        } catch (Exception e) { fail("Не удалось подключить службу Shizuku: " + e); }
    }
    private boolean request(IBinder binder, int operation) throws Exception {
        Parcel request = Parcel.obtain(), reply = Parcel.obtain();
        try {
            request.writeInterfaceToken(McpStartService.DESCRIPTOR);
            if (!binder.transact(operation, request, reply, 0)) throw new IllegalStateException();
            reply.readException();
            return reply.readInt() == 1;
        } finally { request.recycle(); reply.recycle(); }
    }

    private void runCommand(IBinder binder) {
        try {
            boolean active = request(binder, McpStartService.VOICE_STATUS);
            main.post(() -> {
                if (done) return;
                voiceSent = true;
                boolean launched = active || activity.requestVoice();
                if (active && !activity.isFinishing()) activity.moveTaskToBack(true);
                log(active ? "Голосовая служба ChatGPT уже работает." : "Проверяю запуск ChatGPT…");
                new Thread(() -> startMcp(binder, active, launched), "dasha-mcp").start();
            });
        } catch (Exception e) { main.post(() -> fail("Не удалось проверить ChatGPT через Shizuku.")); }
    }

    private void startMcp(IBinder binder, boolean active, boolean launched) {
        try {
            for (int i = 0; launched && !active && !done && i < 8; i++) {
                Thread.sleep(500);
                if (!done) active = request(binder, McpStartService.VOICE_STATUS);
            }
            if (done) return;
            boolean running = request(binder, McpStartService.MCP_STATUS);
            if (!running && !done && request(binder, McpStartService.START)) {
                for (int i = 0; !done && !running && i < 12; i++) {
                    Thread.sleep(500);
                    if (!done) running = request(binder, McpStartService.MCP_STATUS);
                }
            }
            String companions = "";
            if (running && !done) {
                boolean gemini = request(binder, McpStartService.GEMINI_START);
                if (done) return;
                Thread.sleep(800);
                if (done) return;
                boolean telegram = request(binder, McpStartService.TELEGRAM_START);
                companions = " Жанна: " + (gemini ? "запрос открытия отправлен." : "открыть не удалось.")
                        + " Telegram: " + (telegram ? "запрос открытия отправлен." : "открыть не удалось.");
            }
            String result = (active ? "Голосовая служба работает. " : "Голос не подтверждён. ")
                + (running ? "Служба MCP работает." : "Проверь MCP и нажми Start Server. Жанна и Telegram пока не открыты.")
                + companions;
            main.post(() -> {
                if (done) return;
                log(result);
                finish();
            });
        } catch (Exception e) { main.post(() -> fail("Ошибка связи с Shizuku.")); }
    }

    private void fail(String message) {
        if (done) return;
        if (!voiceSent) activity.requestVoice();
        log(message + " Голос не подтверждён. Открой MCP и нажми Start Server.");
        finish();
    }

    private void finish() {
        done = true;
        current = null;
        main.removeCallbacksAndMessages(null);
        Shizuku.removeRequestPermissionResultListener(permission);
        if (bound) {
            try { Shizuku.unbindUserService(args, connection, true); } catch (Exception ignored) {}
        }
    }
}
