package com.oddsouls.dasha;

import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.function.BiConsumer;

/** One DeepSeek turn. Only the chat composer and the last completed model row are eligible. */
final class DeepSeekFlow implements Runnable {
    static final String PACKAGE = "com.deepseek.chat";
    private static DeepSeekFlow current;
    private final VoiceLaunchService service;
    private final String question, filename;
    private final BiConsumer<String, Boolean> result;
    private Runnable cleanup;
    private int window = -1;
    private boolean panel, focused, written, sent, copying;
    private ShotPicker picker;
    private String prior = "";
    private int priorRow;
    private String stage = "Не найден открытый чат DeepSeek. Проверьте вход в приложение.";
    private long deadline = SystemClock.elapsedRealtime() + 25000;
    private long scrollAt;

    private DeepSeekFlow(VoiceLaunchService service, String question, String filename, BiConsumer<String, Boolean> result) {
        this.service = service;
        this.question = question;
        this.filename = filename;
        this.result = result;
    }

    static void start(VoiceLaunchService service, String question, String filename, BiConsumer<String, Boolean> result) {
        start(service, question, filename, result, null);
    }

    static void start(VoiceLaunchService service, String question, String filename,
                      BiConsumer<String, Boolean> result, Runnable cleanup) {
        if (current != null || !VoiceLaunchService.open(service, PACKAGE)) {
            if (cleanup != null) cleanup.run();
            result.accept("Не удалось открыть DeepSeek. Проверьте установку приложения.", false);
            return;
        }
        current = new DeepSeekFlow(service, question, filename, result);
        current.cleanup = cleanup;
        ChargeBridge.MAIN.post(current);
    }

    static void changed(CharSequence pkg) {
        if (current == null || pkg == null || !PACKAGE.contentEquals(pkg)
                && !"com.android.filemanager".contentEquals(pkg)) return;
        ChargeBridge.MAIN.removeCallbacks(current);
        ChargeBridge.MAIN.post(current);
    }

    static void cancel() {
        if (current == null) return;
        ChargeBridge.MAIN.removeCallbacks(current);
        if (current.cleanup != null) current.cleanup.run();
        current = null;
    }

    private void end(String message, boolean success) {
        if (current != this) return;
        cancel();
        result.accept(message, success);
    }

    private static boolean tagged(AccessibilityNodeInfo node, String tag) {
        String id = WindowUi.text(node.getViewIdResourceName());
        return id.equals(tag) || id.endsWith("/" + tag);
    }

    private static AccessibilityNodeInfo find(WindowUi ui, String tag) {
        AccessibilityNodeInfo found = null;
        for (AccessibilityNodeInfo n : ui.nodes) if (tagged(n, tag)) {
            if (found != null) return null;
            found = n;
        }
        return found;
    }

    private static boolean inside(AccessibilityNodeInfo node, AccessibilityNodeInfo parent) {
        for (int i = 0; node != null && i < 10; i++, node = node.getParent())
            if (node.equals(parent)) return true;
        return false;
    }

