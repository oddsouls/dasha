package com.oddsouls.dasha;

import android.graphics.Rect;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Reads the visible dialog list without entering a conversation or clearing notifications. */
final class TelegramInbox implements Runnable {
    private static TelegramInbox current;
    private final VoiceLaunchService service;
    private final BiConsumer<String, Boolean> result;
    private final List<TelegramUnread> previews = new ArrayList<>();
    private final Set<AccessibilityNodeInfo> inspected = new HashSet<>();
    private final long deadline = SystemClock.elapsedRealtime() + 6500;
    private final boolean notificationAccess;
    private AccessibilityNodeInfo focused;
    private String focusedDescription;
    private long focusDeadline;
    private boolean readable, unreadBadge;
    private int backPresses;
    private long nextBack;
    private int window = -1;

    private TelegramInbox(VoiceLaunchService service, BiConsumer<String, Boolean> result, boolean notificationAccess) {
        this.service = service;
        this.result = result;
        this.notificationAccess = notificationAccess;
    }

    static void start(VoiceLaunchService service, BiConsumer<String, Boolean> result,
                      Consumer<Runnable> afterDelivery) {
        TelegramNotifications.Snapshot snapshot = TelegramNotifications.snapshot();
        if (snapshot != null && !snapshot.messages.isEmpty()) {
            Set<TelegramUnread> reported = new HashSet<>();
            String report = snapshot.report(reported);
            afterDelivery.accept(snapshot.afterDelivery(service, reported));
            result.accept(report, true);
            return;
        }
        if (!ResidentService.automatic()) {
            result.accept(snapshot == null
                            ? "Дайте Даше доступ к уведомлениям в настройках или передайте ей управление для чтения списка Telegram."
                            : "В уведомлениях Android нет новых сообщений Telegram. Для просмотра списка чатов передайте управление Даше.",
                    snapshot != null);
            return;
        }
        if (!VoiceLaunchService.open(service, CompanionFlow.TELEGRAM)) {
            result.accept("Приложение Telegram не открылось. Проверьте, что оно установлено.", false);
            return;
        }
        current = new TelegramInbox(service, result, snapshot != null);
        service.beginExternal(8000);
        changed();
    }

    static void changed() {
        if (current == null) return;
        ChargeBridge.MAIN.removeCallbacks(current);
        ChargeBridge.MAIN.post(current);
    }

    static void changed(AccessibilityEvent event) {
        TelegramInbox task = current;
        if (task == null) return;
        if (event.getEventType() == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED
                && task.focused != null && task.focused.equals(event.getSource())) {
            task.focusedDescription = WindowUi.text(event.getContentDescription());
        }
        changed();
    }

    static void cancel() {
        if (current == null) return;
        ChargeBridge.MAIN.removeCallbacks(current);
        current.clearFocus();
        current = null;
    }

    private void clearFocus() {
        AccessibilityNodeInfo previous = focused;
        focused = null;
        focusedDescription = null;
        if (previous != null && previous.refresh() && previous.isAccessibilityFocused())
            previous.performAction(AccessibilityNodeInfo.ACTION_CLEAR_ACCESSIBILITY_FOCUS);
    }

    private void finish(String message, boolean success) {
        if (current != this) return;
        cancel();
        service.returnToChat(CompanionFlow.TELEGRAM);
        result.accept(message, success);
    }

    @Override public void run() {
        if (current != this) return;
        if (!ResidentService.automatic() || !VoiceLaunchService.unlocked(service)) {
            finish(null, false);
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now >= deadline) {
            finishScan(false);
            return;
        }
        try {
            AccessibilityNodeInfo root = service.getRootInActiveWindow();
            if (root != null && CompanionFlow.TELEGRAM.equals(WindowUi.text(root.getPackageName())))
                inspect(new WindowUi(root), now);
        } catch (RuntimeException error) {
            finish("Android прервал чтение списка чатов Telegram.", false);
        }
        if (current == this) {
            ChargeBridge.MAIN.removeCallbacks(this);
            ChargeBridge.MAIN.postDelayed(this, 100);
        }
    }

    private void finishScan(boolean allVisible) {
        if (!previews.isEmpty() || allVisible && readable && !unreadBadge) {
            if (!previews.isEmpty()) ErrorLog.write(service,
                    "Telegram. Для сообщений из превью списка нет действия из уведомления.");
            finish(TelegramUnread.report(Collections.emptyList(), previews, true), true);
            return;
        }
        String report = unreadBadge ? "Telegram показывает непрочитанные чаты, но скрывает текст в списке."
                : "В Telegram сейчас не доступен текст списка чатов.";
        if (!notificationAccess) report += " Для чтения из шторки включите доступ к уведомлениям Даши.";
        finish(report, false);
    }

    private static boolean dialogRow(AccessibilityNodeInfo node) {
        if (node.isEditable()) return false;
        for (AccessibilityNodeInfo.AccessibilityAction action : node.getActionList()) {
            String label = WindowUi.text(action.getLabel());
            if (label.equalsIgnoreCase("Chat Preview") || label.equalsIgnoreCase("Предпросмотр чата")
                    || label.equalsIgnoreCase("Просмотр чата")) return true;
        }
        return false;
    }

    private void inspect(WindowUi ui, long now) {
        if (ui.blocked || window >= 0 && window != ui.id) {
            finish("Во время чтения сменилось окно Telegram.", false);
            return;
        }
        boolean list = ui.hasLabel(s -> "Search Chats".equalsIgnoreCase(s)
                || "Поиск чатов".equalsIgnoreCase(s));
        if (!list && !ui.nodes.stream().anyMatch(TelegramInbox::dialogRow)) {
            if (backPresses < 2 && now >= nextBack
                    && ui.nodes.stream().anyMatch(n -> n.isEditable() && AppEditor.messageField(ui, n))) {
                backPresses++;
                nextBack = now + 330;
                service.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK);
            }
            return;
        }
        window = ui.id;
        unreadBadge |= ui.hasLabel(s -> s.matches("(?iu).*[1-9][0-9]*\\s+(?:unread chats?|непрочитанн[а-я]+ чат[а-я]*).*"));
        if (focused != null) {
            String value = focusedDescription;
            if (value == null || value.isEmpty())
                value = focused.refresh() ? WindowUi.text(focused.getContentDescription()) : "";
            if (value.isEmpty() && now < focusDeadline) return;
            read(value);
            clearFocus();
        }
        for (AccessibilityNodeInfo node : ui.nodes) {
            if (inspected.size() >= 16) {
                finishScan(false);
                return;
            }
            if (!dialogRow(node) || !ui.valid(service, node) || !inspected.add(node)) continue;
            Rect bounds = new Rect();
            node.getBoundsInScreen(bounds);
            if (bounds.height() < 45) continue;
            String value = WindowUi.text(node.getContentDescription());
            if (!value.isEmpty()) read(value);
            else if (node.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)) {
                focused = node;
                focusDeadline = now + 240;
                return;
            }
        }
        finishScan(true);
    }

    private void read(String value) {
        if (value.isEmpty()) return;
        readable = true;
        TelegramUnread entry = TelegramUnread.preview(value);
        if (entry != null) previews.add(entry);
    }
}
