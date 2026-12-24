package com.oddsouls.dasha;

import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.function.BiConsumer;

/** Waits for the requested app to become visible and acts on one validated window. */
final class VoiceAppAction implements Runnable {
    enum Mode { OPEN, CAPTURE, TYPE, FILE, DEEP_CAPTURE }

    private final VoiceLaunchService service;
    private final Mode mode;
    private final String pkg;
    private final String text;
    private final int origin;
    private final BiConsumer<String, Boolean> result;
    private final ForegroundCheck foreground;
    private final long deadline = SystemClock.elapsedRealtime() + 10_000;
    private int observedWindow = -1;
    private boolean written;
    private static VoiceAppAction pending;

    static void cancel() {
        if (pending != null) ChargeBridge.MAIN.removeCallbacks(pending);
        pending = null;
    }

    static void changed(CharSequence pkg) {
        if (pending != null && pending.pkg.equals(String.valueOf(pkg))) {
            ChargeBridge.MAIN.removeCallbacks(pending);
            ChargeBridge.MAIN.post(pending);
        }
    }

    private void retry() {
        pending = this;
        ChargeBridge.MAIN.postDelayed(this, 100);
    }

    private VoiceAppAction(VoiceLaunchService service, Mode mode, String pkg, String text, int origin,
                           BiConsumer<String, Boolean> result) {
        this.service = service;
        this.mode = mode;
        this.pkg = pkg;
        this.text = text;
        this.origin = origin;
        this.result = result;
        this.foreground = new ForegroundCheck(pkg);
    }

    static void start(VoiceLaunchService service, Mode mode, String pkg, String text, int origin,
                      BiConsumer<String, Boolean> result) {
        if (mode == Mode.FILE) {
            if (Build.VERSION.SDK_INT >= 34) WindowShot.attachFile(service, origin, text, result);
            else result.accept("Для отправки файла нужен Android 14 или новее.", false);
            return;
        }
        if ((mode == Mode.CAPTURE || mode == Mode.DEEP_CAPTURE) && Build.VERSION.SDK_INT < 34) {
            result.accept("Для снимка отдельного окна нужен Android 14 или новее.", false);
            return;
        }
        if (mode == Mode.TYPE && VoiceLaunchService.CHAT.equals(pkg)) {
            result.accept("Поле ChatGPT зарезервировано для обмена с Дашей.", false);
            return;
        }
        VoiceAppAction action = new VoiceAppAction(service, mode, pkg, text, origin, result);
        if (!action.target(service.getRootInActiveWindow())) {
            String error = VoiceLaunchService.requestOpen(service, pkg);
            if (error != null) {
                result.accept("Запуск " + pkg + ". " + error, false);
                return;
            }
        }
        pending = action;
        ChargeBridge.MAIN.post(action);
    }

    private boolean target(AccessibilityNodeInfo root) {
        if (root == null) return false;
        if (CompanionFlow.GEMINI.equals(pkg)) return AppEditor.geminiWindow(new WindowUi(root));
        return pkg.equals(String.valueOf(root.getPackageName()));
    }

    private void finish(String message) { finish(message, false); }

    private void finish(String message, boolean success) {
        result.accept(message, success);
    }

    @Override public void run() {
        if (pending != this) return;
        cancel();
        if (!ResidentService.running() || VoiceLaunchService.connected() != service) return;
        try {
            if (!VoiceLaunchService.unlocked(service)) {
                result.accept("Телефон заблокирован или экран выключен. Действие остановлено.", false);
                return;
            }
            AccessibilityNodeInfo root = service.getRootInActiveWindow();
            long now = SystemClock.elapsedRealtime();
            if (now >= deadline) {
                finish(written ? "Ввод запрошен. Приложение не подтвердило текст."
                        : observedWindow >= 0 ? "За 10 секунд не найдено доступное поле ввода. Откройте поле и повторите."
                        : foreground.timeout());
                return;
            }
            if (observedWindow < 0) {
                // A launch splash may already carry the package while the app UI is absent.
                boolean matched = target(root);
                if (matched && root.getChildCount() == 0 && root.getText() == null
                        && root.getContentDescription() == null && !root.isEditable()) {
                    retry();
                    return;
                }
                if (!foreground.observe(matched ? pkg : root == null ? null : WindowUi.text(root.getPackageName()),
                        root == null ? -1 : root.getWindowId(), root != null && root.isVisibleToUser())) {
                    retry();
                    return;
                }
                if (!matched) {
                    retry();
                    return;
                }
                observedWindow = root.getWindowId();
                if (mode == Mode.OPEN) {
                    finish("Даша открыла приложение, запомнила его и вернулась в голосовой чат.", true);
                    return;
                }
            }
            if (!target(root) || root.getWindowId() != observedWindow || !root.isVisibleToUser()) {
                result.accept("Окно " + pkg + " сменилось. Проверьте поле ввода перед повтором.", false);
                return;
            }
            WindowUi ui = new WindowUi(root);
            if (ui.blocked) {
                finish("Проверка окна. " + ui.blockReason);
                return;
            }
            if (mode == Mode.CAPTURE || mode == Mode.DEEP_CAPTURE) {
                if (Build.VERSION.SDK_INT >= 34) WindowShot.forVoice(service, ui, origin, mode == Mode.DEEP_CAPTURE, result);
                else finish("Для снимка нужен Android 14 или новее.");
                return;
            }
            typeInField(ui);
        } catch (RuntimeException unavailable) {
            result.accept("Проверка окна " + pkg + " прервана (" + unavailable.getClass().getSimpleName()
                    + "). Проверьте доступ Даши к интерфейсу и состояние окна.", false);
        }
    }

    private void typeInField(WindowUi ui) {
        AccessibilityNodeInfo editor = null;
        for (AccessibilityNodeInfo node : ui.nodes) {
            if (!node.isEditable() || !node.isEnabled()) continue;
            if (editor != null) {
                finish("Найдено несколько полей ввода. Текст не внесён.");
                return;
            }
            editor = node;
        }
        if (editor == null) {
            retry();
            return;
        }
        if (!ui.valid(service, editor) || !editor.isEditable()) {
            finish("Поле ввода изменилось.");
            return;
        }
        if ((CompanionFlow.TELEGRAM.equals(pkg) || CompanionFlow.GEMINI.equals(pkg))
                && !AppEditor.messageField(ui, editor)) {
            finish("Открыто другое поле. Откройте поле сообщения.");
            return;
        }
        String contents = AppEditor.contents(ui, editor);
        if (written && contents.isEmpty()) {
            retry();
            return;
        }
        if (written) {
            boolean confirmed = text.equals(contents);
            finish(confirmed ? "Текст введён. Отправка не запрашивалась."
                    : "Приложение не подтвердило введённый текст.", confirmed);
            return;
        }
        if (!contents.isEmpty() && !AppEditor.canReplace(ui, editor)) {
            finish("В поле уже есть текст. Даша оставила его без изменений.");
            return;
        }
        if (!ui.valid(service, editor) || !contents.equals(AppEditor.contents(ui, editor))) {
            finish("Поле изменилось перед вводом. Текст не внесён.");
            return;
        }
        Bundle arguments = new Bundle();
        arguments.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
        if (!editor.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)) {
            finish("Приложение не приняло текст.");
            return;
        }
        written = true;
        retry();
    }
}
