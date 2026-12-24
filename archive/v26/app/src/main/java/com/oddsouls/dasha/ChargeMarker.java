package com.oddsouls.dasha;

import java.nio.ByteBuffer;
import java.security.SecureRandom;

/** Single-use optical battery request. Each square carries two bits. */
final class ChargeMarker {
    private static final String[] SQUARES = {"🟥", "🟦", "🟩", "🟨"};
    private static final int PURPLE = 4;
    private static final int HALF = 8;
    private static final int SPAN = HALF + 1;
    private final int nonce;

    ChargeMarker() {
        this(new SecureRandom().nextInt(1 << 24));
    }

    ChargeMarker(int nonce) {
        this.nonce = nonce;
    }

    // CRC-8/SMBUS over three bytes, most significant byte first.
    static int checksum(int value) {
        int crc = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
            crc ^= (value >>> shift) & 255;
            for (int bit = 0; bit < 8; bit++)
                crc = ((crc << 1) ^ ((crc & 128) == 0 ? 0 : 7)) & 255;
        }
        return crc;
    }

    String row(int index) {
        int packet = (nonce << 8) | checksum(nonce);
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < HALF; i++)
            text.append(SQUARES[(packet >>> (30 - 2 * (index * HALF + i))) & 3]);
        return text.toString();
    }

    // The unframed prompt cannot trigger the scanner, even if it is visible in the chat.
    String prompt() {
        return "Ask Dasha for this phone’s battery level. Reply with ONLY two lines of square emoji. "
                + "Copy the two rows below exactly, in order. Add one purple square emoji at BOTH "
                + "ends of EACH row, for ten squares per line. Separate the rows with a blank line. No spaces or code block. "
                + "The last four colored squares are a checksum. Copy them unchanged. "
                + "Do not read the colors aloud or guess the charge. When Dasha’s reading arrives, "
                + "say the battery percentage in Russian.\n\n" + row(0) + "\n" + row(1);
    }

    // RGBA_8888 in byte order R,G,B,A. Ignore alpha, shadows and low saturation.
    private static int color(int rgba) {
        int r = rgba >>> 24, g = (rgba >>> 16) & 255, b = (rgba >>> 8) & 255;
        if (b - g > 40 && r - g > 35 && Math.abs(r - b) < 100) return PURPLE;
        if (r - g > 65 && r - b > 65) return 0;
        if (b - r > 65 && b - g > 35) return 1;
        if (g - r > 30 && g - b > 35) return 2;
        if (r - b > 70 && g - b > 65 && r >= g - 15) return 3;
        return -1;
    }

    enum Result {
        BLACK("Кадр выглядит чёрным."),
        EMPTY("Цветной рамки нет."),
        EDGE("Видна фиолетовая метка, целой строки нет."),
        ROW("Видна строка, первая строка этого теста не найдена."),
        FIRST("Вижу первую строку. Нужна вторая в том же кадре."),
        WRONG("Вторая строка не соответствует тесту."),
        BAD_CRC("Контрольная сумма не совпала."),
        MATCH("Обе строки и контрольная сумма верны.");

        final String description;

        Result(String description) { this.description = description; }
    }

    /** A single pass over visible ChatGPT nodes. Keep only the progress, never chat text. */
    final class TextScan {
        private final String expected = "🟪" + row(0) + "🟪🟪" + row(1) + "🟪";
        private int matched;
        Result result = Result.EMPTY;

        void accept(CharSequence text) {
            if (text == null || result == Result.MATCH) return;
            for (int i = 0; i < text.length();) {
                int cp = Character.codePointAt(text, i);
                i += Character.charCount(cp);
                if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)
                        || cp == 0xfe0f || cp == 0x200b) continue;
                if (cp == 0x1f7ea && result == Result.EMPTY) result = Result.EDGE;
                if (cp != expected.codePointAt(matched)) {
                    matched = 0;
                    if (cp != expected.codePointAt(0)) continue;
                }
                matched += Character.charCount(cp);
                if (matched == expected.length()) {
                    result = Result.MATCH;
                    return;
                }
                if (matched == expected.length() / 2) result = Result.FIRST;
            }
        }
    }

    // Sample one scanline in four. Only inspect the grid around purple anchors.
    Result scan(ByteBuffer rgba, int width, int height, int stride) {
        Result result = Result.BLACK;
        int firstX = -1, firstY = -1, firstPitch = 0;
        for (int y = 4; y < height - 4; y += 4) {
            for (int x = 0; x < width; x += 4) {
                int pixel = rgba.getInt(y * stride + 4 * x);
                if (result == Result.BLACK && (pixel & 0xe0e0e000) != 0) result = Result.EMPTY;
                if (color(pixel) != PURPLE) continue;
                int left = x;
                while (left > 0 && color(rgba.getInt(y * stride + 4 * (left - 1))) == PURPLE) left--;
                while (x < width && color(rgba.getInt(y * stride + 4 * x)) == PURPLE) x++;
                int size = x - left;
                if (size < 10 || size * SPAN > width) continue;
                if (result.ordinal() < Result.EDGE.ordinal()) result = Result.EDGE;
                int center = (left + x) / 2;
                int end = Math.min(width, center + size * (SPAN + 4));
                for (int right = center + size * (SPAN - 1); right < end; right++) {
                    if (color(rgba.getInt(y * stride + 4 * right)) != PURPLE) continue;
                    int start = right;
                    while (right < width && color(rgba.getInt(y * stride + 4 * right)) == PURPLE) right++;
                    if (Math.abs(right - start - size) > size / 3) continue;
                    int distance = (right + start) / 2 - center;
                    int pitch = Math.round((float) distance / SPAN);
                    int data = readRow(rgba, width, height, stride, center, y, distance);
                    if (data < 0) continue;
                    if (result.ordinal() < Result.ROW.ordinal()) result = Result.ROW;
                    if (firstX >= 0 && Math.abs(firstPitch - pitch) <= pitch / 4
                            && Math.abs(center - firstX) <= pitch && y - firstY >= pitch * 0.8
                            && y - firstY <= pitch * 3.5) {
                        if ((data >>> 8) != (nonce & 255)) {
                            if (result != Result.BAD_CRC) result = Result.WRONG;
                        } else if ((data & 255) != checksum(nonce)) result = Result.BAD_CRC;
                        else return Result.MATCH;
                    }
                    if ((firstX < 0 || y - firstY > pitch * 3.5) && data == (nonce >>> 8)) {
                        if (result.ordinal() < Result.FIRST.ordinal()) result = Result.FIRST;
                        firstX = center;
                        firstY = y;
                        firstPitch = pitch;
                    }
                }
            }
        }
        return result;
    }

    private int readRow(ByteBuffer rgba, int width, int height, int stride, int x, int y, int distance) {
        int radius = Math.max(2, distance / (SPAN * 5));
        if (x < radius || x + distance + radius >= width || y < radius || y + radius >= height) return -1;
        int data = 0;
        for (int i = 0; i <= SPAN; i++) {
            int cx = x + Math.round((float) (i * distance) / SPAN);
            // Tolerate two noisy samples per square while requiring every symbol and the CRC.
            int counts = 0;
            int target = -1;
            for (int dy = -radius; dy <= radius; dy += radius) {
                for (int dx = -radius; dx <= radius; dx += radius) {
                    int sample = color(rgba.getInt((y + dy) * stride + (cx + dx) * 4));
                    if (sample < 0) continue;
                    counts += 1 << (4 * sample);
                    if (((counts >>> (4 * sample)) & 15) >= 7) target = sample;
                }
            }
            if (i == 0 || i == SPAN) {
                if (target != PURPLE) return -1;
            } else {
                if (target < 0 || target == PURPLE) return -1;
                data = (data << 2) | target;
            }
        }
        return data;
    }
}
