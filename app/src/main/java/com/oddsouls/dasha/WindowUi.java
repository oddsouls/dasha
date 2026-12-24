package com.oddsouls.dasha;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.function.Predicate;

/** A single reading of the foreground app. Never store or log the tree. */
final class WindowUi {
    final String pkg;
    final int id;
    final ArrayList<AccessibilityNodeInfo> nodes = new ArrayList<>();
    final Rect screen = new Rect();
    boolean blocked;
    String blockReason;
    boolean draft;
    boolean generating;

    WindowUi(AccessibilityNodeInfo root) {
        pkg = String.valueOf(root.getPackageName());
        id = root.getWindowId();
        root.getBoundsInScreen(screen);
        HashSet<AccessibilityNodeInfo> seen = new HashSet<>();
        ArrayDeque<AccessibilityNodeInfo> todo = new ArrayDeque<>();
        todo.push(root);
        while (!todo.isEmpty()) {
            AccessibilityNodeInfo node = todo.pop();
            if (!seen.add(node)) continue;
            if (seen.size() > 2048) {
                blocked = true;
                blockReason = "В окне больше 2048 элементов. Не удалось проверить его целиком. Откройте более простой экран.";
                break;
            }
            if (node.getPackageName() != null && !pkg.contentEquals(node.getPackageName())) continue;
            if (node.isVisibleToUser()) {
                if (node.isPassword()) {
                    blocked = true;
                    blockReason = "В окне есть поле пароля. Закройте форму входа и повторите запрос.";
                    break;
                }
                nodes.add(node);
                if (node.isEditable()) {
                    draft |= !contents(node).isEmpty();
                    continue;
                }
                generating |= ChargeExchange.stopLabel(node.getContentDescription())
                        || node.isClickable() && ChargeExchange.stopLabel(node.getText());
            }
            for (int i = node.getChildCount() - 1; i >= 0; i--) {
                AccessibilityNodeInfo child = node.getChild(i);
                if (child != null) todo.push(child);
            }
        }
    }

    static String text(CharSequence s) { return s == null ? "" : s.toString(); }
    static String contents(AccessibilityNodeInfo field) {
        return field.isShowingHintText() ? "" : text(field.getText());
    }

    boolean has(Predicate<String> matches) {
        for (AccessibilityNodeInfo n : nodes)
            if (!n.isEditable() && (matches.test(text(n.getContentDescription()))
                    || n.isClickable() && matches.test(text(n.getText())))) return true;
        return false;
    }

    boolean hasLabel(Predicate<String> matches) {
        for (AccessibilityNodeInfo node : nodes) {
            if (!node.isEditable() && (matches.test(text(node.getText()))
                    || matches.test(text(node.getContentDescription())))) return true;
        }
        return false;
    }

    AccessibilityNodeInfo voiceStart() {
        return button(VoicePolicy::start, true);
    }

    AccessibilityNodeInfo button(Predicate<String> matches) {
        return button(matches, false);
    }

    private AccessibilityNodeInfo button(Predicate<String> matches, boolean voice) {
        AccessibilityNodeInfo found = null;
        for (AccessibilityNodeInfo n : nodes) {
            if (n.isEditable() || (!voice && !n.isEnabled())) continue;
            if (!matches.test(text(n.getContentDescription()))
                    && !(n.isClickable() && matches.test(text(n.getText())))) continue;
            AccessibilityNodeInfo parent = n;
            for (int i = 0; parent != null && i < (voice ? 6 : 4); i++, parent = parent.getParent()) {
                if (!belongs(parent) || !parent.isVisibleToUser() || (!voice && !parent.isEnabled())
                        || parent.isEditable() || parent.isPassword()) break;
                if (parent.isClickable()) {
                    if (!parent.isEnabled()) break;
                    if (found != null && !found.equals(parent)) return null;
                    found = parent;
                    break;
                }
            }
        }
        return found;
    }

    // A generic Enter might insert a newline. Require an explicit send label from the focused editor.
    static boolean imeSend(AccessibilityNodeInfo field) {
        if (field == null || !field.isEditable() || !field.isFocused() || field.isPassword()
                || !field.isVisibleToUser() || !field.isEnabled()) return false;
        for (AccessibilityNodeInfo.AccessibilityAction action : field.getActionList()) {
            if (action.getId() == android.R.id.accessibilityActionImeEnter
                    && ChargeExchange.sendLabel(action.getLabel())) return true;
        }
        return false;
    }

    /** Compose can put the resource ID on a wrapper and its action on a child. */
    AccessibilityNodeInfo controlById(String resource) {
        AccessibilityNodeInfo match = null;
        for (AccessibilityNodeInfo node : nodes) {
            if (!node.isEnabled() || !node.isClickable() || node.isEditable()) continue;
            AccessibilityNodeInfo parent = node;
            for (int i = 0; i < 5 && belongs(parent); i++, parent = parent.getParent()) {
                if (!parent.isEnabled() || parent.isEditable() || parent.isPassword()) break;
                String name = text(parent.getViewIdResourceName());
                if (!name.equals(resource) && !name.endsWith("/" + resource)) continue;
                if (match != null && !match.equals(node)) return null;
                match = node;
                break;
            }
        }
        return match;
    }

    boolean belongs(AccessibilityNodeInfo n) {
        return n != null && pkg.equals(String.valueOf(n.getPackageName())) && id == n.getWindowId();
    }

    boolean valid(VoiceLaunchService service, AccessibilityNodeInfo n) {
        return !blocked && n != null && belongs(service.getRootInActiveWindow())
                && n.refresh() && belongs(n) && n.isEnabled() && n.isVisibleToUser()
                && !n.isPassword() && VoiceLaunchService.unlocked(service);
    }
}
