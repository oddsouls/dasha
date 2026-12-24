package com.oddsouls.dasha;

import android.graphics.Rect;
import android.view.accessibility.AccessibilityNodeInfo;
import java.time.LocalDate;
import java.time.Month;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Dates and message order come from Telegram's visible history. */
final class TelegramHistory {
    private static final String[] MONTHS = {"января", "февраля", "марта", "апреля", "мая", "июня",
            "июля", "августа", "сентября", "октября", "ноября", "декабря"};
    private static final String[] ENGLISH = {"january", "february", "march", "april", "may", "june",
            "july", "august", "september", "october", "november", "december"};
    private static final Pattern DAY = Pattern.compile("(?iu)^(\\d{1,2})\\s+([\\p{L}]+)\\.?(?:[,\\s]+\\d{4}(?:\\s*г\\.?)?)?$");
    private static final Pattern EN_DAY = Pattern.compile("(?iu)^([\\p{L}]+)\\.?\\s+(\\d{1,2})(?:,?\\s+\\d{4})?$");
    private static final Pattern DELIVERY = Pattern.compile("(?iu)[\\s,]+(received|sent|получено|отправлено|принято)\\s+"
            + "(?:(?:today at|yesterday at|at|сегодня в|вчера в|в)\\s+)?(\\d{1,2}:\\d{2})(?:\\s*[ap]m)?");

    static String date(String label, LocalDate today) {
        String clean = label.trim().toLowerCase(Locale.ROOT);
        if (clean.equals("today") || clean.equals("сегодня")) return format(today);
        if (clean.equals("yesterday") || clean.equals("вчера")) return format(today.minusDays(1));
        Matcher day = DAY.matcher(clean);
        if (day.matches()) return format(day.group(1), day.group(2));
        Matcher en = EN_DAY.matcher(clean);
        if (en.matches()) return format(en.group(2), en.group(1));
        return null;
    }

    private static String format(LocalDate day) {
        return day.getDayOfMonth() + " " + MONTHS[day.getMonthValue() - 1];
    }

    private static String format(String number, String name) {
        int day = Integer.parseInt(number);
        for (int i = 0; i < MONTHS.length; i++) {
            if (!(name.equals(MONTHS[i]) || name.equals(ENGLISH[i])
                    || name.length() >= 3 && (MONTHS[i].startsWith(name) || ENGLISH[i].startsWith(name)))) continue;
            return day >= 1 && day <= Month.of(i + 1).maxLength() ? day + " " + MONTHS[i] : null;
        }
        return null;
    }

    static final class Entry {
        final String text, time, key;
        final boolean incoming;
        final int y, node;
        String date;

        Entry(String text, String time, boolean incoming, int y, int node) {
            this.text = text;
            this.time = time;
            this.incoming = incoming;
            this.y = y;
            this.node = node;
            key = (incoming ? "in" : "out") + "\n" + time + "\n" + text;
        }

        String identity() { return node + "\n" + key; }
        String report() { return date + ". " + text; }
    }

    static Entry entry(String raw, int y, int node) {
        Matcher match = DELIVERY.matcher(raw);
        Entry result = null;
        while (match.find()) {
            String body = raw.substring(0, match.start()).trim();
            if (!body.isEmpty()) result = new Entry(body, match.group(2),
                    !match.group(1).matches("(?iu)sent|отправлено"), y, node);
        }
        return result;
    }

    static boolean unread(String title) {
        return title.matches("(?iu)unread messages|непрочитанные сообщения");
    }

    final AccessibilityNodeInfo list;
    final List<Entry> messages = new ArrayList<>();
    final Rect viewport = new Rect();
    int unreadY = -1;

    private TelegramHistory(AccessibilityNodeInfo list) {
        this.list = list;
        list.getBoundsInScreen(viewport);
    }

    private static boolean inside(AccessibilityNodeInfo node, AccessibilityNodeInfo list) {
        for (int i = 0; node != null && i < 16; i++, node = node.getParent())
            if (node.equals(list)) return true;
        return false;
    }

