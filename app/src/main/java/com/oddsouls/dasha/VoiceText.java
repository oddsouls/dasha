package com.oddsouls.dasha;

import java.util.Locale;
import java.util.regex.Pattern;

/** Only an assistant line starting with the configured word is a request. */
final class VoiceText {
    static final String DEFAULT_WORD = "DASHA";
    static final String LABEL = "Action suffix D";
    private static final Pattern WORD = Pattern.compile("[a-zA-Zа-яА-ЯёЁ]{2,24}");

    static boolean validWord(String word) {
        return word != null && WORD.matcher(word).matches();
    }

    static String setupId(String draft) {
        int start = draft.indexOf(LABEL);
        if (start < 0) return null;
        start += LABEL.length();
        if (start + 8 > draft.length()) return null;
        String token = draft.substring(start, start + 8);
        return token.matches("[0-9a-f]{8}") ? token : null;
    }

    static VoiceCommand read(String word, String text, String id) {
        if (text == null || text.length() > 19_000 || id == null) return null;
        String line = text.trim();
        if (line.length() <= word.length() || !line.regionMatches(true, 0, word, 0, word.length())
                || !Character.isWhitespace(line.charAt(word.length()))) return null;
        String body = line.substring(word.length()).trim();
        if (body.contains("\n") || body.contains("\r")) return null;
        String name = body.toUpperCase(Locale.ROOT);
        if (name.endsWith(".")) name = name.substring(0, name.length() - 1);
        switch (name) {
            case "TIME": case "BATTERY": case "POWER": case "TOOLS":
                return VoiceCommand.read(name + " D" + id, id);
            default: return VoiceCommand.read(body, id);
        }
    }

    /** Track the newest user bubble and assistant command, regardless of traversal order. */
    static final class Scan {
        private final String word, id;
        private int questionY = Integer.MIN_VALUE, commandY = Integer.MIN_VALUE;
        private int boundaryY = Integer.MIN_VALUE;
        private long question;
        private boolean conflict;
        private VoiceCommand found;
        private boolean simple;

        Scan(String word, String id) { this.word = word; this.id = id; }

        void observe(String text, int leftPercent, int top, int nodeId) {
            if (text == null || text.isEmpty()) return;
            if (leftPercent >= 18) {
                if (text.contains(LABEL + id)) boundaryY = Math.max(boundaryY, top);
                if (top > questionY) {
                    questionY = top;
                    question = text.startsWith("Результат Даши.") || text.startsWith("Ошибка Даши.")
                            || text.startsWith("Dasha phone bridge.") || text.contains(LABEL)
                            ? 0 : ((long) nodeId << 32) ^ (text.hashCode() & 0xffffffffL);
                }
                return;
            }
            VoiceCommand command = read(word, text, id);
            if (command == null || top < commandY) return;
            if (top == commandY && found != null && !found.same(command)) conflict = true;
            if (top > commandY) conflict = false;
            commandY = top;
            simple = !text.toLowerCase(Locale.ROOT).contains(id);
            found = command;
        }

        long question() { return question; }

        VoiceCommand request(long previous) {
            if (found == null || conflict || commandY <= questionY) return null;
            // Reusable readings require a fresh visible user turn. Never replay a bubble
            // just because a result was submitted while the old request was still visible.
            if (simple && (question == 0 || (question == previous && boundaryY == Integer.MIN_VALUE)))
                return null;
            return found;
        }
    }
}
