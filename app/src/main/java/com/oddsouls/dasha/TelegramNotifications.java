package com.oddsouls.dasha;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Only requested snapshots are read, and only from the official Telegram package. */
public final class TelegramNotifications extends NotificationListenerService {
    private static TelegramNotifications connected;

    @Override public void onListenerConnected() { connected = this; }
    @Override public void onListenerDisconnected() { if (connected == this) connected = null; }
    @Override public void onDestroy() {
        if (connected == this) connected = null;
        super.onDestroy();
    }

    static Intent settings(Context context) {
        if (Build.VERSION.SDK_INT >= 30) return new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                        new ComponentName(context, TelegramNotifications.class).flattenToString());
        return new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS);
    }

    static final class Snapshot {
        final List<TelegramUnread> messages = new ArrayList<>();
        private final List<ReadTarget> targets = new ArrayList<>();

        String report(Set<TelegramUnread> reported) {
            return TelegramUnread.report(messages, Collections.emptyList(), false, reported);
        }

        Runnable afterDelivery(Context context, Set<TelegramUnread> reported) {
            List<ReadTarget> delivered = new ArrayList<>();
            for (ReadTarget target : targets) {
                if (target.messages.size() >= target.number && reported.containsAll(target.messages)) {
                    delivered.add(target);
                }
            }
            boolean partial = delivered.size() < targets.size();
            return () -> markRead(context, delivered, partial);
        }
    }

    private static final class ReadTarget {
        final String key;
        final long posted, when;
        final int number;
        final PendingIntent action;
        final List<TelegramUnread> messages;

        ReadTarget(StatusBarNotification source, PendingIntent action, List<TelegramUnread> messages) {
            key = source.getKey();
            posted = source.getPostTime();
            when = source.getNotification().when;
            number = source.getNotification().number;
            this.action = action;
            this.messages = messages;
        }
    }

    static Snapshot snapshot() {
        TelegramNotifications listener = connected;
        if (listener == null) return null;
        try {
            StatusBarNotification[] active = listener.getActiveNotifications();
            if (active == null) return null;
            Snapshot snapshot = new Snapshot();
            for (StatusBarNotification notification : active) {
                List<TelegramUnread> messages = messages(notification);
                if (messages.isEmpty()) continue;
                snapshot.messages.addAll(messages);
                snapshot.targets.add(new ReadTarget(notification, action(notification.getNotification()), messages));
            }
            return snapshot;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    private static List<TelegramUnread> messages(StatusBarNotification notification) {
        if (!CompanionFlow.TELEGRAM.equals(notification.getPackageName())) return Collections.emptyList();
        Notification n = notification.getNotification();
        if (n == null || n.extras == null || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0)
            return Collections.emptyList();
        List<TelegramUnread> messages = new ArrayList<>();
        add(messages, n, notification.getPostTime());
        return messages;
    }

    private static PendingIntent action(Notification notification) {
        if (notification.actions == null) return null;
        PendingIntent found = null;
        for (Notification.Action action : notification.actions) {
            if (action == null || action.actionIntent == null) continue;
            int semantic = Build.VERSION.SDK_INT >= 28 ? action.getSemanticAction() : 0;
            if (semantic != Notification.Action.SEMANTIC_ACTION_MARK_AS_READ
                    && (semantic != 0 || !TelegramUnread.readLabel(WindowUi.text(action.title)))) continue;
            if (action.getRemoteInputs() != null && action.getRemoteInputs().length > 0) continue;
            PendingIntent intent = action.actionIntent;
            if (!CompanionFlow.TELEGRAM.equals(intent.getCreatorPackage())
                    || Build.VERSION.SDK_INT >= 31 && !intent.isBroadcast()) continue;
            if (found != null && !found.equals(intent)) return null;
            found = intent;
        }
        return found;
    }

    private static void markRead(Context context, List<ReadTarget> targets, boolean partial) {
        if (partial) ErrorLog.write(context, "Telegram. Часть уведомлений содержит больше сообщений, чем вошло в ответ.");
        TelegramNotifications listener = connected;
        if (listener == null || targets.isEmpty() || !VoiceLaunchService.unlocked(context)) return;
        int changed = 0, missingAction = 0;
        Set<PendingIntent> sent = new HashSet<>();
        for (ReadTarget target : targets) {
            try {
                StatusBarNotification[] current = listener.getActiveNotifications(new String[]{target.key});
                if (current == null || current.length != 1) continue;
                StatusBarNotification latest = current[0];
                Notification n = latest.getNotification();
                if (n == null || !target.key.equals(latest.getKey()) || target.posted != latest.getPostTime()
                        || target.when != n.when || target.number != n.number
                        || !TelegramUnread.sameMessages(target.messages, messages(latest))
                        || !java.util.Objects.equals(target.action, action(n))) {
                    changed++;
                    continue;
                }
                if (target.action != null) {
                    if (sent.add(target.action)) target.action.send();
                } else {
                    missingAction++;
                }
                // A Telegram reminder may have no read action. Clear only the delivered,
                // unchanged message notification, never its group or a newer update.
                dismissDelivered(listener, target);
            } catch (PendingIntent.CanceledException | RuntimeException unavailable) {
                ErrorLog.write(context, "Telegram. Android отклонил действие «Пометить прочитанным».");
            }
        }
        if (changed > 0) ErrorLog.write(context, "Telegram. Во время ответа изменились уведомления — " + changed + ".");
        if (missingAction > 0) ErrorLog.write(context, "Telegram. Уведомления без действия «Пометить прочитанным» — "
                + missingAction + ".");
    }

    private static void dismissDelivered(TelegramNotifications listener, ReadTarget target) {
        StatusBarNotification[] matches = listener.getActiveNotifications(new String[]{target.key});
        if (matches == null || matches.length != 1) return;
        StatusBarNotification current = matches[0];
        Notification n = current.getNotification();
        if (n == null || !current.isClearable() || !target.key.equals(current.getKey())
                || target.posted != current.getPostTime() || target.when != n.when || target.number != n.number
                || !TelegramUnread.sameMessages(target.messages, messages(current))
                || !java.util.Objects.equals(target.action, action(n))) return;
        listener.cancelNotification(target.key);
    }

    @SuppressWarnings("deprecation") // Legacy sender field is still needed on Android 8.
    private static void add(List<TelegramUnread> output, Notification n, long postTime) {
        Bundle extras = n.extras;
        String title = WindowUi.text(extras.getCharSequence(Notification.EXTRA_TITLE)).trim();
        String conversation = WindowUi.text(extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)).trim();
        android.os.Parcelable[] bundled = extras.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (Build.VERSION.SDK_INT >= 30 && bundled != null && bundled.length != 0) {
            for (Notification.MessagingStyle.Message item
                    : Notification.MessagingStyle.Message.getMessagesFromBundleArray(bundled)) {
                CharSequence name = item.getSenderPerson() != null
                        ? item.getSenderPerson().getName() : item.getSender();
                String sender = WindowUi.text(name).trim();
                if (sender.isEmpty()) continue;
                String chat = !conversation.isEmpty() ? conversation
                        : !title.isEmpty() && !title.equalsIgnoreCase("Telegram") ? title : sender;
                output.add(new TelegramUnread(chat, sender, WindowUi.text(item.getText()), item.getTimestamp(), 1));
            }
            return;
        }
        if (!Notification.CATEGORY_MESSAGE.equals(n.category) || title.isEmpty() || title.equalsIgnoreCase("Telegram"))
            return;
        String text = WindowUi.text(extras.getCharSequence(Notification.EXTRA_BIG_TEXT)).trim();
        if (text.isEmpty()) text = WindowUi.text(extras.getCharSequence(Notification.EXTRA_TEXT)).trim();
        output.add(new TelegramUnread(conversation.isEmpty() ? title : conversation,
                conversation.isEmpty() || conversation.equals(title) ? "" : title, text, postTime, 1));
    }
}
