package com.oddsouls.dasha;

import java.util.Locale;

/** One visual key per turn. Two matching edges select a read-only measurement. */
final class VoiceSignal {
    private static final String[] COLORS = {"🟥", "🟦", "🟩", "🟨", "🟧", "🟫", "⬜", "⬛"};
    private static final int SIZE = 12;
    static final String PREFIX = "Current squares ";
    private final String id;
    private final String key;
    private final StringBuilder pieces = new StringBuilder();

    VoiceSignal(String id) {
        this.id = id;
        this.key = key(id);
    }

    static String key(String id) {
        long number = Long.parseLong(id, 16);
        // Eleven base-eight digits plus a check digit. The reader matches the entire key.
        int sum = 0;
        StringBuilder out = new StringBuilder();
        for (int shift = 30; shift >= 0; shift -= 3) {
            int color = (int) (number >>> shift) & 7;
            sum += color;
            out.append(COLORS[color]);
        }
        return out.append(COLORS[sum & 7]).toString();
    }

    static String setupId(String draft) {
        int start = draft.indexOf(PREFIX);
        if (start < 0) return null;
        start += PREFIX.length();
        int end = draft.indexOf('.', start);
        if (end < 0 || end - start > SIZE * 2) return null;
        String value = draft.substring(start, end);
        long number = 0;
        int pos = 0;
        for (int i = 0; i < SIZE - 1; i++) {
            int color = 0;
            while (color < COLORS.length && !value.startsWith(COLORS[color], pos)) color++;
            if (color == COLORS.length) return null;
            number = (number << 3) | color;
            pos += COLORS[color].length();
        }
        if (number > 0xffffffffL) return null;
        String token = String.format(Locale.ROOT, "%08x", number);
        return value.equals(key(token)) ? token : null;
    }

    private static boolean ignored(int cp) {
        return Character.isWhitespace(cp) || Character.isSpaceChar(cp) || cp == 0xfe0f || cp == 0x200b;
    }

    private static boolean square(int cp) {
        return cp == 0x2b1b || cp == 0x2b1c || (cp >= 0x1f7e5 && cp <= 0x1f7eb);
    }

    // One instance per UI scan. Never join text from separate scans.
    VoiceCommand read(CharSequence input) {
        if (input == null || input.length() == 0 || input.length() > 19_000) return null;
        String text = input.toString().trim();
        if (text.isEmpty()) return null;
        int end = text.length();
        if (text.endsWith(".")) end--;
        int offset = end;
        int keyStart = -1;
        int squares = 0;
        while (offset > 0) {
            int cp = text.codePointBefore(offset);
            if (!ignored(cp) && !square(cp)) break;
            offset -= Character.charCount(cp);
            if (square(cp) && ++squares == SIZE) keyStart = offset;
        }
        if (offset > 0) {
            pieces.setLength(0);
            if (keyStart < 1 || !Character.isWhitespace(text.charAt(keyStart - 1)))
                return VoiceCommand.read(text, id);
            offset = keyStart;
        }
        if (end - offset > 80) {
            pieces.setLength(0);
            return null;
        }
        StringBuilder row = new StringBuilder();
        for (int i = offset; i < end;) {
            int cp = text.codePointAt(i);
            if (square(cp)) row.appendCodePoint(cp);
            i += Character.charCount(cp);
        }
        if (offset > 0) {
            String payload = text.substring(0, offset).trim();
            if (!row.toString().equals(key) || payload.contains(key)) return null;
            return VoiceCommand.read(payload + " D" + id, id);
        }
        if (squares == SIZE + 2) pieces.setLength(0);
        pieces.append(row);
        int count = pieces.codePointCount(0, pieces.length());
        if (count < SIZE + 2) return null;
        String signal = pieces.toString();
        pieces.setLength(0);
        if (count != SIZE + 2) return null;
        if (signal.equals("🟪" + key + "🟪")) return VoiceCommand.read("BATTERY D" + id, id);
        if (signal.equals("🟦" + key + "🟦")) return VoiceCommand.read("TIME D" + id, id);
        if (signal.equals("🟩" + key + "🟩")) return VoiceCommand.read("POWER D" + id, id);
        return null;
    }
}
