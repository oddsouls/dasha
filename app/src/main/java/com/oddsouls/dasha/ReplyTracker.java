package com.oddsouls.dasha;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Only completed visible responses, kept in memory while this order is active. */
final class ReplyTracker {
    private static final Pattern RECEIVED = Pattern.compile(
            "(?iu)(?:^|[\\n,])\\s*(?:received|получено|получено сообщение|принято)\\s+[^\\n]*?\\d{1,2}:\\d{2}");
    private final String prior;
    private final String own;
    private String candidate;
    private long since;

    ReplyTracker(String prior, String own) {
        this.prior = prior;
        this.own = own;
    }

    static String telegram(String value) {
        Matcher m = RECEIVED.matcher(value);
        return m.find() ? value.substring(0, m.start()).trim() : "";
    }

    static String message(String text, boolean saved) {
        String tag = saved ? "sent|отправлено" : "received|получено|принято";
        Matcher metadata = Pattern.compile("(?iu)[\\s,]+(?:" + tag
                + ")(?: (?:at|в|сегодня в|today at))?\\s+\\d{1,2}:\\d{2}(?: [ap]m)?(?:, [^\\n]{1,60})?\\s*$").matcher(text);
        if (metadata.find()) return text.substring(0, metadata.start()).trim();
        return saved ? "" : telegram(text);
    }

    static boolean sameReply(String visible, String copied, boolean telegram) {
        if (visible == null || copied == null || copied.trim().isEmpty() || visible.trim().isEmpty()) return false;
        String expected = visible.trim().replace("\r\n", "\n");
        String actual = copied.trim().replace("\r\n", "\n");
        if (telegram) return actual.equals(expected);
        String clean = actual.replaceAll("[\\s\\p{Z}*_#~\u0060]+", "");
        String fragment = expected.replaceAll("[\\s\\p{Z}*_#~\u0060]+", "");
        return actual.equals(expected) || !fragment.isEmpty() && (clean.equals(fragment)
                || fragment.length() >= 24 && clean.contains(fragment));
    }

    static boolean geminiBusy(String label) {
        String s = label.trim().toLowerCase(Locale.ROOT);
        return s.equals("stop generating") || s.equals("stop response") || s.equals("stop generating response")
                || s.equals("остановить ответ") || s.equals("остановить генерацию") || s.equals("остановить генерацию ответа");
    }

    static boolean geminiLabel(String value) {
        String s = value.toLowerCase(Locale.ROOT);
        return s.startsWith("ask gemini") || s.startsWith("enter a prompt")
                || s.startsWith("спросите gemini") || s.startsWith("спросить gemini") || s.startsWith("напишите gemini")
                || s.startsWith("введите запрос") || s.startsWith("попросите gemini");
    }

    static boolean copyResponse(String label) {
        return "Скопировать".equalsIgnoreCase(label) || "Copy".equalsIgnoreCase(label)
                || "Copy response".equalsIgnoreCase(label) || "Копировать ответ".equalsIgnoreCase(label)
                || "Скопировать ответ".equalsIgnoreCase(label) || "Copy text".equalsIgnoreCase(label)
                || "Копировать текст".equalsIgnoreCase(label);
    }

    static boolean geminiResponse(String id, String label) {
        String s = id.toLowerCase(Locale.ROOT);
        return s.endsWith("/assistant_robin_text") || s.contains("response_text") || s.contains("model_response") || s.contains("answer_text")
                || s.contains("response_content") || label.startsWith("Gemini said")
                || label.startsWith("Ответ Gemini") || label.startsWith("Gemini ответил");
    }

    String observe(String value, boolean streaming, long now) {
        String clean = value.trim();
        if (streaming || clean.isEmpty() || clean.equals(prior) || clean.equals(own)) {
            candidate = null;
            return null;
        }
        if (!clean.equals(candidate)) {
            candidate = clean;
            since = now;
            return null;
        }
        return now - since < 2000 ? null : clean;
    }
}
