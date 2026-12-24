package com.oddsouls.dasha;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only the transient Telegram chat preview, outside the actual conversation. */
final class TelegramPreview {
    private static final Pattern DELIVERY = Pattern.compile(
            "(?iuU)[\\s,]+(received|sent|получено|отправлено|принято)\\s+(?:(?:today at|yesterday at|at|"
            + "сегодня в|вчера в|в)\\s+)?\\d{1,2}:\\d{2}(?:\\s*[ap]m)?");
    final List<TelegramUnread> messages = new ArrayList<>();
    final List<String> rows = new ArrayList<>();
    final String title;
    final boolean complete;

    private TelegramPreview(String title, List<Line> lines, boolean complete, String sender) {
        this.title = title;
        this.complete = complete;
        for (Line line : lines) {
            rows.add(line.raw);
            messages.add(new TelegramUnread(title, sender, line.text, 0, 1));
        }
    }

    private static boolean markRead(String label) {
        return label.matches("(?iu)mark as read|пометить (?:как )?прочитанным|"
                + "отметить (?:как )?прочитанным|отметить как прочитанное");
    }

    private static boolean markUnread(String label) {
        return label.matches("(?iu)mark as unread|пометить (?:как )?непрочитанным|"
                + "отметить (?:как )?непрочитанным|отметить как непрочитанное");
    }

    private static boolean label(AccessibilityNodeInfo n, java.util.function.Predicate<String> match) {
        return !n.isEditable() && (match.test(WindowUi.text(n.getText())) || match.test(WindowUi.text(n.getContentDescription())));
    }

    static boolean shown(WindowUi ui) {
        return ui.hasLabel(s -> markRead(s) || markUnread(s));
    }

    static boolean unread(WindowUi ui) {
        return ui.hasLabel(TelegramPreview::markRead) && !ui.hasLabel(TelegramPreview::markUnread);
    }

    static AccessibilityNodeInfo.AccessibilityAction openAction(AccessibilityNodeInfo node) {
        if (node.isEditable()) return null;
        for (AccessibilityNodeInfo.AccessibilityAction action : node.getActionList()) {
            String name = WindowUi.text(action.getLabel());
            if (name.matches("(?iu)chat preview|предпросмотр чата|просмотр чата|предварительный просмотр чата"))
                return action;
        }
        return null;
    }

    private static boolean below(AccessibilityNodeInfo n, AccessibilityNodeInfo root) {
        for (int i = 0; n != null && i < 16; i++, n = n.getParent())
            if (n.equals(root)) return true;
        return false;
    }

    private static AccessibilityNodeInfo menuLabel(WindowUi ui) {
        AccessibilityNodeInfo found = null;
        for (AccessibilityNodeInfo n : ui.nodes) {
            if (!label(n, TelegramPreview::markRead)) continue;
            if (found != null) return null;
            found = n;
        }
        return found;
    }

    static boolean mark(VoiceLaunchService service, WindowUi ui) {
        AccessibilityNodeInfo label = menuLabel(ui);
        if (!unread(ui) || !ui.valid(service, label) || !label(label, TelegramPreview::markRead)) return false;
        AccessibilityNodeInfo button = label;
        for (int i = 0; button != null && i < 4; i++, button = button.getParent()) {
            if (!ui.belongs(button)) return false;
            if (button.isClickable()) return ui.valid(service, button)
                    && button.performAction(AccessibilityNodeInfo.ACTION_CLICK);
        }
        return false;
    }

    private static final class Line {
        final String raw, text;
        final boolean incoming;
        final int top;
        Line(String raw, Matcher delivery, int top) {
            this.raw = raw;
            text = raw.substring(0, delivery.start()).trim();
            incoming = !delivery.group(1).matches("(?iu)sent|отправлено");
            this.top = top;
        }
    }

    private static Line line(String raw, int top) {
        Matcher delivery = DELIVERY.matcher(raw);
        Line result = null;
        while (delivery.find()) result = new Line(raw, delivery, top);
        return result;
    }

    private static TelegramPreview missing(Consumer<String> diagnostic, String reason) {
        diagnostic.accept(reason);
        return null;
    }

