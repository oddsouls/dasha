package com.oddsouls.dasha;

/** Only an active voice session owns the foreground. All calls run on the main thread. */
final class ChatReturn {
    enum Step { NONE, RESUME, WAIT, LINK, ASSIST }
    private long retryAt;
    private int attempts;

    void clear() {
        attempts = 0;
        retryAt = 0;
    }

    Step check(boolean enabled, boolean executing, boolean chat, boolean voice, long now) {
        if (!enabled || voice) clear();
        if (!enabled || executing || chat || voice) return Step.NONE;
        if (now < retryAt) return Step.WAIT;
        retryAt = now + (attempts == 0 ? 1500 : attempts < 4 ? 3000 : 12000);
        switch (attempts++ % 3) {
            case 0: return Step.RESUME;
            case 1: return Step.LINK;
            default: return Step.ASSIST;
        }
    }
}
