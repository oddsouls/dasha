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
    private boolean panel, written, sent, copying;
    private long refocusAt;
    private int focusAttempts;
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
        if (current == null || current.copying || pkg == null || !PACKAGE.contentEquals(pkg)
                && !"com.android.filemanager".contentEquals(pkg)) return;
        ChargeBridge.MAIN.removeCallbacks(current);
        ChargeBridge.MAIN.post(current);
    }

    static void cancel() {
        if (current == null) return;
        ChargeBridge.MAIN.removeCallbacks(current);
        if (current.copying) ReplyClipboardActivity.cancel();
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
        for (int i = 0; node != null && i < 24; i++, node = node.getParent())
            if (node.equals(parent)) return true;
        return false;
    }

    private boolean click(WindowUi ui, AccessibilityNodeInfo n) {
        return ui.valid(service, n) && n.isClickable() && n.performAction(AccessibilityNodeInfo.ACTION_CLICK);
    }

    @Override public void run() {
        if (current != this) return;
        if (!ResidentService.automatic() || !VoiceLaunchService.unlocked(service)) {
            end(null, false);
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now >= deadline) {
            ErrorLog.write(service, stage);
            end(sent || question == null && filename == null ? null : stage, false);
            return;
        }
        if (copying) return;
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
        if (bar == null) {
            stage = "DeepSeek открыт, но панель ввода чата не видна.";
            return;
        }
        window = ui.id;
        boolean readOnly = question == null && filename == null;
        if (sent || readOnly) {
            stage = "DeepSeek. Не получен готовый ответ с кнопкой копирования.";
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
        if ("Type a message".equals(contents) && (picker != null || find(ui, "chat_send") == null))
            contents = "";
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
            stage = "В поле DeepSeek должно быть одно вложение с указанным именем.";
            if (attachments != 1 || !named) return;
        } else if (field == null) {
            stage = "DeepSeek показывает панель чата без доступного текстового поля.";
            if (now >= refocusAt && focusAttempts < 3) {
                AccessibilityNodeInfo hint = find(ui, "chat_voice_placeholder");
                if (ui.valid(service, hint) && inside(hint, bar)) {
                    focusAttempts++;
                    refocusAt = now + 650;
                    if (hint.isClickable() && click(ui, hint)) return;
                    Rect r = new Rect();
                    hint.getBoundsInScreen(r);
                    if (r.isEmpty()) return;
                    android.graphics.Path path = new android.graphics.Path();
                    path.moveTo(r.centerX(), r.centerY());
                    service.dispatchGesture(new android.accessibilityservice.GestureDescription.Builder()
                            .addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(path, 0, 60))
                            .build(), null, null);
                }
            }
            return;
        } else if (!written) {
            stage = "DeepSeek открыл редактор, но поле ещё недоступно для ввода.";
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
        stage = "DeepSeek принял текст, жду доступную отправку в этом же чате.";
        boolean ime = filename == null && field != null && ui.valid(service, field)
                && question.equals(WindowUi.contents(field)) && WindowUi.imeSend(field);
        if (!ime && (!inside(send, bar) || !ui.valid(service, send))) return;
        Answer old = answer(ui);
        prior = old == null ? "" : old.text;
        priorRow = old == null ? 0 : old.button.hashCode();
        sent = true;
        if (!(ime ? field.performAction(android.R.id.accessibilityActionImeEnter) : click(ui, send))) {
            end("DeepSeek отклонил отправку.", false);
            return;
        }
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
            if (n.equals(list) || !n.isLongClickable() || !inside(n, list)) continue;
            n.getBoundsInScreen(bounds);
            if (bounds.bottom > bottom) { row = n; bottom = bounds.bottom; }
        }
        if (row == null) return null;
        AccessibilityNodeInfo copy = null;
        for (AccessibilityNodeInfo n : ui.nodes) {
            if (!ReplyTracker.copyResponse(WindowUi.text(n.getContentDescription()))
                    || !inside(n, row)) continue;
            AccessibilityNodeInfo button = n;
            while (button != null && !row.equals(button) && !button.isClickable()) button = button.getParent();
            if (button == null || row.equals(button) || copy != null && !copy.equals(button)) return null;
            copy = button;
        }
        if (copy == null) return null;
        copy.getBoundsInScreen(bounds);
        int controlsTop = bounds.top;
        String text = "";
        for (AccessibilityNodeInfo n : ui.nodes) {
            if (!"android.widget.TextView".contentEquals(WindowUi.text(n.getClassName()))
                    || !inside(n, row)) continue;
            n.getBoundsInScreen(bounds);
            if (bounds.isEmpty() || bounds.bottom > controlsTop) continue;
            String candidate = WindowUi.text(n.getText()).trim();
            // The collapsible thinking header sits above the reply and is absent from Copy.
            if (candidate.startsWith("Thought for ") || candidate.startsWith("Thinking for ")) continue;
            if (candidate.length() > text.length()) text = candidate;
        }
        return text.isEmpty() ? null : new Answer(copy, text);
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
        stage = "DeepSeek. Android не передал данные из буфера обмена.";
        deadline = now + 4000;
        service.beginExternal(5000);
        ChargeBridge.MAIN.removeCallbacks(this);
        ChargeBridge.MAIN.postDelayed(this, 4000);
        ReplyClipboardActivity.read(service, since, false, a.text, value -> {
            if (current != this) return;
            if (value == null) {
                ErrorLog.write(service, "DeepSeek. Буфер обмена не совпал с последним ответом.");
                end(null, false);
            } else end("Ответ DeepSeek. " + value, true);
        });
    }
}
