package com.oddsouls.dasha;

import android.app.Activity;
import android.content.ComponentName;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;
import java.net.InetSocketAddress;
import java.net.Socket;
import rikka.shizuku.Shizuku;

final class McpStarter {
    interface Callback { void log(String message); void finished(boolean ok); }
    private final Activity activity;
    private final Callback callback;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean done, bound, waitingPermission, commandStarted;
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
            callback.log("3. Служба Shizuku подключена. Отправка команды запуска.");
            new Thread(() -> runCommand(binder), "mcp-start").start();
        }
        public void onServiceDisconnected(ComponentName name) {
            if (!done) fail("Соединение с Shizuku потеряно.");
        }
    };
    McpStarter(Activity activity, Callback callback) {
        this.activity = activity; this.callback = callback;
        args = new Shizuku.UserServiceArgs(new ComponentName(activity, McpStartService.class))
            .processNameSuffix("mcp_start").daemon(false).version(6);
    }
    void start() {
        callback.log("1. Проверка Shizuku.");
        main.postDelayed(timeout, 45000);
        try {
            Shizuku.addRequestPermissionResultListener(permission);
            // The provider may still be receiving its binder on a cold launch.
            waitForBinder(20);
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
            callback.log("2. Shizuku доступен. Проверка разрешения.");
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) bind();
            else {
                waitingPermission = true;
                callback.log("Ожидание разрешения Shizuku для Даши.");
                Shizuku.requestPermission(701);
            }
        } catch (Exception e) { fail("Ошибка Shizuku: " + e); }
    }
    private void bind() {
        if (done) return;
        try {
            callback.log("Разрешение Shizuku получено.");
            bound = true;
            Shizuku.bindUserService(args, connection);
        } catch (Exception e) { fail("Не удалось подключить службу Shizuku: " + e); }
    }
    private void runCommand(IBinder binder) {
        Parcel request = Parcel.obtain(), reply = Parcel.obtain();
        try {
            request.writeInterfaceToken(McpStartService.DESCRIPTOR);
            if (!binder.transact(McpStartService.START, request, reply, 0)) throw new IllegalStateException("Unsupported transaction");
            reply.readException();
            String result = reply.readString();
            main.post(() -> {
                if (done) return;
                callback.log(result == null ? "Пустой ответ команды" : result);
                if (result == null || !result.startsWith("OK:")) fail("Команда запуска MCP завершилась ошибкой.");
                else {
                    callback.log("4. Проверка локального порта MCP (8080).");
                    new Thread(this::checkPort, "mcp-port").start();
                }
            });
        } catch (Exception e) { main.post(() -> fail("Ошибка команды: " + e)); }
        finally { request.recycle(); reply.recycle(); }
    }
    private void checkPort() {
        for (int i = 0; i < 20; i++) {
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress("127.0.0.1", 8080), 400);
                main.post(() -> { if (!done) { callback.log("5. Локальный порт 8080 доступен. Туннель и удалённый MCP отдельно не проверены."); finish(true); } });
                return;
            } catch (Exception ignored) {
                try { Thread.sleep(500); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
            }
        }
        main.post(() -> fail("Порт 8080 не отвечает. Проверь сервер и его порт; команда запуска была отправлена."));
    }
    private void fail(String message) { if (!done) { callback.log("ОШИБКА: " + message); finish(false); } }
    private void finish(boolean ok) {
        if (done) return;
        done = true;
        main.removeCallbacksAndMessages(null);
        Shizuku.removeRequestPermissionResultListener(permission);
        if (bound) { try { Shizuku.unbindUserService(args, connection, true); } catch (Exception ignored) {} }
        callback.finished(ok);
    }
    void cancel() { if (!done) finish(false); }
}
