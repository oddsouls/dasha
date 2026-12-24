package com.oddsouls.dasha;

/** Resume the voice task immediately, only from the app involved in this command. */
final class ChatReturn {
    enum Step { NONE, RESUME, WAIT }
    private String source;
    private long retryAt;

    void schedule(String pkg) {
        source = pkg;
        retryAt = 0;
    }

    boolean pending() { return source != null; }
    void clear() { source = null; }

    Step check(String foreground, long now) {
        if (source == null || !source.equals(foreground)) return Step.NONE;
        if (now < retryAt) return Step.WAIT;
        retryAt = now + 1500;
        return Step.RESUME;
    }
}
