package com.oddsouls.dasha;

import java.util.UUID;

/** Shared by the activity and service on the main thread in the same process. */
final class BatteryTestSession {
    enum Source { SELF, SHELL, CHATGPT, HIDDEN, DENIED }
    static final String EXTRA = "com.oddsouls.dasha.SELF_TEST";
    static final long WINDOW_MS = 180_000;
    private final String marker = UUID.randomUUID().toString();
    private long deadline;

    String selfMarker() {
        return marker;
    }

    void open(long now) {
        deadline = now + WINDOW_MS;
    }

    void close() {
        deadline = 0;
    }

    boolean active(long now) {
        return now < deadline;
    }

    Source classify(int api, String caller, String selfMarker, long now) {
        if (BuildConfig.APPLICATION_ID.equals(caller)) return Source.SELF;
        if ("com.android.shell".equals(caller)) return Source.SHELL;
        if (BatteryFunctionService.CHATGPT.equals(caller)) return Source.CHATGPT;
        // API 37 deliberately withholds caller identity, even for calls to ourselves.
        if (api < 37 || !"".equals(caller)) return Source.DENIED;
        if (marker.equals(selfMarker)) return Source.SELF;
        if (selfMarker != null || !active(now)) return Source.DENIED;
        return Source.HIDDEN;
    }
}
