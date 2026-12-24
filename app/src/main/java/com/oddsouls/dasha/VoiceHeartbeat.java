package com.oddsouls.dasha;

import java.util.Set;

/** One silent check in one active voice window. All timestamps are monotonic milliseconds. */
final class VoiceHeartbeat {
    static final long INTERVAL = 60_000;
    static final long TIMEOUT = 20_000;
    static final String QUESTION = "Тихая проверка связи Даши. Ничего не произноси вслух. "
            + "Оставь только письменный ответ одним словом «Здесь».";
    enum Step { NONE, SEND, WAIT, RESTART }

    private int window = -1;
    private long due, deadline;
    private boolean sending;
    private long generation;

    void reset() {
        window = -1;
        deadline = 0;
        sending = false;
        generation++;
    }

    /** Only an assistant row below the new user bubble counts. Old answers and quoted prompts do not. */
    static final class Transcript {
        private int requestY = Integer.MIN_VALUE, answerY = Integer.MIN_VALUE;
        private int userY = Integer.MIN_VALUE;
        private final Set<Integer> oldRequests;

        Transcript(Set<Integer> oldRequests) {
            this.oldRequests = oldRequests;
        }

        void observe(String value, int left, int top, int identity) {
            if (value.isEmpty()) return;
            if (left >= 18) {
                if (QUESTION.equals(value)) {
                    if (!oldRequests.contains(identity)) requestY = Math.max(requestY, top);
                } else userY = Math.max(userY, top);
                return;
            }
            if (!QUESTION.equals(value) && value.codePoints().anyMatch(Character::isLetterOrDigit))
                answerY = Math.max(answerY, top);
        }

        boolean answered() { return requestY > Integer.MIN_VALUE && answerY > requestY; }
        boolean interrupted() { return requestY > Integer.MIN_VALUE && userY > requestY; }
    }

    Step check(int chat, long now, boolean busy, Transcript transcript) {
        if (window != chat) {
            reset();
            window = chat;
            due = now + INTERVAL;
        }
        if (sending) return Step.WAIT;
        if (deadline != 0) {
            if (transcript.answered() || transcript.interrupted()) {
                deadline = 0;
                if (transcript.interrupted()) due = now + INTERVAL;
                return Step.NONE;
            }
            if (busy || now < deadline) return Step.WAIT;
            // Rate-limit a failed recovery even if the foreground app rejects the End action.
            deadline = 0;
            due = now + INTERVAL;
            return Step.RESTART;
        }
        if (busy || now < due) return Step.NONE;
        due = now + INTERVAL;
        sending = true;
        generation++;
        return Step.SEND;
    }

    boolean waiting() { return deadline != 0; }
    long token() { return generation; }

    void submitted(long token, long now, boolean sent) {
        if (generation != token || !sending) return;
        sending = false;
        if (sent) deadline = now + TIMEOUT;
    }
}
