package com.oddsouls.dasha;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Reads the tray first. When it is empty, uses Telegram's own read-only chat previews. */
final class TelegramInbox implements Runnable {
    private static final int MAX_PREVIEWS = 8;
    private static TelegramInbox current;

    private enum Phase { LIST, PREVIEW, CLOSING }
    private final VoiceLaunchService service;
    private final BiConsumer<String, Boolean> result;
    private final Consumer<Runnable> afterDelivery;
    private final List<TelegramUnread> previews = new ArrayList<>();
    private final List<ReadTarget> readTargets = new ArrayList<>();
    private final Set<AccessibilityNodeInfo> inspected = new HashSet<>();
    private final long deadline = SystemClock.elapsedRealtime() + 12000;
    private final boolean notificationAccess;
    private final ArrayDeque<ReadTarget> markQueue;
    private Phase phase = Phase.LIST;
    private AccessibilityNodeInfo row;
    private ReadTarget target;
    private long phaseDeadline, nextBack;
    private int window = -1, backPresses;
    private boolean unreadBadge, unreadFound, someHidden, waitingForText;
    private String previewDiagnostic;
    private boolean addedViewFlag;

    private static final class ReadTarget {
        final AccessibilityNodeInfo row;
        final TelegramPreview preview;
        final int window;

        ReadTarget(AccessibilityNodeInfo row, TelegramPreview preview, int window) {
            this.row = row;
            this.preview = preview;
            this.window = window;
        }
    }

