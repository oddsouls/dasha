package com.oddsouls.dasha;

import java.util.Locale;

final class VoicePolicy {
    enum Step { AWAY, LISTENING, MUTED, WAIT, START, LINK, ASSIST }
    private long nextAttempt;
    private long missingSince = -1;
    private int attempts;
    private boolean triedButton;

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

    static boolean attachment(String s) {
        String label = s.trim().toLowerCase(Locale.ROOT);
        return label.equals("remove") || label.equals("удалить") || label.startsWith("remove attachment") || label.startsWith("remove image")
                || label.startsWith("remove file") || label.startsWith("удалить вложение")
                || label.startsWith("удалить изображение") || label.startsWith("удалить файл");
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
