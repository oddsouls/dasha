package com.oddsouls.dasha;

import java.security.SecureRandom;

/** Single-use battery request. Each square carries two bits. */
final class ChargeMarker {
    private static final String[] SQUARES = {"🟥", "🟦", "🟩", "🟨"};
    private static final int HALF = 8;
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

    enum Result {
        EMPTY("Жду код от ChatGPT."),
        EDGE("Видна часть кода."),
        FIRST("Вижу первую строку. Жду вторую."),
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
}