    private TelegramInbox(VoiceLaunchService service, BiConsumer<String, Boolean> result,
                          Consumer<Runnable> afterDelivery, boolean notificationAccess,
                          ArrayDeque<ReadTarget> markQueue) {
        this.service = service;
        this.result = result;
        this.afterDelivery = afterDelivery;
        this.notificationAccess = notificationAccess;
        this.markQueue = markQueue;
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
                            ? "Дайте Даше доступ к уведомлениям или передайте ей управление для просмотра чатов Telegram."
                            : "В шторке Android нет уведомлений Telegram. Для просмотра чатов передайте управление Даше.",
                    snapshot != null);
            return;
        }
        if (!VoiceLaunchService.open(service, CompanionFlow.TELEGRAM)) {
            result.accept("Приложение Telegram не открылось. Проверьте, что оно установлено.", false);
            return;
        }
        current = new TelegramInbox(service, result, afterDelivery, snapshot != null, null);
        current.addedViewFlag = includeMessageViews(service);
        service.beginExternal(13500);
        changed();
    }

    private static void markAfterDelivery(VoiceLaunchService service, ArrayDeque<ReadTarget> targets) {
        if (current != null || !ResidentService.automatic() || !VoiceLaunchService.unlocked(service)) return;
        if (!VoiceLaunchService.open(service, CompanionFlow.TELEGRAM)) {
            ErrorLog.write(service, "Telegram не открылся для отметки прочитанных сообщений.");
            return;
        }
        current = new TelegramInbox(service, null, null, true, targets);
        service.beginExternal(12000);
        changed();
    }

    static void changed() {
        if (current == null) return;
        ChargeBridge.MAIN.removeCallbacks(current);
        ChargeBridge.MAIN.post(current);
    }

    static boolean includeMessageViews(VoiceLaunchService service) {
        AccessibilityServiceInfo info = service.getServiceInfo();
        if (info == null) return false;
        int flag = AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
        if ((info.flags & flag) != 0) return false;
        info.flags |= flag;
        try {
            service.setServiceInfo(info);
            return true;
        } catch (RuntimeException unavailable) {
            ErrorLog.write(service, "Android оставил обычный режим чтения сообщений Telegram.");
        }
        return false;
    }

    static void cancel() {
        TelegramInbox task = current;
        if (task == null) return;
        current = null;
        ChargeBridge.MAIN.removeCallbacks(task);
        if (task.addedViewFlag) restoreViewFlag(task.service);
    }

    static void restoreViewFlag(VoiceLaunchService service) {
        AccessibilityServiceInfo info = service.getServiceInfo();
        if (info == null) return;
        info.flags &= ~AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
        try {
            service.setServiceInfo(info);
        } catch (RuntimeException unavailable) {
            ErrorLog.write(service, "Android прервал восстановление режима Accessibility после Telegram.");
        }
    }

    private void finish(String message, boolean success) {
        if (current != this) return;
        cancel();
        service.returnToChat(CompanionFlow.TELEGRAM);
        if (result != null) result.accept(message, success);
        else if (message != null) ErrorLog.write(service, message);
    }

    @Override public void run() {
        if (current != this) return;
        if (!ResidentService.automatic() || !VoiceLaunchService.unlocked(service)) {
            finish(null, false);
            return;
        }
        long now = SystemClock.elapsedRealtime();
        try {
            AccessibilityNodeInfo root = service.getRootInActiveWindow();
            WindowUi ui = root != null && CompanionFlow.TELEGRAM.equals(WindowUi.text(root.getPackageName()))
                    ? new WindowUi(root) : null;
            if (now >= deadline) {
                if (ui != null && window == ui.id && TelegramPreview.shown(ui)) {
                    close(ui, now);
                    if (current != this) return;
                }
                if (markQueue != null) finish("Telegram. Просмотр для отметки прочтения остановлен по времени.", false);
                else finishScan();
                return;
            }
            if (ui != null) inspect(ui, now);
        } catch (RuntimeException error) {
            finish("Android прервал просмотр чатов Telegram.", false);
        }
        if (current == this) {
            ChargeBridge.MAIN.removeCallbacks(this);
            ChargeBridge.MAIN.postDelayed(this, 100);
        }
    }

    private void finishScan() {
        if (!previews.isEmpty()) {
            Set<TelegramUnread> reported = new HashSet<>();
            String report = TelegramUnread.report(Collections.emptyList(), previews, true, reported);
            ArrayDeque<ReadTarget> targets = new ArrayDeque<>();
            for (ReadTarget candidate : readTargets) {
                if (reported.containsAll(candidate.preview.messages)) targets.add(candidate);
            }
            if (!targets.isEmpty()) {
                VoiceLaunchService host = service;
                afterDelivery.accept(() -> markAfterDelivery(host, targets));
            }
            if (someHidden) report += "\nПоказана доступная часть непрочитанных сообщений.";
            finish(report, true);
            return;
        }
        if (unreadFound || unreadBadge) {
            finish("Telegram показывает непрочитанные чаты. В просмотренных предпросмотрах текст новых сообщений не появился.", false);
        } else if (!inspected.isEmpty() && !someHidden) {
            finish("Среди просмотренных чатов Telegram новых сообщений нет.", true);
        } else {
            String message = "Telegram не показал предпросмотр в видимой части списка чатов.";
            if (!notificationAccess) message += " Для чтения из шторки включите доступ Даши к уведомлениям.";
            finish(message, false);
        }
    }

    private void inspect(WindowUi ui, long now) {
        if (ui.blocked || window >= 0 && window != ui.id) {
            finish("Во время просмотра сменилось окно Telegram.", false);
            return;
        }
        boolean shown = TelegramPreview.shown(ui);
        if (phase == Phase.CLOSING) {
            if (shown) {
                if (now >= phaseDeadline) finish("Меню предпросмотра Telegram осталось открытым.", false);
                return;
            }
            phase = Phase.LIST;
            row = null;
            target = null;
        }
        if (phase == Phase.PREVIEW) {
            inspectPreview(ui, now, shown);
            return;
        }
        if (shown) {
            close(ui, now);
            return;
        }

        boolean list = ui.hasLabel(s -> "Search Chats".equalsIgnoreCase(s) || "Поиск чатов".equalsIgnoreCase(s))
                || ui.nodes.stream().anyMatch(n -> TelegramPreview.openAction(n) != null);
        if (!list) {
            if (markQueue == null && backPresses < 2 && now >= nextBack
                    && ui.nodes.stream().anyMatch(n -> n.isEditable() && AppEditor.messageField(ui, n))) {
                backPresses++;
                nextBack = now + 330;
                service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
            }
            return;
        }
        window = ui.id;
        if (markQueue != null) {
            nextMark(ui, now);
            return;
        }
        unreadBadge |= ui.hasLabel(s -> s.matches("(?iu).*[1-9][0-9]*\\s+(?:unread chats?|непрочитанн[а-я]+ чат[а-я]*).*"));
        for (AccessibilityNodeInfo n : ui.nodes) {
            if (inspected.size() >= MAX_PREVIEWS) break;
            AccessibilityNodeInfo.AccessibilityAction action = TelegramPreview.openAction(n);
            if (action == null || !ui.valid(service, n) || inspected.contains(n)) continue;
            Rect bounds = new Rect();
            n.getBoundsInScreen(bounds);
            if (bounds.height() < 45) continue;
            inspected.add(n);
            if (open(n, action, now)) return;
            someHidden = true;
        }
        finishScan();
    }

    private boolean open(AccessibilityNodeInfo n, AccessibilityNodeInfo.AccessibilityAction action, long now) {
        if (!n.performAction(action.getId())) return false;
        row = n;
        phase = Phase.PREVIEW;
        phaseDeadline = now + 1300;
        waitingForText = false;
        previewDiagnostic = null;
        return true;
    }

    private void nextMark(WindowUi ui, long now) {
        while (!markQueue.isEmpty()) {
            ReadTarget next = markQueue.removeFirst();
            if (next.window != ui.id) continue;
            for (AccessibilityNodeInfo node : ui.nodes) {
                if (!next.row.equals(node) || !ui.valid(service, node)) continue;
                AccessibilityNodeInfo.AccessibilityAction action = TelegramPreview.openAction(node);
                if (action != null && open(node, action, now)) {
                    target = next;
                    return;
                }
            }
        }
        finish(null, true);
    }

    private void inspectPreview(WindowUi ui, long now, boolean shown) {
        if (!shown) {
            if (now < phaseDeadline) return;
            someHidden = true;
            phase = Phase.LIST;
            row = null;
            target = null;
            return;
        }
        if (TelegramPreview.unread(ui)) {
            unreadFound = true;
            if (!waitingForText) {
                waitingForText = true;
                phaseDeadline = now + 2300;
            }
            String windowTitle = "";
            for (android.view.accessibility.AccessibilityWindowInfo window : service.getWindows()) {
                if (window.getId() == ui.id) {
                    windowTitle = WindowUi.text(window.getTitle()).trim();
                    break;
                }
            }
            TelegramPreview preview = TelegramPreview.read(ui, windowTitle, reason -> previewDiagnostic = reason);
            if (preview == null && now < phaseDeadline) return;
            if (preview == null && previewDiagnostic != null) ErrorLog.write(service, "Telegram. " + previewDiagnostic);
            if (markQueue != null) {
                if (target != null && target.preview.sameCompletePreview(preview) && TelegramPreview.mark(service, ui)) {
                    // Telegram closes this preview itself after marking the chat.
                    phase = Phase.CLOSING;
                    phaseDeadline = now + 1100;
                    return;
                }
                ErrorLog.write(service, "Предпросмотр Telegram обновился или пункт «Пометить прочитанным» сменился.");
            } else if (preview != null) {
                previews.addAll(preview.messages);
                if (preview.complete) readTargets.add(new ReadTarget(row, preview, ui.id));
                else someHidden = true;
            } else someHidden = true;
        }
        close(ui, now);
    }

    private void close(WindowUi ui, long now) {
        if (ui.belongs(service.getRootInActiveWindow())
                && service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)) {
            phase = Phase.CLOSING;
            phaseDeadline = now + 1100;
        } else finish("Android отклонил выход из предпросмотра Telegram.", false);
    }
}
