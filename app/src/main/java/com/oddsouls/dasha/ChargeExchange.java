package com.oddsouls.dasha;

/** Only the two strings owned by the active session may be inserted and sent. */
final class ChargeExchange {
    enum Step { WAIT, WRITE, SEND, DRAFT, MANUAL, STOP }
    private static final long SEND_WAIT_MS = 10_000;
    private long busyUntil;
    private int window = -1;
    private boolean wrotePrompt;
    private boolean wroteAnswer;
    private long sendUntil;
    private boolean pending;
    private boolean openedRequest;
    private boolean openedReply;

    boolean waitForGeneration(long now, boolean stopVisible) {
        if (stopVisible) busyUntil = now + 450;
        if (now >= busyUntil) return false;
        if (pending) sendUntil = busyUntil + SEND_WAIT_MS;
        return true;
    }

    static boolean stopLabel(CharSequence label) {
        if (label == null || label.length() > 50) return false;
        switch (label.toString().trim().toLowerCase(java.util.Locale.ROOT)) {
            case "stop": case "stop generating": case "stop generating response":
            case "stop generation": case "stop streaming": case "stop response":
            case "стоп": case "остановить": case "остановить генерацию":
            case "остановить ответ": case "остановить генерацию ответа":
                return true;
            default: return false;
        }
    }

    static boolean messageLabel(CharSequence label) {
        return "Message".equalsIgnoreCase(String.valueOf(label))
                || "Сообщение".equalsIgnoreCase(String.valueOf(label));
    }

    // Match the centre of a separate ChatGPT hint to its editor in screen coordinates.
    static boolean coversHint(int left, int top, int right, int bottom, int hintX, int hintY) {
        return left <= hintX && hintX < right && top <= hintY && hintY < bottom;
    }

    // Multiple controls are safe only if exactly one identifies itself as the composer.
    static final class Editors<T> {
        int count, identified;
        private T only, named;

        void add(T field, boolean isComposer) {
            count++;
            only = field;
            if (isComposer) {
                named = field;
                identified++;
            }
        }

        T select(boolean chat) {
            if (identified == 1) return named;
            return count == 1 && chat ? only : null;
        }
    }

    boolean openComposer(int windowId, boolean reply, boolean matchingCode) {
        if (pending || (window >= 0 && window != windowId)) return false;
        if (reply) {
            if (!wrotePrompt || wroteAnswer || !matchingCode || openedReply) return false;
            openedReply = true;
        } else {
            if (openedRequest || wrotePrompt) return false;
            openedRequest = true;
            window = windowId;
        }
        return true;
    }

    // Vivo's Compose editor appends one space to Accessibility writes. Preserve every other edit.
    static boolean sameDraft(String expected, CharSequence shown) {
        if (shown == null || expected == null || expected.isEmpty()) return false;
        int length = expected.length();
        return expected.contentEquals(shown) || shown.length() == length + 1
                && shown.charAt(length) == ' ' && expected.contentEquals(shown.subSequence(0, length));
    }

    Step next(int windowId, long now, boolean reply, boolean matchingCode, boolean composer,
              CharSequence existing, String expected, boolean sendButton) {
        if (window >= 0 && windowId != window) return Step.STOP;
        if (pending && reply && !wroteAnswer) pending = false;
        if (pending) {
            if (now >= sendUntil) {
                pending = false;
                return Step.MANUAL;
            }
            if (!composer || existing == null || existing.length() == 0) return Step.WAIT;
            if (!sameDraft(expected, existing)) {
                pending = false;
                return Step.DRAFT;
            }
            if (!sendButton) return Step.WAIT;
            pending = false;
            return Step.SEND;
        }
        if (reply ? wroteAnswer : wrotePrompt) return Step.WAIT;
        if (!composer || (reply && (!matchingCode || !wrotePrompt))) return Step.WAIT;
        if (existing != null && existing.length() != 0) return Step.DRAFT;
        window = windowId;
        if (reply) wroteAnswer = true;
        else wrotePrompt = true;
        pending = true;
        sendUntil = now + SEND_WAIT_MS;
        return Step.WRITE;
    }

    static boolean sendLabel(CharSequence label) {
        if (label == null || label.length() > 36) return false;
        String s = label.toString().trim();
        return "Send".equalsIgnoreCase(s) || "Send message".equalsIgnoreCase(s)
                || "Send prompt".equalsIgnoreCase(s) || "Отправить запрос".equalsIgnoreCase(s)
                || "Отправить".equalsIgnoreCase(s) || "Отправить сообщение".equalsIgnoreCase(s);
    }

    static boolean chatHint(CharSequence label) {
        if (label == null || label.length() > 60) return false;
        String s = label.toString().trim().toLowerCase(java.util.Locale.ROOT);
        return s.startsWith("ask chatgpt") || s.startsWith("message chatgpt")
                || s.startsWith("спросите chatgpt") || s.startsWith("сообщение chatgpt")
                || s.equals("спросите что-нибудь") || s.equals("ask anything");
    }

    static boolean chatControl(CharSequence label) {
        if (label == null || label.length() > 60) return false;
        switch (label.toString().trim().toLowerCase(java.util.Locale.ROOT)) {
            case "turn microphone on": case "turn microphone off": case "end voice conversation":
            case "включить микрофон": case "выключить микрофон": case "завершить голосовой разговор":
            case "start voice mode": case "начать голосовой режим": case "voice mode":
            case "голосовой режим": case "start voice conversation":
                return true;
            default: return false;
        }
    }

    boolean ownsComposer(int windowId) {
        return window == windowId && (openedRequest || pending);
    }

    void adoptDraft(int windowId, long now) {
        window = windowId;
        wrotePrompt = true;
        pending = true;
        sendUntil = now + SEND_WAIT_MS;
    }

    boolean pending() { return pending; }
    boolean started() { return wrotePrompt; }
}