    static TelegramHistory read(WindowUi ui, Map<String, String> knownDates, LocalDate today) {
        // A toolbar, suggestions and the chat can each expose a separate list.
        // Match message metadata first, then identify the one container holding those rows.
        AccessibilityNodeInfo list = null;
        ArrayList<AccessibilityNodeInfo> lists = new ArrayList<>();
        for (AccessibilityNodeInfo n : ui.nodes) {
            String type = WindowUi.text(n.getClassName());
            if (!type.endsWith("RecyclerView") && !type.endsWith("ListView")) continue;
            lists.add(n);
        }
        if (lists.size() == 1) list = lists.get(0);
        else if (lists.size() > 1) {
            for (AccessibilityNodeInfo row : ui.nodes) {
                if (row.isEditable()) continue;
                String value = WindowUi.text(row.getText());
                if (value.isEmpty()) value = WindowUi.text(row.getContentDescription());
                if (!DELIVERY.matcher(value).find()) continue;
                for (AccessibilityNodeInfo candidate : lists) {
                    if (!inside(row, candidate)) continue;
                    if (list != null && !list.equals(candidate)) {
                        if (inside(list, candidate)) continue;
                        if (!inside(candidate, list)) return null;
                    }
                    list = candidate;
                }
            }
        }
        // Some Android builds flatten Telegram's list but retain the dated message rows.
        boolean flattened = lists.isEmpty();
        if (flattened && !ui.nodes.isEmpty()) list = ui.nodes.get(0);
        if (list == null) return null;
        TelegramHistory page = new TelegramHistory(list);
        Rect bounds = new Rect();
        List<Entry> rows = new ArrayList<>();
        Map<Integer, String> dates = new HashMap<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (AccessibilityNodeInfo n : ui.nodes) {
            if (n.equals(list) || n.isEditable() || !flattened && !inside(n, list)) continue;
            n.getBoundsInScreen(bounds);
            if (bounds.isEmpty()) continue;
            String value = WindowUi.text(n.getText());
            if (value.isEmpty()) value = WindowUi.text(n.getContentDescription());
            if (unread(value)) {
                page.unreadY = bounds.bottom;
                continue;
            }
            Entry message = entry(value, bounds.top, n.hashCode());
            if (message != null) {
                if (seen.add(message.y + "\n" + message.key)) rows.add(message);
            } else {
                String date = date(value, today);
                if (date != null) dates.put(bounds.top, date);
            }
        }
        if (flattened && rows.isEmpty()) return null;
        rows.sort(Comparator.comparingInt(row -> row.y));
        List<Integer> dayRows = new ArrayList<>(dates.keySet());
        java.util.Collections.sort(dayRows);

        // A scroll can hide the date separator. Reuse a date from an overlapping visible message.
        int day = 0;
        List<Entry> segment = new ArrayList<>();
        String current = null;
        for (Entry row : rows) {
            while (day < dayRows.size() && dayRows.get(day) <= row.y) {
                datesForSegment(segment, current, knownDates);
                segment.clear();
                current = dates.get(dayRows.get(day++));
            }
            segment.add(row);
        }
        datesForSegment(segment, current, knownDates);
        page.messages.addAll(rows);
        return page;
    }

    private static void datesForSegment(List<Entry> rows, String explicit, Map<String, String> known) {
        String date = explicit;
        if (date == null) {
            for (Entry row : rows) {
                String fromOverlap = known.get(row.identity());
                if (fromOverlap == null) continue;
                if (date != null && !date.equals(fromOverlap)) return;
                date = fromOverlap;
            }
        }
        if (date == null) return;
        for (Entry row : rows) {
            row.date = date;
            known.put(row.identity(), date);
        }
        if (known.size() > 300) known.clear();
    }

    Entry firstUnread() {
        if (unreadY < 0) return null;
        for (Entry row : messages) if (row.incoming && row.y >= unreadY) return row;
        return null;
    }

    int index(Entry anchor) {
        int found = -1;
        for (int i = 0; i < messages.size(); i++) {
            Entry item = messages.get(i);
            if (!item.key.equals(anchor.key)) continue;
            if (item.node == anchor.node) return i;
            if (found >= 0) return -1;
            found = i;
        }
        return found;
    }
}
