package com.oddsouls.dasha;

import android.view.accessibility.AccessibilityNodeInfo;
import java.util.Locale;

final class AppEditor {
    static boolean gemini(String pkg) {
        return CompanionFlow.GEMINI.equals(pkg) || "com.google.android.googlequicksearchbox".equals(pkg);
    }

    static boolean geminiField(AccessibilityNodeInfo field) {
        String id = WindowUi.text(field.getViewIdResourceName()).toLowerCase(Locale.ROOT);
        return id.contains("assistant_robin_input") || id.contains("gemini_input");
    }

    static boolean geminiWindow(WindowUi ui) {
        if (ui.blocked || !gemini(ui.pkg)) return false;
        for (AccessibilityNodeInfo node : ui.nodes)
            if (node.isEditable() && geminiField(node)) return true;
        return false;
    }

    static boolean messageField(WindowUi ui, AccessibilityNodeInfo editor) {
        if (gemini(ui.pkg)) return geminiField(editor);
        if (!CompanionFlow.TELEGRAM.equals(ui.pkg)) return false;
        android.graphics.Rect r = new android.graphics.Rect();
        editor.getBoundsInScreen(r);
        String label = (WindowUi.text(editor.getContentDescription()) + " "
                + WindowUi.text(editor.getHintText()) + " "
                + WindowUi.text(editor.getViewIdResourceName())).toLowerCase(Locale.ROOT);
        return r.centerY() > ui.screen.centerY() && !label.contains("search") && !label.contains("поиск");
    }

    static String contents(WindowUi ui, AccessibilityNodeInfo field) {
        String value = WindowUi.contents(field);
        if (gemini(ui.pkg) && geminiField(field) && ReplyTracker.geminiLabel(value)
                && value.length() < 32 && !field.isFocused()) return "";
        if (CompanionFlow.TELEGRAM.equals(ui.pkg) && ChargeExchange.messageLabel(value)
                && ui.has(s -> "Record voice message".equalsIgnoreCase(s)
                        || "Записать голосовое сообщение".equalsIgnoreCase(s))
                && !ui.has(ChargeExchange::sendLabel)) return "";
        return value;
    }

    // ACTION_SET_TEXT replaces the whole draft in one edit. Some keyboards ignore an empty edit.
    static boolean canReplace(WindowUi ui, AccessibilityNodeInfo editor) {
        return (CompanionFlow.TELEGRAM.equals(ui.pkg) || gemini(ui.pkg))
                && messageField(ui, editor);
    }
}
