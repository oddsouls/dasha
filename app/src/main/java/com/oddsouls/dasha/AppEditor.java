package com.oddsouls.dasha;

import android.os.Bundle;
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
        if (gemini(ui.pkg) && geminiField(field) && ReplyTracker.geminiLabel(value)) return "";
        return value;
    }

    static boolean clear(VoiceLaunchService service, WindowUi ui, AccessibilityNodeInfo editor, String draft) {
        if (!ui.valid(service, editor) || !editor.isEditable() || !messageField(ui, editor)
                || draft.isEmpty() || !draft.equals(contents(ui, editor))) return false;
        Bundle args = new Bundle();
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "");
        return editor.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args);
    }
}
