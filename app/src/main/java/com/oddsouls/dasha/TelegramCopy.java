package com.oddsouls.dasha;

import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.function.BiConsumer;

/** Select exactly one visible message. In Saved Messages accept the user's own test record. */
final class TelegramCopy implements Runnable {
    private static TelegramCopy current;
    private final VoiceLaunchService service;
    private final BiConsumer<String, Boolean> result;
    private final long deadline = SystemClock.elapsedRealtime() + 8500;
    private final TelegramSearch search;
    private final String title;
    private String expected;
    private int window;
    private boolean reading;

    TelegramCopy(VoiceLaunchService service, BiConsumer<String, Boolean> result) {
        this(service, null, result);
    }

    TelegramCopy(VoiceLaunchService service, String chat, BiConsumer<String, Boolean> result) {
        title = chat == null ? null : CompanionPage.savedTitle(chat) ? "Saved Messages" : chat;
        search = title == null ? null : new TelegramSearch(title);
        this.service = service;
        this.result = result;
        current = this;
        if (VoiceLaunchService.open(service, CompanionFlow.TELEGRAM)) changed();
        else end("Не удалось открыть Telegram.", false);
    }

    static void changed() {
        if (current == null || current.reading) return;
        ChargeBridge.MAIN.removeCallbacks(current);
        ChargeBridge.MAIN.post(current);
    }

    static void cancel() {
        if (current != null) ChargeBridge.MAIN.removeCallbacks(current);
        current = null;
    }

    private void end(String message, boolean success) {
        if (current != this) return;
        cancel();
        result.accept(message, success);
    }

    @Override public void run() {
        if (current != this) return;
        if (!ResidentService.automatic() || !VoiceLaunchService.unlocked(service)) {
            end("Копирование остановлено.", false);
            return;
        }
        if (SystemClock.elapsedRealtime() >= deadline) {
            if (expected == null && search == null) {
                end(null, false);
                return;
            }
            end(expected == null ? "Не нашла чат с указанным названием и доступным сообщением."
                    : "Не удалось выделить одно сообщение и найти «Копировать» в верхней панели.", false);
            return;
        }
        try {
            AccessibilityNodeInfo root = service.getRootInActiveWindow();
            if (root != null && CompanionFlow.TELEGRAM.contentEquals(WindowUi.text(root.getPackageName()))) {
                WindowUi ui = new WindowUi(root);
                if (ui.blocked || expected != null && window != ui.id) end("Сменилось окно Telegram.", false);
                else if (expected == null) select(ui);
                else copy(ui);
            } else if (expected != null) end("Чат Telegram закрыт.", false);
        } catch (RuntimeException error) { end("Telegram прервал копирование сообщения.", false); }
        if (current == this) ChargeBridge.MAIN.postDelayed(this, reading ? 3000 : 160);
    }

    private void select(WindowUi ui) {
        if (search != null) {
            CompanionPage page = new CompanionPage(ui,new Order(true,title,""),false);
            if (!search.ready(service,ui,page)) {
                if (search.failure != null) end(search.failure,false);
                return;
            }
        }
        boolean saved = false, composer = false;
        Rect bounds = new Rect();
        for (AccessibilityNodeInfo node : ui.nodes) {
            node.getBoundsInScreen(bounds);
            if (node.isEditable() && AppEditor.messageField(ui, node)) composer = true;
            if (bounds.centerY() > ui.screen.height() / 6) continue;
            if (ReplyTracker.copyResponse(WindowUi.text(node.getContentDescription()))) return;
            saved |= CompanionPage.savedTitle(WindowUi.text(node.getText()))
                    || CompanionPage.savedTitle(WindowUi.text(node.getContentDescription()));
        }
        if (!composer) return;
        AccessibilityNodeInfo latest = null;
        int bottom = -1;
        String value = "";
        boolean outgoing = false;
        for (AccessibilityNodeInfo node : ui.nodes) {
            AccessibilityNodeInfo parent = node.getParent();
            if (node.isEditable() || parent == null
                    || !WindowUi.text(parent.getClassName()).endsWith("RecyclerView")) continue;
            node.getBoundsInScreen(bounds);
            String candidate = ReplyTracker.message(WindowUi.text(node.getText()), saved);
            if (candidate.isEmpty()) candidate = ReplyTracker.message(WindowUi.text(node.getContentDescription()), saved);
            boolean own = saved;
            if (candidate.isEmpty() && !saved && title != null) {
                candidate = ReplyTracker.message(WindowUi.text(node.getText()), true);
                if (candidate.isEmpty()) candidate = ReplyTracker.message(WindowUi.text(node.getContentDescription()), true);
                own = true;
            }
            if (candidate.isEmpty() || bounds.bottom <= bottom || bounds.bottom < ui.screen.height()/5) continue;
            outgoing = own;
            value = candidate;
            latest = node;
            bottom = bounds.bottom;
        }
        if (!ui.valid(service, latest)) return;
        if (!value.equals(ReplyTracker.message(WindowUi.text(latest.getText()), outgoing))
                && !value.equals(ReplyTracker.message(WindowUi.text(latest.getContentDescription()), outgoing))) return;
        latest.getBoundsInScreen(bounds);
        int y = (Math.max(bounds.top, ui.screen.height()/5) + bounds.bottom) / 2;
        if (bounds.isEmpty() || y >= bounds.bottom - 5) return;
        window = ui.id;
        expected = value;
        if (latest.isLongClickable() && latest.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) return;
        Path point = new Path();
        point.moveTo(bounds.left + bounds.width() * (outgoing ? 0.79f : 0.21f), y);
        GestureDescription gesture = new GestureDescription.Builder().addStroke(
                new GestureDescription.StrokeDescription(point, 0, ViewConfiguration.getLongPressTimeout()+100)).build();
        if (!service.dispatchGesture(gesture, null, null)) end("Android отклонил долгое нажатие в Telegram.", false);
    }

    private void copy(WindowUi ui) {
        if (reading || !ui.hasLabel(s -> "1 Selected".equalsIgnoreCase(s)
                || "Выбрано 1".equalsIgnoreCase(s) || "Выбрано: 1".equalsIgnoreCase(s)
                || "1 выбрано".equalsIgnoreCase(s))) return;
        AccessibilityNodeInfo button = ui.button(ReplyTracker::copyResponse);
        if (!ui.valid(service, button)) return;
        Rect bounds = new Rect();
        button.getBoundsInScreen(bounds);
        if (bounds.centerY() > ui.screen.height()/5) return;
        long since = System.currentTimeMillis();
        if (!button.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            end("Telegram не принял нажатие «Копировать».", false);
            return;
        }
        reading = true;
        ReplyClipboardActivity.read(service, since, true, expected, value -> {
            if (current != this) return;
            if (value == null) end("Текст буфера не совпал с выбранным сообщением Telegram. Передача отменена.", false);
            else end("Сообщение Telegram. " + value, true);
        });
    }
}