    private boolean click(WindowUi ui, AccessibilityNodeInfo n) {
        return ui.valid(service, n) && n.isClickable() && n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    @Override public void run() {
        if (current != this || copying) return;
        if (!ResidentService.automatic() || !VoiceLaunchService.unlocked(service)) {
            end(null, false);
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now >= deadline) {
            end(sent || question == null && filename == null ? null : stage, false);
            return;
        }
        try {
            AccessibilityNodeInfo root = service.getRootInActiveWindow();
            if (root != null) inspect(new WindowUi(root), now);
        } catch (RuntimeException error) {
            end("DeepSeek. Не удалось проверить окно. Повторной отправки не будет.", false);
        }
        if (current == this && !copying) {
            ChargeBridge.MAIN.removeCallbacks(this);
            ChargeBridge.MAIN.postDelayed(this, sent ? 600 : 150);
        }
    }

    private void inspect(WindowUi ui, long now) {
        if (picker != null && !picker.selected() && "com.android.filemanager".equals(ui.pkg)) {
            stage = picker.advance(ui);
            return;
        }
        if (!PACKAGE.equals(ui.pkg)) return;
        if (ui.blocked || window >= 0 && window != ui.id) {
            end("Окно DeepSeek изменилось. Действие остановлено.", false);
            return;
        }
        AccessibilityNodeInfo bar = find(ui, "chat_input_bar");
        if (bar == null) return;
        window = ui.id;
        boolean readOnly = question == null && filename == null;
        if (sent || readOnly) {
            readAnswer(ui, now);
            return;
        }
        int attachments = 0;
        boolean named = false;
        AccessibilityNodeInfo field = null;
        for (AccessibilityNodeInfo n : ui.nodes) {
            if (!inside(n, bar)) continue;
            if (n.isEditable()) {
                if (field != null) { end("В DeepSeek несколько полей ввода.", false); return; }
                field = n;
            }
            String label = WindowUi.text(n.getContentDescription());
            if ("Delete".equalsIgnoreCase(label) || "Удалить".equalsIgnoreCase(label)) attachments++;
            if (filename != null && (filename.equals(WindowUi.text(n.getText())) || filename.equals(label))) named = true;
        }
        String contents = field == null ? "" : WindowUi.contents(field);
        if ("Type a message".equals(contents) && find(ui, "chat_send") == null) contents = "";
        if (!written && !contents.isEmpty() || picker == null && (attachments > 0 || find(ui, "chat_send") != null && !written)) {
            end("В DeepSeek уже есть черновик или вложение. Оно сохранено.", false);
            return;
        }
        if (filename != null) {
            if (picker == null) {
                stage = "Не удалось открыть выбор документа в DeepSeek.";
                AccessibilityNodeInfo document = find(ui, "chat_upload_panel_file");
                if (document != null) {
                    if (click(ui, document)) picker = ShotPicker.downloads(service, filename);
                } else if (!panel) panel = click(ui, find(ui, "chat_input_add"));
                return;
            }
            if (!picker.selected()) return;
            stage = "DeepSeek не подтвердил одно вложение. Проверьте поле сообщения.";
            if (attachments != 1 || !named) return;
        } else if (field == null) {
            if (!focused) {
                AccessibilityNodeInfo hint = find(ui, "chat_voice_placeholder");
                if (ui.valid(service, hint) && inside(hint, bar)) {
                    Rect r = new Rect();
                    hint.getBoundsInScreen(r);
                    if (r.isEmpty()) return;
                    android.graphics.Path path = new android.graphics.Path();
                    path.moveTo(r.centerX(), r.centerY());
                    focused = service.dispatchGesture(new android.accessibilityservice.GestureDescription.Builder()
                            .addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 60))
                            .build(), null, null);
                }
            }
            return;
        } else if (!written) {
            if (!ui.valid(service, field)) return;
            Bundle args = new Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, question);
            written = field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
            if (!written) end("DeepSeek не принял вопрос.", false);
            return;
        } else if (!question.equals(contents) || !ui.valid(service, field)
                || !question.equals(WindowUi.contents(field))) {
            stage = "Поле DeepSeek изменилось. Отправки не было.";
            return;
        }
        AccessibilityNodeInfo send = find(ui, "chat_send");
        if (!inside(send, bar) || !ui.valid(service, send)) return;
        Answer old = answer(ui);
        prior = old == null ? "" : old.text;
        priorRow = old == null ? 0 : old.button.hashCode();
        sent = true;
        if (!click(ui, send)) { end("DeepSeek отклонил отправку.", false); return; }
        deadline = now + 180000;
        service.beginExternal(181000);
    }

    private static final class Answer {
        final AccessibilityNodeInfo button;
        final String text;
        Answer(AccessibilityNodeInfo button, String text) { this.button = button; this.text = text; }
    }

    private static Answer answer(WindowUi ui) {
        AccessibilityNodeInfo list = find(ui, "chat_message_list");
        if (list == null) return null;
        AccessibilityNodeInfo row = null;
        Rect bounds = new Rect();
        int bottom = Integer.MIN_VALUE;
        for (AccessibilityNodeInfo n : ui.nodes) {
            if (!n.isLongClickable() || !list.equals(n.getParent())) continue;
            n.getBoundsInScreen(bounds);
            if (bounds.bottom > bottom) { row = n; bottom = bounds.bottom; }
        }
        if (row == null) return null;
        AccessibilityNodeInfo copy = null;
        String text = "";
        for (AccessibilityNodeInfo n : ui.nodes) {
            if (!inside(n, row)) continue;
            if (ReplyTracker.copyResponse(WindowUi.text(n.getContentDescription()))) {
                AccessibilityNodeInfo button = n.isClickable() ? n : n.getParent();
                if (copy != null || !inside(button, row)) return null;
                copy = button;
            }
            if (row.equals(n.getParent()) && "android.widget.TextView".contentEquals(WindowUi.text(n.getClassName()))) {
                String candidate = WindowUi.text(n.getText()).trim();
                if (candidate.length() > text.length()) text = candidate;
            }
        }
        return copy == null || text.isEmpty() ? null : new Answer(copy, text);
    }

    private void readAnswer(WindowUi ui, long now) {
        boolean generating = ui.generating || find(ui, "chat_stop") != null;
        if (generating && deadline - now < 60000) {
            deadline = now + 180000;
            service.beginExternal(181000);
        }
        if (generating || find(ui, "chat_send") != null) return;
        Answer a = answer(ui);
        if (a == null) {
            AccessibilityNodeInfo list = find(ui, "chat_message_list");
            if (now >= scrollAt && ui.valid(service, list) && list.isScrollable()) {
                list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
                scrollAt = now + 500;
            }
            return;
        }
        if (sent && a.text.equals(prior) && a.button.hashCode() == priorRow) return;
        long since = System.currentTimeMillis();
        if (!click(ui, a.button)) { end("DeepSeek не разрешил копирование.", false); return; }
        copying = true;
        ReplyClipboardActivity.read(service, since, false, a.text, value -> {
            if (current != this) return;
            if (value == null) end("Буфер обмена не совпал с ответом DeepSeek.", false);
            else end("Ответ DeepSeek. " + value, true);
        });
    }
}