    static TelegramPreview read(WindowUi ui, String windowTitle, Consumer<String> diagnostic) {
        AccessibilityNodeInfo menu = menuLabel(ui);
        if (menu == null || !unread(ui)) return missing(diagnostic, "В предпросмотре нет одного пункта «Пометить прочитанным».");
        AccessibilityNodeInfo marker = null;
        for (AccessibilityNodeInfo node : ui.nodes) {
            if (label(node, s -> s.matches("(?iu)unread messages|непрочитанные сообщения"))) {
                marker = node;
                break;
            }
        }
        Rect bounds = new Rect();
        menu.getBoundsInScreen(bounds);
        int menuTop = bounds.top;
        AccessibilityNodeInfo list = null;
        Rect listBounds = new Rect();
        for (AccessibilityNodeInfo n : ui.nodes) {
            if (!WindowUi.text(n.getClassName()).endsWith("RecyclerView")) continue;
            n.getBoundsInScreen(bounds);
            if (bounds.width() < ui.screen.width() / 2 || bounds.bottom > menuTop) continue;
            boolean markerInside = marker != null && below(marker, n);
            if (!markerInside && (bounds.left <= ui.screen.left || bounds.right >= ui.screen.right)) continue;
            if (list != null && !markerInside && (marker != null && below(marker, list)
                    || bounds.height() >= listBounds.height())) continue;
            list = n;
            n.getBoundsInScreen(listBounds);
        }
        if (list == null) return missing(diagnostic, "Android не показал область сообщений предпросмотра.");

        String title = "", subtitle = "";
        AccessibilityNodeInfo header = null;
        for (AccessibilityNodeInfo n : ui.nodes) {
            if (!label(n, s -> s.matches("(?iu)profile photo|фото профиля|фотография профиля"))) continue;
            n.getBoundsInScreen(bounds);
            if (listBounds.contains(bounds.centerX(), bounds.centerY())
                    && bounds.centerY() < listBounds.top + listBounds.height() / 3) {
                if (header == null) header = n.getParent();
            }
        }
        int titleTop = Integer.MAX_VALUE;
        for (AccessibilityNodeInfo n : ui.nodes) {
            if (header == null || !WindowUi.text(n.getClassName()).endsWith("TextView")
                    || !below(n, header) || n.getText() == null) continue;
            n.getBoundsInScreen(bounds);
            if (bounds.top < titleTop) {
                subtitle = title;
                title = n.getText().toString().trim();
                titleTop = bounds.top;
            } else subtitle = n.getText().toString().trim();
        }
        if (title.isEmpty() && !windowTitle.isEmpty() && !windowTitle.matches("(?iu)telegram|телеграм|unknown")) {
            for (AccessibilityNodeInfo n : ui.nodes) {
                if (!windowTitle.equals(WindowUi.text(n.getText()).trim())) continue;
                n.getBoundsInScreen(bounds);
                if (listBounds.contains(bounds.centerX(), bounds.centerY())
                        && bounds.centerY() < listBounds.top + listBounds.height() / 4) {
                    title = windowTitle;
                    break;
                }
            }
        }
        if (title.isEmpty()) return missing(diagnostic, "Telegram не показал заголовок предпросмотра.");

        int divider = -1;
        if (marker != null) {
            marker.getBoundsInScreen(bounds);
            if (listBounds.contains(bounds.centerX(), bounds.centerY())) divider = bounds.bottom;
        }
        int missingMessageAt = -1;
        List<Line> lines = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (AccessibilityNodeInfo n : ui.nodes) {
            if (n.equals(list) || n.isEditable()) continue;
            n.getBoundsInScreen(bounds);
            if (bounds.isEmpty() || bounds.left < listBounds.left || bounds.right > listBounds.right
                    || bounds.top >= listBounds.bottom || bounds.bottom <= listBounds.top) continue;
            boolean messageAction = n.getActionList().stream().anyMatch(a -> WindowUi.text(a.getLabel())
                    .matches("(?iu)message options|enter selection mode|параметры сообщения|выбрать сообщение"));
            if (!messageAction && !below(n, list)) continue;
            Line line = line(WindowUi.text(n.getText()), bounds.top);
            if (line == null) line = line(WindowUi.text(n.getContentDescription()), bounds.top);
            if (line != null && !line.text.isEmpty()) {
                if (seen.add(line.top + "\n" + line.raw)) lines.add(line);
            } else if (messageAction) missingMessageAt = Math.max(missingMessageAt, bounds.top);
        }
        if (lines.isEmpty()) return missing(diagnostic, "Telegram показал предпросмотр, но не раскрыл текст сообщений.");
        lines.sort(Comparator.comparingInt(entry -> entry.top));
        boolean forward = list.getActionList().stream()
                .anyMatch(a -> a.getId() == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                        || a.getId() == AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.getId());
        boolean complete = divider >= 0 && !forward && missingMessageAt < divider;
        List<Line> unreadLines = new ArrayList<>();
        for (Line line : lines) {
            if (line.top >= divider && line.incoming) unreadLines.add(line);
            else if (line.top >= divider) complete = false;
        }
        if (divider < 0) {
            // The chat is unread but Telegram hid the boundary. Report the latest visible incoming message only.
            Line last = lines.get(lines.size() - 1);
            if (forward || !last.incoming || missingMessageAt >= last.top)
                return missing(diagnostic, "Предпросмотр без разделителя не показывает последнее входящее сообщение.");
            unreadLines.clear();
            unreadLines.add(last);
        }
        if (unreadLines.isEmpty())
            return missing(diagnostic, "Ниже разделителя пока нет доступного текста входящего сообщения.");
        String status = subtitle.toLowerCase(Locale.ROOT);
        String sender = status.matches("(?s).*(?:members|участник|участниц).*") ? "" : title;
        return new TelegramPreview(title, unreadLines, complete, sender);
    }

    boolean sameCompletePreview(TelegramPreview other) {
        return complete && other != null && other.complete && title.equals(other.title) && rows.equals(other.rows);
    }
}
