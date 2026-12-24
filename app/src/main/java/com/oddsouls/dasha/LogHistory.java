package com.oddsouls.dasha;

final class LogHistory {
    private static final int CAPACITY = 200;

    static String prepend(String old, String line) {
        int end = 0;
        for (int i = 1; i < CAPACITY; i++) {
            int boundary = old.indexOf('\n', end);
            if (boundary < 0) return old.isEmpty() ? line : line + "\n" + old;
            end = boundary + 1;
        }
        return line + "\n" + old.substring(0, end - 1);
    }
}
