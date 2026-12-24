package com.oddsouls.dasha;

import android.graphics.Rect;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.function.Predicate;

/** Vivo picker. All decisions use labels or view IDs, never the first file or a fixed tap. */
final class ShotPicker {
    private static final String MANAGER = "com.android.filemanager";
    private final VoiceLaunchService service;
    private final int origin;
    private final String filename;
    private final boolean existingFile;
    private boolean captionWritten;
    private static final String CAPTION = "Результат Даши. Опиши снимок один раз, кратко.";
    private int step, scrolls;
    private long scrollAt;
    private int managerWindow = -1;
    private String previousRows;
    private int unchanged;
    private String tapBounds;
    private long stillSince;
    private long tapTime;
    private int menuAttempts;

    ShotPicker(VoiceLaunchService service, int origin, String filename, boolean existingFile) {
        this.service = service;
        this.origin = origin;
        this.filename = filename;
        this.existingFile = existingFile;
    }

    private boolean menu(WindowUi ui, String... names) {
        AccessibilityNodeInfo label = null;
        for (AccessibilityNodeInfo node : ui.nodes) {
            if (node.isEditable()) continue;
            for (String name : names) {
                if (!name.equalsIgnoreCase(WindowUi.text(node.getText()))
                        && !name.equalsIgnoreCase(WindowUi.text(node.getContentDescription()))) continue;
                if (label != null && !label.equals(node)) return false;
                label = node;
            }
        }
        if (label == null || !VoiceLaunchService.unlocked(service) || !ui.belongs(label)
                || !label.refresh() || !label.isVisibleToUser() || !label.isEnabled()) return false;
        AccessibilityNodeInfo active = service.getRootInActiveWindow();
        if (active == null || !ui.pkg.equals(WindowUi.text(active.getPackageName()))) return false;
        if (!ui.belongs(active) && step != 1) return false;
        android.graphics.Rect area = new android.graphics.Rect();
        label.getBoundsInScreen(area);
        if (area.isEmpty()) return false;
        long now = SystemClock.elapsedRealtime();
        String key = names[0] + "/" + area.flattenToString();
        if (!key.equals(tapBounds)) {
            tapBounds = key;
            stillSince = now;
            return false;
        }
        // Compose reports bounds while the sheet is still sliding into position.
        if (now - stillSince < 95 || now - tapTime < 350) return false;
        android.graphics.Path point = new android.graphics.Path();
        point.moveTo(area.centerX(), area.centerY());
        android.accessibilityservice.GestureDescription tap = new android.accessibilityservice.GestureDescription.Builder()
                .addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(point, 0, 60)).build();
        if (!service.dispatchGesture(tap, null, null)) return press(ui, names);
        tapTime = now;
        menuAttempts++;
        step++;
        return true;
    }

    private boolean press(WindowUi ui, String... names) {
        return press(ui, "", s -> {
            for (String name : names) if (name.equalsIgnoreCase(s)) return true;
            return false;
        });
    }

    private boolean press(WindowUi ui, String resource, Predicate<String> match) {
        AccessibilityNodeInfo target = null;
        for (AccessibilityNodeInfo node : ui.nodes) {
            if (node.isEditable() || !WindowUi.text(node.getViewIdResourceName()).endsWith(resource)) continue;
            if (!match.test(WindowUi.text(node.getText())) && !match.test(WindowUi.text(node.getContentDescription()))) continue;
            AccessibilityNodeInfo button = node;
            for (int i = 0; i < 4 && button != null && !button.isClickable(); i++) button = button.getParent();
            if (button == null || !button.isClickable() || !ui.belongs(button)) continue;
            if (target != null && !target.equals(button)) return false;
            target = button;
        }
        if (!ui.valid(service, target) || !target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return false;
        step++;
        previousRows = null;
        unchanged = scrolls = 0;
        scrollAt = 0;
        return true;
    }

    private void file(WindowUi ui, String name) {
        if (SystemClock.elapsedRealtime() < scrollAt) return;
        if (press(ui, "/fileName", name::equals)) return;
        StringBuilder rows = new StringBuilder();
        AccessibilityNodeInfo list = null;
        for (AccessibilityNodeInfo n : ui.nodes) {
            String id = WindowUi.text(n.getViewIdResourceName());
            if (id.endsWith("/pull_recycler_view")) list = n;
            if (id.endsWith("/fileName")) rows.append(WindowUi.text(n.getText()).hashCode()).append(',');
        }
        if (rows.length() == 0 || !ui.valid(service, list) || scrolls >= 24) return;
        String page = rows.toString();
        unchanged = page.equals(previousRows) ? unchanged + 1 : 0;
        if (unchanged > 1) return;
        previousRows = page;
        scrolls++;
        scrollAt = SystemClock.elapsedRealtime() + 210;
        list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD);
    }

    static ShotPicker downloads(VoiceLaunchService service, String filename) {
        ShotPicker picker = new ShotPicker(service, -1, filename, true);
        picker.step = 3;
        return picker;
    }

    boolean selected() { return step == 7; }

    boolean sent() { return step == 8; }

    private boolean matchesAttachment(WindowUi ui, AccessibilityNodeInfo remove) {
        if (remove == null) return false;
        String removeLabel = WindowUi.text(remove.getContentDescription());
        if (!VoicePolicy.attachment(removeLabel)) removeLabel = WindowUi.text(remove.getText());
        if (("Remove " + filename).equals(removeLabel) || ("Удалить " + filename).equals(removeLabel)) return true;

        // The current ChatGPT shows PDFs as an icon and a name without the extension.
        boolean pdf = filename.toLowerCase(java.util.Locale.ROOT).endsWith(".pdf");
        String base = pdf ? filename.substring(0, filename.length() - 4) : filename;
        Rect bounds = new Rect();
        remove.getBoundsInScreen(bounds);
        if (bounds.isEmpty()) return false;
        Rect card = new Rect();
        for (AccessibilityNodeInfo node : ui.nodes) {
            String description = WindowUi.text(node.getContentDescription());
            if (!"android.widget.ImageView".contentEquals(WindowUi.text(node.getClassName()))
                    || !("Attachment".equals(description) || "Вложение".equals(description))) continue;
            node.getBoundsInScreen(card);
            if (!card.contains(bounds.centerX(), bounds.centerY())) continue;
            boolean stem = false, type = false;
            for (AccessibilityNodeInfo label : ui.nodes) {
                String text = WindowUi.text(label.getText());
                boolean icon = "PDF".equalsIgnoreCase(WindowUi.text(label.getContentDescription()));
                if (!filename.equals(text) && !base.equals(text) && !icon) continue;
                label.getBoundsInScreen(bounds);
                if (bounds.isEmpty() || !card.contains(bounds.centerX(), bounds.centerY())) continue;
                if (filename.equals(text)) return true;
                stem |= base.equals(text);
                type |= icon;
            }
            return pdf && stem && type && (("Remove " + base).equals(removeLabel)
                    || ("Удалить " + base).equals(removeLabel));
        }
        return false;
    }

    String advance(WindowUi ui) {
        if (ui.blocked) return ui.blockReason;
        // Retry only navigation, never file selection or Send.
        if (step == 3 && VoiceLaunchService.CHAT.equals(ui.pkg) && managerWindow < 0
                && ui.hasLabel(s -> "Upload files".equals(s) || "Загрузить файлы".equals(s))
                && SystemClock.elapsedRealtime() - tapTime >= 480 && menuAttempts < 7) step = 2;
        if (step == 2 && VoiceLaunchService.CHAT.equals(ui.pkg)
                && ui.hasLabel(s -> "Camera".equals(s) || "Камера".equals(s))
                && ui.hasLabel(s -> "Files".equals(s) || "Файлы".equals(s))
                && SystemClock.elapsedRealtime() - tapTime >= 480 && menuAttempts < 7) step = 1;
        if (step >= 3 && step <= 6) {
            if (!MANAGER.equals(ui.pkg)) return "Не открылся системный выбор файлов Vivo.";
            if (managerWindow < 0) managerWindow = ui.id;
            if (managerWindow != ui.id) return "Окно выбора файла сменилось.";
            boolean selected = ui.hasLabel(s -> s.matches(".*\\(1/[1-9][0-9]*\\)\\s*$"));
            if (step == 6) {
                if (selected && ui.hasLabel(filename::equals))
                    press(ui, "/bt_finish", s -> "Done".equals(s) || "Готово".equals(s));
                return "Для передачи нужно выделить ровно один файл и нажать «Готово».";
            }
            if (selected || ui.hasLabel(s -> s.matches(".*\\([1-9][0-9]*/[1-9][0-9]*\\)\\s*$")))
                return "В окне уже выбраны файлы.";
            if (step == 3) {
                if (ui.hasLabel(s -> "Phone storage".equals(s) || "Память телефона".equals(s) || "Внутренняя память".equals(s))) {
                    if (ui.nodes.stream().anyMatch(n -> WindowUi.text(n.getViewIdResourceName()).endsWith("/fileName"))) step++;
                    else menu(ui, "Phone storage", "Память телефона", "Внутренняя память");
                }
                return "Не найден раздел памяти телефона.";
            }
            if (step == 4) {
                if (SystemClock.elapsedRealtime() - tapTime >= 480 && menuAttempts < 10
                        && ui.nodes.stream().noneMatch(n -> WindowUi.text(n.getViewIdResourceName()).endsWith("/fileName"))
                        && ui.hasLabel(s -> "Phone storage".equals(s) || "Память телефона".equals(s))) {
                    step = 3;
                    return "Не открылся раздел памяти телефона.";
                }
                if (ui.hasLabel(s -> "Download".equals(s) || "Загрузки".equals(s))
                        && ui.hasLabel(filename::equals)) step++;
                else file(ui, "Download");
                return "Не найден каталог Download.";
            }
            if (ui.hasLabel(s -> "Download".equals(s) || "Загрузки".equals(s))) file(ui, filename);
            return "В Загрузках не найден файл с ожидаемым именем.";
        }
        if (!VoiceLaunchService.CHAT.equals(ui.pkg)) return "Не удалось вернуться в ChatGPT.";
        if (step == 1) {
            // The attachment sheet is a separate Compose window on Vivo.
            if (ui.hasLabel(s -> "Camera".equals(s) || "Камера".equals(s))) menu(ui, "Files", "Файлы");
            else for (android.view.accessibility.AccessibilityWindowInfo window : service.getWindows()) {
                if (window.getType() != android.view.accessibility.AccessibilityWindowInfo.TYPE_APPLICATION
                        || window.getId() == origin) continue;
                AccessibilityNodeInfo root = window.getRoot();
                if (root == null || !VoiceLaunchService.CHAT.equals(WindowUi.text(root.getPackageName()))) continue;
                WindowUi sheet = new WindowUi(root);
                if (!sheet.blocked && sheet.hasLabel(s -> "Camera".equals(s) || "Камера".equals(s))
                        && menu(sheet, "Files", "Файлы")) break;
            }
            return "В меню ChatGPT не найден пункт «Файлы».";
        }
        if (step == 2) {
            if (ui.hasLabel(s -> "Add files".equals(s) || "Добавить файлы".equals(s)))
                menu(ui, "Upload files", "Загрузить файлы");
            return "ChatGPT не показал «Загрузить файлы».";
        }
        if (ui.id != origin) return "ChatGPT открыл другое окно.";
        int files = 0;
        AccessibilityNodeInfo remove = null;
        for (AccessibilityNodeInfo n : ui.nodes) {
            if (VoicePolicy.attachment(WindowUi.text(n.getContentDescription()))
                    || VoicePolicy.attachment(WindowUi.text(n.getText()))) {
                files++;
                remove = n;
            }
        }
        boolean voice = ui.has(VoicePolicy::active) || ui.has(VoicePolicy::muted);
        if (sent()) return files == 0 && voice ? null : "Даша нажала «Отправить». Повторной отправки не будет.";
        if (ui.draft && !captionWritten || ui.generating) return "Поле ChatGPT занято.";
        if (step == 0) {
            if (!voice || files != 0) return "Не видно исходного голосового режима с пустым полем.";
            press(ui, "Attachment", "Вложение", "Прикрепить");
            return "Не открывается меню вложений.";
        }
        // Opening the keyboard replaces the microphone controls with the send button.
        if (files != 1 || !ui.hasLabel(s -> "toggle focus mode".equalsIgnoreCase(s)
                || "Переключить режим фокусировки".equalsIgnoreCase(s)) && !voice)
            return "В голосовом чате нужно ровно одно вложение.";
        if (existingFile && !matchesAttachment(ui, remove))
            return "В поле ChatGPT отсутствует вложение с указанным именем.";
        AccessibilityNodeInfo editor = null;
        for (AccessibilityNodeInfo node : ui.nodes) {
            if (!node.isEditable()) continue;
            if (editor != null) return "Несколько полей ввода. Вложение не отправлено.";
            editor = node;
        }
        // A single captioned image avoids an extra turn in the voice conversation.
        if (!existingFile && !captionWritten && editor != null && ui.valid(service, editor)
                && WindowUi.contents(editor).isEmpty()) {
            android.os.Bundle args = new android.os.Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, CAPTION);
            captionWritten = editor.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
            if (captionWritten) return "Проверяю подпись снимка.";
        }
        if (captionWritten && (!ui.valid(service, editor) || !CAPTION.equals(WindowUi.contents(editor))))
            return "Подпись изменилась. Снимок не отправлен.";
        AccessibilityNodeInfo send = ui.button(ChargeExchange::sendLabel);
        if (!ui.valid(service, send)) return "Файл выбран. Жду доступную кнопку отправки.";
        if (!send.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            throw new IllegalStateException("Send rejected");
        step++;
        return "Даша нажала «Отправить» в ChatGPT.";
    }
}
