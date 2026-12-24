package com.oddsouls.dasha;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.util.ArrayList;
import java.util.List;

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

    static List<TelegramUnread> snapshot() {
        TelegramNotifications listener = connected;
        if (listener == null) return null;
        try {
            StatusBarNotification[] active = listener.getActiveNotifications();
            if (active == null) return null;
            ArrayList<TelegramUnread> messages = new ArrayList<>();
            for (StatusBarNotification notification : active) {
                if (!CompanionFlow.TELEGRAM.equals(notification.getPackageName())) continue;
                Notification n = notification.getNotification();
                if (n == null || n.extras == null || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) continue;
                add(messages, n, notification.getPostTime());
            }
            return messages;
        } catch (RuntimeException unavailable) {
            return null;
        }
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
