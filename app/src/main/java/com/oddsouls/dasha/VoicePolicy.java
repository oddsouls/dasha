package com.oddsouls.dasha;

import java.util.Locale;

final class VoicePolicy {
    enum Step { AWAY, LISTENING, MUTED, WAIT, START, LINK, ASSIST }
    private long nextAttempt;
    private long missingSince = -1;
    private int attempts;
    private boolean triedButton;

    // On Vivo the small orb can reappear with no transcript tree at all.
    // Enter focus once, then leave it only after observing the large orb.
    static final class Transcript {
        private int window = -1;
        private long emptySince = -1, retryAt, restoringUntil;
        private boolean clickedLarge;

        boolean toggle(int id, long now, boolean automatic, boolean busy, boolean setupSent,
                       boolean history, boolean large, boolean small) {
            if (id != window) {
                window = id;
                emptySince = -1;
                restoringUntil = retryAt = 0;
            }
            if (busy || history && !large || !small && !large) {
                emptySince = -1;
                if (history && small) restoringUntil = 0;
                return false;
            }
            if (large) {
                emptySince = -1;
                return (automatic || now < restoringUntil) && (!clickedLarge || now >= retryAt);
            }
            if (!setupSent || now < retryAt) return false;
            if (emptySince < 0) emptySince = now;
            return now - emptySince >= 400;
        }

        void clicked(boolean large, long now) {
            clickedLarge = large;
            emptySince = -1;
            retryAt = now + (large ? 6000 : 3000);
            if (!large) restoringUntil = now + 8000;
        }
    }

    static boolean active(String s) {
        switch (s.trim().toLowerCase(Locale.ROOT)) {
            case "turn microphone off": case "mute microphone": case "end voice conversation":
            case "выключить микрофон": case "отключить микрофон": case "завершить голосовой разговор":
                return true;
            default: return false;
        }
    }

    static boolean muted(String s) {
        return "turn microphone on".equalsIgnoreCase(s) || "unmute microphone".equalsIgnoreCase(s)
                || "включить микрофон".equalsIgnoreCase(s);
    }

    static boolean voiceOverlay(String label) {
        return "toggle focus mode".equalsIgnoreCase(label) || "переключить режим фокусировки".equalsIgnoreCase(label);
    }

    static boolean end(String s) {
        switch (s.trim().toLowerCase(Locale.ROOT)) {
            case "end": case "end voice conversation": case "end conversation":
            case "завершить": case "завершить голосовой разговор": case "завершить разговор":
                return true;
            default: return false;
        }
    }

    static boolean attachment(String s) {
        String label = s.trim().toLowerCase(Locale.ROOT);
        return label.equals("remove") || label.equals("удалить")
                || label.startsWith("remove ") || label.startsWith("удалить ");
    }

    static boolean start(String s) {
        switch (s.trim().toLowerCase(Locale.ROOT)) {
            case "start a voice conversation": case "start voice conversation":
            case "start voice mode": case "voice mode": case "open voice mode":
            case "начать голосовой разговор": case "начать голосовую беседу":
            case "начать голосовой режим": case "голосовой режим":
            case "перейти в голосовой режим": return true;
            default: return false;
        }
    }

    Step decide(long now, boolean chat, boolean live, boolean muted, boolean busy,
                boolean startControl, boolean composer) {
        if (!chat || busy || live || muted || startControl || !composer) missingSince = -1;
        if (!chat) return Step.AWAY;
        if (live || muted) {
            attempts = 0;
            triedButton = false;
            nextAttempt = 0;
            return muted ? Step.MUTED : Step.LISTENING;
        }
        if (busy || (!startControl && !composer)) return Step.WAIT;
        if (!startControl) {
            if (missingSince < 0) missingSince = now;
            if (now - missingSince < 2000) return Step.WAIT;
        }
        // A newly available start button takes priority over a pending deep-link retry.
        if (now < nextAttempt && (!startControl || triedButton)) return Step.WAIT;
        Step action;
        if (startControl && (!triedButton || attempts % 2 == 0)) {
            triedButton = true;
            action = Step.START;
        } else {
            action = attempts % 4 == 3 || (!startControl && attempts % 2 == 1) ? Step.LINK : Step.ASSIST;
        }
        nextAttempt = now + (attempts < 2 ? 2000 : attempts < 5 ? 5000 : 12000);
        attempts++;
        return action;
    }
}
