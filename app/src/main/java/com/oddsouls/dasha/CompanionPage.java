package com.oddsouls.dasha;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.Locale;

final class CompanionPage {
    private final WindowUi ui;
    private final Order order;
    private final boolean savedOnly;
    private final boolean fromTelegramMenu;
    AccessibilityNodeInfo editor;
    AccessibilityNodeInfo row;
    boolean ambiguous;
    boolean destination;
    String response = "";
    private int latestY = -1;
    private boolean gemini;
    private AccessibilityNodeInfo header;
    private boolean composer;
    private boolean multipleEditors;

    CompanionPage(WindowUi ui, Order order, boolean ownDraft) {
        this(ui, order, ownDraft, false, false);
    }

    CompanionPage(WindowUi ui, Order order, boolean ownDraft, boolean savedOnly, boolean fromTelegramMenu) {
        this.ui = ui;
        this.order = order;
        this.savedOnly = savedOnly;
        this.fromTelegramMenu = fromTelegramMenu;
        for (AccessibilityNodeInfo node : ui.nodes) inspect(node);
        destination = !multipleEditors && (order.telegram ? header != null && composer
                : gemini || ownDraft && editor != null && order.message.equals(WindowUi.contents(editor)));
        if (!order.telegram && destination && response.isEmpty()) findResponseAboveCopy();
    }

    boolean stillSelected(VoiceLaunchService service) {
        if (!destination) return false;
        if (!order.telegram) return true;
        if (!ui.valid(service, header)) return false;
        return title(WindowUi.text(header.getText()), WindowUi.text(header.getContentDescription()));
    }

    AccessibilityNodeInfo sendButton() {
        if (!order.telegram && AppEditor.geminiWindow(ui)) {
            AccessibilityNodeInfo resource = ui.controlById("assistant_robin_input_send_button_compose");
            if (resource != null) return resource;
        }
        return ui.button(ChargeExchange::sendLabel);
    }

    boolean fullGeminiText(AccessibilityNodeInfo copy) {
        if (order.telegram || response.isEmpty() || copy == null || ui.generating || response.endsWith("…")
                || response.endsWith("...") || response.endsWith("...truncated")) return false;
        Rect bounds = new Rect();
        copy.getBoundsInScreen(bounds);
        int limit = bounds.centerY(), previous = -1;
        for (AccessibilityNodeInfo n : ui.nodes) {
            if (!WindowUi.text(n.getViewIdResourceName()).endsWith("/assistant_robin_message_content_actions_options_copy_content")) continue;
            n.getBoundsInScreen(bounds);
            if (bounds.centerY() < limit) previous = Math.max(previous, bounds.centerY());
        }
        int count = 0;
        for (AccessibilityNodeInfo n : ui.nodes) {
            if (!WindowUi.text(n.getViewIdResourceName()).endsWith("/assistant_robin_text")) continue;
            n.getBoundsInScreen(bounds);
            if (bounds.centerY() <= previous || bounds.centerY() >= limit) continue;
            if (!response.equals(WindowUi.text(n.getText()).trim()) || n.isEditable() || n.isPassword()) return false;
            count++;
        }
        return count == 1;
    }

    AccessibilityNodeInfo copyButton() {
        Rect bounds = new Rect();
        AccessibilityNodeInfo found = null;
        int closest = Integer.MAX_VALUE;
        for (AccessibilityNodeInfo node : ui.nodes) {
            if (node.isEditable() || !node.isEnabled() || !node.isClickable()) continue;
            if (!ReplyTracker.copyResponse(WindowUi.text(node.getContentDescription()))
                    && !ReplyTracker.copyResponse(WindowUi.text(node.getText()))
                    && !WindowUi.text(node.getViewIdResourceName()).endsWith("/assistant_robin_message_content_actions_options_copy_content")) continue;
            node.getBoundsInScreen(bounds);
            if (bounds.centerY() > latestY && bounds.centerY() < closest) {
                closest = bounds.centerY();
                found = node;
            }
        }
        return found;
    }

