package com.oddsouls.dasha;

import android.accessibilityservice.AccessibilityService;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.net.Uri;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Toast;
import androidx.annotation.RequiresApi;
import java.io.ByteArrayOutputStream;
import java.util.function.BiConsumer;

@RequiresApi(34)
final class WindowShot {
    private static WindowShot current;
    private final VoiceLaunchService service;
    private final int origin;
    private final BiConsumer<String, Boolean> result;
    private String pkg;
    private boolean toDeepSeek;
    private ShotPicker picker;
    private ShotDownload download;
    private long attachmentDeadline;
    private final Runnable submitTask = this::submit;

    static void chatChanged() {
        if (current == null || current.picker == null) return;
        ChargeBridge.MAIN.removeCallbacks(current.submitTask);
        ChargeBridge.MAIN.post(current.submitTask);
    }
    private int window;
    private String stage = "Выбор окна";
    private final Runnable timeout = () -> finishWait("Android не ответил за отведённое время.");

    private WindowShot(VoiceLaunchService service, int origin, BiConsumer<String, Boolean> result) {
        this.service = service;
        this.origin = origin;
        this.result = result;
        current = this;
        ChargeBridge.MAIN.postDelayed(timeout, 15_000);
    }

    static void cancel() {
        if (current != null) {
            if (current.download != null) current.download.delete();
            ChargeBridge.MAIN.removeCallbacks(current.timeout);
            ChargeBridge.MAIN.removeCallbacks(current.submitTask);
        }
        current = null;
    }

    static void forVoice(VoiceLaunchService service, WindowUi target, int origin, boolean deepSeek, BiConsumer<String, Boolean> result) {
        if (current != null) {
            result.accept("Даша ещё обрабатывает предыдущий снимок. Повторите запрос после его завершения.", false);
            return;
        }
        WindowShot task = new WindowShot(service, origin, result);
        task.toDeepSeek = deepSeek;
        task.capture(target, true);
    }

    static void attachFile(VoiceLaunchService service, int origin, String filename, BiConsumer<String, Boolean> result) {
        if (current != null) {
            result.accept("Даша ещё обрабатывает вложение.", false);
            return;
        }
        WindowShot task = new WindowShot(service, origin, result);
        task.pkg = VoiceLaunchService.CHAT;
        task.stage = "Файл из Загрузок в голосовой чат";
        task.picker = new ShotPicker(service, origin, filename, true);
        task.attachmentDeadline = android.os.SystemClock.elapsedRealtime() + 12500;
        chatChanged();
    }

