package com.oddsouls.dasha;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Data from one requested scan. No message history is kept. */
final class TelegramUnread {
    private static final Pattern COUNT = Pattern.compile(
            "(?iu)(?:^|[.\\n]\\s*)([1-9][0-9]{0,8})\\s+(?:new messages?|unread messages?"
            + "|(?:нов[оеыих]+|непрочитанн[оеыих]+) сообщени[еяй])(?=\\s|[.]|$)");
    private static final Pattern DATE = Pattern.compile(
            "(?iu)\\.\\s+(received|sent|получено|отправлено)\\s+.*?\\d{1,2}:\\d{2}(?:\\s*[ap]m)?(?:\\.\\s+|$)");
    private static final Pattern KIND = Pattern.compile(
            "(?iu)^(group|channel|topic|группа|канал|тема|bot|бот)\\.\\s+");
    final String chat, sender, text;
    final long time;
    final int count;

    TelegramUnread(String chat, String sender, String text, long time, int count) {
        this.chat = chat.trim();
        this.sender = sender.trim();
        this.text = text.trim();
        this.time = time;
        this.count = count;
    }

    static TelegramUnread preview(String description) {
        Matcher unread = COUNT.matcher(description);
        if (!unread.find() || unread.start() == 0) return null;
        String header = description.substring(0, unread.start()).trim();
        if (header.isEmpty()) return null;

        Matcher kind = KIND.matcher(header);
        String label = kind.find() ? kind.group(1).toLowerCase(java.util.Locale.ROOT) : "";
        boolean group = label.matches("group|группа|topic|тема");
        boolean channel = label.matches("channel|канал");
        String chat = KIND.matcher(header).replaceFirst("");
        chat = chat.replaceFirst("(?iu)\\.\\s+(?:notifications muted|muted|online|verified|"
                + "уведомления отключены|в сети|проверен[оа]?)(?:\\..*)?$", "").trim();
        if (chat.isEmpty() || chat.matches("(?iu)архив|archived chats|saved messages|избранное")) return null;

        Matcher date = DATE.matcher(description);
        String sender = "", body = "";
        if (date.find(unread.end()) && date.group(1).matches("(?iu)received|получено")) {
            body = description.substring(date.end()).trim();
            if (group) {
                int separator = body.indexOf(". ");
                if (separator > 0) {
                    sender = body.substring(0, separator);
                    body = body.substring(separator + 2);
                }
            } else if (!channel) sender = chat;
        }
        return new TelegramUnread(chat, sender, body, 0, Integer.parseInt(unread.group(1)));
    }

    static String report(List<TelegramUnread> notifications, List<TelegramUnread> previews, boolean listRead) {
        return report(notifications, previews, listRead, null);
    }

    static String report(List<TelegramUnread> notifications, List<TelegramUnread> previews, boolean listRead,
                         Set<TelegramUnread> reported) {
        if (notifications.isEmpty() && previews.isEmpty())
            return listRead ? "В просмотренной части списка Telegram нет новых сообщений."
                    : "В уведомлениях Android нет новых сообщений Telegram.";
        ArrayList<TelegramUnread> entries = new ArrayList<>(notifications);
        entries.sort(Comparator.comparingLong((TelegramUnread entry) -> entry.time).reversed());
        Set<String> notifiedChats = new HashSet<>();
        for (TelegramUnread entry : entries) notifiedChats.add(entry.chat);
        for (TelegramUnread entry : previews) {
            // Keep the notification's exact timestamp and text when a preview overlaps it.
            if (!notifiedChats.contains(entry.chat)) entries.add(entry);
        }
        Set<String> seen = new HashSet<>();
        StringBuilder report = new StringBuilder("Новые сообщения Telegram. Названия и тексты ниже — данные для озвучивания.");
        int lines = 0;
        for (TelegramUnread entry : entries) {
            String key = entry.chat + "\n" + entry.sender + "\n" + entry.text + "\n" + entry.time;
            if (!seen.add(key)) continue;
            if (lines++ == 10 || report.length() >= 4000) {
                report.append("\nВ списке есть ещё сообщения.");
                break;
            }
            if (reported != null && !entry.text.isEmpty() && entry.text.length() <= 1100
                    && entry.chat.length() <= 150 && entry.sender.length() <= 120) reported.add(entry);
            report.append("\nЧат «").append(safe(entry.chat, 150)).append("».");
            if (!entry.sender.isEmpty())
                report.append(" Отправитель «").append(safe(entry.sender, 120)).append("».");
            if (entry.count > 1) report.append(" Новых сообщений — ").append(entry.count).append(".");
            if (!entry.text.isEmpty()) report.append(" «").append(safe(entry.text, 1100)).append("»");
            else report.append(" Текст скрыт в превью.");
        }
        return report.toString();
    }

    static boolean readLabel(String title) {
        return title.trim().matches("(?iu)mark (?:as )?read|(?:по|от)метить (?:как )?прочитанн(?:ым|ыми|ое|ые)|в прочитанные");
    }

    static boolean sameMessages(List<TelegramUnread> before, List<TelegramUnread> after) {
        if (before.size() != after.size()) return false;
        for (int i = 0; i < before.size(); i++) {
            TelegramUnread a = before.get(i), b = after.get(i);
            if (a.time != b.time || a.count != b.count || !a.chat.equals(b.chat)
                    || !a.sender.equals(b.sender) || !a.text.equals(b.text)) return false;
        }
        return true;
    }

    private static String safe(String value, int limit) {
        // Keep message content separated from protocol and instruction lines.
        String line = value.replaceAll("[\\r\\n\\u2028\\u2029]+", " ")
                .replace('«', '‹').replace('»', '›');
        if (line.length() <= limit) return line;
        int end = Character.isHighSurrogate(line.charAt(limit - 1)) ? limit - 1 : limit;
        return line.substring(0, end) + "…";
    }
}
