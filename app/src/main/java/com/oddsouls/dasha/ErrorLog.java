package com.oddsouls.dasha;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** Local diagnostics only. Callers pass fixed descriptions, never transcript, arguments or exception messages. */
final class ErrorLog {
    private static final String KEY = "errors";
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("dd.MM HH:mm:ss", Locale.ROOT);
    private static String last;
    private static long lastAt;

    private static SharedPreferences store(Context context) {
        return context.getSharedPreferences("dasha_diagnostics", Context.MODE_PRIVATE);
    }

    static synchronized void write(Context context, String message) {
        if (context == null || message == null || message.isEmpty()) return;
        long now = SystemClock.elapsedRealtime();
        if (message.equals(last) && now - lastAt < 30_000) return;
        String line = LocalDateTime.now().format(CLOCK) + " · v" + BuildConfig.VERSION_CODE + " · "
                + message.replace('\n', ' ').replace('\r', ' ').trim();
        try {
            SharedPreferences prefs = store(context);
            String records = LogHistory.prepend(prefs.getString(KEY, ""), line);
            prefs.edit().putString(KEY, records).apply();
            last = message;
            lastAt = now;
        } catch (RuntimeException unavailable) {
            android.util.Log.w("Dasha", "Cannot save diagnostic entry");
        }
    }

    static String read(Context context) {
        return store(context).getString(KEY, "");
    }

    static synchronized void clear(Context context) {
        store(context).edit().remove(KEY).apply();
        last = null;
    }
}
