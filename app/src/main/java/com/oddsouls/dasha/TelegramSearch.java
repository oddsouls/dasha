package com.oddsouls.dasha;

import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.Locale;

/** Telegram local search only. Never open a global result or a message search hit. */
final class TelegramSearch {
    private final TelegramRecipient recipient;
    private String matchedTitle;
    private boolean backed, focused, written, selected;
    private long stableSince;
    private String candidate;
    String failure;

    TelegramSearch(String name) { this(name, false); }

    TelegramSearch(String name, boolean spoken) { this(new TelegramRecipient(name, spoken)); }

    TelegramSearch(TelegramRecipient recipient) { this.recipient = recipient; }

    String matchedTitle() { return matchedTitle; }

    private String resultTitle(AccessibilityNodeInfo row) {
        String text = recipient.visibleTitle(WindowUi.text(row.getText()));
        String description = recipient.visibleTitle(WindowUi.text(row.getContentDescription()));
        if (text != null && description != null && !text.equalsIgnoreCase(description)) return null;
        return text != null ? text : description;
    }


    private static boolean search(String value) {
        String s = value.toLowerCase(Locale.ROOT);
        return s.equals("search chats") || s.equals("search") || s.equals("поиск чатов")
                || s.equals("поиск") || s.equals("поиск по чатам");
    }

    private boolean tap(VoiceLaunchService service, WindowUi ui, AccessibilityNodeInfo node) {
        if (!ui.valid(service, node)) return false;
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        if (bounds.isEmpty() || !ui.screen.contains(bounds.centerX(),bounds.centerY())) return false;
        Path path = new Path();
        path.moveTo(bounds.centerX(),bounds.centerY());
        return service.dispatchGesture(new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path,0,65)).build(), null, null);
    }

    boolean ready(VoiceLaunchService service, WindowUi ui, CompanionPage page) {
        if (failure != null || !CompanionFlow.TELEGRAM.equals(ui.pkg) || ui.blocked) return false;
        if (selected) return page.destination && page.stillSelected(service);
        AccessibilityNodeInfo field = page.editor;
        if (field == null || !ui.valid(service, field)) return false;
        if (AppEditor.messageField(ui, field)) {
            if (!backed && !focused && !written) {
                AccessibilityNodeInfo back = ui.button(s -> "Go back".equalsIgnoreCase(s)
                        || "Назад".equalsIgnoreCase(s) || "Back".equalsIgnoreCase(s));
                if (ui.valid(service, back)) backed = back.performAction(AccessibilityNodeInfo.ACTION_CLICK);
            }
            return false;
        }
        String query = recipient.query;
        String text = WindowUi.contents(field);
        if (!search(WindowUi.text(field.getContentDescription())) && !search(WindowUi.text(field.getHintText()))
                && !search(text) && !(written && query.equals(text))) return false;
        if (!focused) {
            if (!text.isEmpty() && !search(text) && !query.equalsIgnoreCase(text)) {
                failure = "В поиске Telegram уже есть другой запрос. Очистите поиск.";
                return false;
            }
            focused = field.isFocused() || tap(service, ui, field);
            return false;
        }
        if (!written) {
            if (!field.isFocused() && !ui.hasLabel(s -> "Recent".equals(s) || "Недавние".equals(s))) return false;
            Bundle args = new Bundle();
            args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, query);
            written = field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
            if (!written) failure = "Telegram не принял название чата в поиске.";
            return false;
        }
        if (!query.equals(text)) return false;
        Rect bounds = new Rect();
        field.getBoundsInScreen(bounds);
        int start = bounds.bottom, limit = ui.screen.bottom;
        for (AccessibilityNodeInfo n : ui.nodes) {
            if (n.isEditable()) continue;
            n.getBoundsInScreen(bounds);
            if (bounds.top >= start && Order.otherResults(WindowUi.text(n.getText())))
                limit = Math.min(limit, bounds.top);
        }
        AccessibilityNodeInfo row = null;
        String resolved = null;
        for (AccessibilityNodeInfo n : ui.nodes) {
            if (n.isEditable() || !WindowUi.text(n.getClassName()).endsWith("ViewGroup")) continue;
            n.getBoundsInScreen(bounds);
            if (bounds.top < start || bounds.bottom > limit || bounds.width() < ui.screen.width()/2) continue;
            String name = resultTitle(n);
            if (name == null) continue;
            if (row != null) {
                failure = "В Telegram несколько чатов с таким именем. Уточните адресата.";
                return false;
            }
            row = n;
            resolved = name;
        }
        if (row == null) { candidate = null; return false; }
        row.getBoundsInScreen(bounds);
        String key = row.hashCode() + "/" + bounds.top + "/" + resolved;
        long now = SystemClock.elapsedRealtime();
        if (!key.equals(candidate)) { candidate = key; stableSince = now; return false; }
        if (now - stableSince < 180) return false;
        if (!ui.valid(service, row) || !ui.valid(service, field) || !query.equals(WindowUi.contents(field))) return false;
        if (!resolved.equals(resultTitle(row))) return false;
        selected = tap(service, ui, row);
        if (selected) matchedTitle = resolved;
        if (!selected) failure = "Telegram не принял выбор чата.";
        return false;
    }
}