    private void findResponseAboveCopy() {
        Rect bounds = new Rect();
        int copyY = -1;
        for (AccessibilityNodeInfo node : ui.nodes) {
            if (node.isEditable() || !ui.belongs(node)) continue;
            if (ReplyTracker.copyResponse(WindowUi.text(node.getContentDescription()))
                    || node.isClickable() && ReplyTracker.copyResponse(WindowUi.text(node.getText()))) {
                node.getBoundsInScreen(bounds);
                copyY = Math.max(copyY, bounds.centerY());
            }
        }
        if (copyY < 0) return;
        for (AccessibilityNodeInfo node : ui.nodes) {
            if (!ui.belongs(node) || node.isEditable() || node.isClickable()
                    || !"android.widget.TextView".contentEquals(WindowUi.text(node.getClassName()))) continue;
            node.getBoundsInScreen(bounds);
            if (bounds.isEmpty() || bounds.bottom > copyY
                    || bounds.centerY() < ui.screen.top + ui.screen.height() / 8) continue;
            String candidate = WindowUi.text(node.getText()).trim();
            if (!candidate.equals(order.message) && !ReplyTracker.geminiLabel(candidate)
                    && !candidate.equals("Gemini")) consider(candidate, bounds.centerY());
        }
    }

    private void inspect(AccessibilityNodeInfo node) {
        Rect bounds = new Rect();
        node.getBoundsInScreen(bounds);
        if (bounds.isEmpty() || !ui.belongs(node)) return;
        String id = WindowUi.text(node.getViewIdResourceName()).toLowerCase(Locale.ROOT);
        String desc = WindowUi.text(node.getContentDescription()).trim();
        String text = WindowUi.text(node.getText()).trim();
        String hint = WindowUi.text(node.getHintText()).trim();
        if (node.isEditable()) {
            if (!node.isEnabled()) return;
            if (editor != null) multipleEditors = true;
            editor = node;
            String value = node.isShowingHintText() ? text : hint;
            if (order.telegram) {
                composer |= messageHint(value) || messageHint(desc) || id.contains("chat_input")
                        || (bounds.centerY() > ui.screen.centerY() && !search(value) && !search(desc));
            } else {
                gemini |= ReplyTracker.geminiLabel(value) || ReplyTracker.geminiLabel(desc)
                        || id.contains("assistant_robin_input") || id.contains("gemini_input");
            }
            return;
        }
        if (order.telegram) {
            if (bounds.centerY() <= ui.screen.top + ui.screen.height() / 6
                    && title(text, desc)) header = node;
            if (messageHint(text) || messageHint(desc)) composer = true;
            String received = ReplyTracker.telegram(text);
            if (received.isEmpty()) received = ReplyTracker.telegram(desc);
            if (!received.isEmpty()) consider(received, bounds.centerY());
            if (savedOnly ? savedTitle(text) || savedTitle(desc)
                    : order.listItem(desc) || order.title(text)) {
                AccessibilityNodeInfo item = node;
                for (int i = 0; i < 4 && ui.belongs(item); i++, item = item.getParent()) {
                    if (item.isEnabled() && item.isClickable() && item.isVisibleToUser()) {
                        if (row != null && !row.equals(item)) ambiguous = true;
                        row = item;
                        break;
                    }
                }
            }
        } else {
            if (bounds.centerY() > ui.screen.centerY())
                gemini |= ReplyTracker.geminiLabel(text) || ReplyTracker.geminiLabel(desc);
            if (node.isClickable()) return;
            if (ReplyTracker.geminiResponse(id, text) || ReplyTracker.geminiResponse(id, desc)) {
                String candidate = text.length() >= desc.length() ? text : desc;
                if (!candidate.equals("Gemini said") && !candidate.equals("Ответ Gemini"))
                    consider(candidate, bounds.centerY());
            }
        }
    }

    private boolean title(String text, String desc) {
        if (!savedOnly) return order.title(text) || order.title(desc);
        return fromTelegramMenu && (savedTitle(text) || savedTitle(desc));
    }

    static boolean savedTitle(String label) {
        return "Избранное".equalsIgnoreCase(label.trim()) || "Saved Messages".equalsIgnoreCase(label.trim());
    }

    private static boolean messageHint(String value) {
        return ChargeExchange.messageLabel(value) || "Написать сообщение".equalsIgnoreCase(value);
    }

    private static boolean search(String value) {
        String label = value.toLowerCase(Locale.ROOT);
        return label.contains("search") || label.contains("поиск");
    }

    private void consider(String message, int y) {
        if (y >= latestY && !message.isEmpty()) {
            response = message;
            latestY = y;
        }
    }
}