    static void request(VoiceLaunchService service) {
        if (service == null || current != null || !ResidentService.running() || !VoiceLaunchService.unlocked(service)
                    || VoiceLaunchService.connected() != service) return;
        if (CompanionFlow.active() || ChargeBridge.current != null) {
            Toast.makeText(service, "Сначала завершите поручение.", Toast.LENGTH_SHORT).show();
            return;
        }
        service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE);
        WindowShot shot = new WindowShot(service, -1, null);
        ChargeBridge.MAIN.postDelayed(() -> shot.selectWindow(3), 500);
    }

    private boolean active() {
        if (this != current) return false;
        if (ResidentService.running() && VoiceLaunchService.connected() == service
                && VoiceLaunchService.unlocked(service)) return true;
        fail("Экран отключён, телефон заблокирован или служба Даши остановлена.");
        return false;
    }

    private boolean matches(AccessibilityNodeInfo root) {
        return root != null && window == root.getWindowId() && pkg != null
                && pkg.equals(String.valueOf(root.getPackageName())) && root.isVisibleToUser();
    }

    private void fail(String why) {
        if (this != current) return;
        cancel();
        String message = stage + (pkg == null ? "" : " (" + pkg + ")") + ". " + why;
        if (result == null) {
            ResidentService.toolError(message);
            Toast.makeText(service, message, Toast.LENGTH_LONG).show();
            return;
        }
        result.accept(message, false);
    }

    private void finishWait(String reason) {
        if (this != current) return;
        if (picker == null || !picker.sent()) {
            fail(reason);
            return;
        }
        ErrorLog.write(service, "Даша нажала «Отправить» в ChatGPT. Повтора не будет.");
        cancel();
        result.accept(null, false);
    }

    private void selectWindow(int retries) {
        if (!active()) return;
        try {
            AccessibilityNodeInfo root = service.getRootInActiveWindow();
            if (root == null || "com.android.systemui".equals(String.valueOf(root.getPackageName()))) {
                if (retries == 0) fail("Нет активного окна приложения. Закройте шторку уведомлений.");
                else ChargeBridge.MAIN.postDelayed(() -> selectWindow(retries - 1), 250);
                return;
            }
            capture(new WindowUi(root), true);
        } catch (RuntimeException error) { fail("Не удалось прочитать окно (" + error.getClass().getSimpleName() + ")."); }
    }

    static String captureError(int code) {
        switch (code) {
            case AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW:
                return "Приложение защищает это окно от снимков. Выберите другой экран.";
            case AccessibilityService.ERROR_TAKE_SCREENSHOT_NO_ACCESSIBILITY_ACCESS:
                return "Нет доступа к снимкам. Проверьте службу Даши в специальных возможностях Android.";
            case AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT:
                return "Android ограничил частоту снимков. Повторите через несколько секунд.";
            case AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_WINDOW:
                return "Android больше не видит выбранное окно. Дождитесь окончания перехода и повторите.";
            case AccessibilityService.ERROR_TAKE_SCREENSHOT_INVALID_DISPLAY:
                return "Выбранный дисплей недоступен. Откройте приложение на основном экране.";
            case AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERNAL_ERROR:
                return "Внутренняя ошибка Android при захвате. Повторите запрос.";
            default: return "Android отклонил снимок без известного объяснения. Повторите запрос.";
        }
    }

    private void capture(WindowUi ui, boolean retry) {
        if (!active()) return;
        pkg = ui.pkg;
        window = ui.id;
        stage = "Снимок окна";
        try {
            if (ui.blocked) { fail(ui.blockReason); return; }
            if ("android".equals(pkg) || pkg.contains("permissioncontroller") || "com.android.systemui".equals(pkg)) {
                fail("Открыто системное окно. Закройте его и повторите запрос.");
                return;
            }
            if (!matches(service.getRootInActiveWindow())) { fail("Окно сменилось до захвата."); return; }
            service.takeScreenshotOfWindow(window, service.getMainExecutor(),
                    new AccessibilityService.TakeScreenshotCallback() {
                @Override public void onFailure(int code) {
                    if (retry && code == AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT)
                        ChargeBridge.MAIN.postDelayed(WindowShot.this::retryCapture, 750);
                    else fail(captureError(code) + " Код Android " + code + ".");
                }

                @Override public void onSuccess(AccessibilityService.ScreenshotResult shot) {
                    HardwareBuffer buffer = shot.getHardwareBuffer();
                    if (!active()) { buffer.close(); return; }
                    stage = "Подготовка снимка";
                    new Thread(() -> {
                        byte[] bytes = encode(buffer, shot);
                        ChargeBridge.MAIN.post(() -> share(bytes));
                    }, "DashaImage").start();
                }
            });
        } catch (RuntimeException error) {
            fail("Android прервал захват (" + error.getClass().getSimpleName()
                    + "). Проверьте доступ Даши в специальных возможностях.");
        }
    }

    private void retryCapture() {
        if (!active()) return;
        try {
            AccessibilityNodeInfo root = service.getRootInActiveWindow();
            if (!matches(root)) { fail("Окно сменилось перед повторным снимком."); return; }
            capture(new WindowUi(root), false);
        } catch (RuntimeException unavailable) { fail("Не удалось повторно проверить окно."); }
    }

    private static byte[] encode(HardwareBuffer buffer, AccessibilityService.ScreenshotResult shot) {
        Bitmap hardware = null, bitmap = null;
        try {
            hardware = Bitmap.wrapHardwareBuffer(buffer, shot.getColorSpace());
            if (hardware == null) return null;
            bitmap = hardware.copy(Bitmap.Config.ARGB_8888, false);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 88, bytes)) return null;
            return bytes.toByteArray();
        } catch (RuntimeException unavailable) {
            return null;
        } finally {
            if (bitmap != null) bitmap.recycle();
            if (hardware != null) hardware.recycle();
            buffer.close();
        }
    }

    private void share(byte[] bytes) {
        if (!active()) return;
        if (bytes == null) { fail("Не удалось преобразовать изображение в JPEG."); return; }
        try {
            AccessibilityNodeInfo root = service.getRootInActiveWindow();
            if (!matches(root)) { fail("Во время захвата окно сменилось. Снимок отброшен."); return; }
            WindowUi ui = new WindowUi(root);
            if (ui.blocked) { fail(ui.blockReason); return; }
            stage = "Передача снимка в ChatGPT";
            if (CompanionFlow.active() || ChargeBridge.current != null) {
                fail("Канал занят другим поручением. Повторите после его завершения.");
                return;
            }
            if (result != null) {
                download = new ShotDownload(service);
                download.create(bytes, ok -> {
                    if (!active()) return;
                    if (!ok) { fail("Не удалось создать временный JPEG в Загрузках."); return; }
                    if (toDeepSeek) {
                        ShotDownload temporary = download;
                        download = null;
                        cancel();
                        service.beginExternal(181_000);
                        DeepSeekFlow.start(service, null, temporary.name, result, temporary::delete);
                        return;
                    }
                    picker = new ShotPicker(service, origin, download.name, false);
                    stage = "Вложение в голосовом чате";
                    attachmentDeadline = android.os.SystemClock.elapsedRealtime() + 12500;
                    if (!VoiceLaunchService.open(service, VoiceLaunchService.CHAT)) { fail("ChatGPT недоступен."); return; }
                    chatChanged();
                });
                return;
            }
            Uri uri = ShotProvider.offer(bytes);
            Intent share = new Intent(Intent.ACTION_SEND).setPackage(VoiceLaunchService.CHAT)
                    .setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            share.setClipData(ClipData.newRawUri("Даша", uri));
            service.startActivity(share);
            cancel();
        } catch (RuntimeException unavailable) {
            fail("Не удалось передать изображение (" + unavailable.getClass().getSimpleName()
                    + "). Проверьте, открывает ли ChatGPT изображения через меню «Поделиться».");
        }
    }

    private void submit() {
        if (!active()) return;
        try {
            AccessibilityNodeInfo root = service.getRootInActiveWindow();
            String reason = root == null ? "Окно приложения недоступно." : picker.advance(new WindowUi(root));
            if (reason == null) {
                cancel();
                result.accept("Вложение передано в ChatGPT.", true);
                return;
            }
            if (android.os.SystemClock.elapsedRealtime() >= attachmentDeadline) finishWait(reason);
            else ChargeBridge.MAIN.postDelayed(submitTask, 125);
        } catch (RuntimeException error) {
            fail("Не удалось проверить отправку (" + error.getClass().getSimpleName() + "). Проверьте чат вручную.");
        }
    }

}
