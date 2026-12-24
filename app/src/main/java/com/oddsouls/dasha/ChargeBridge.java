package com.oddsouls.dasha;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

final class ChargeBridge {
    static final Handler MAIN = new Handler(Looper.getMainLooper());
    static ChargeSession current;
    static String lastStatus = "";
    static ChargeTreeReader tree;

    static boolean unlocked(Context context) { return VoiceLaunchService.unlocked(context); }

    static void finishTest(Context context, String status) {
        finish(status, false);
    }

    static void finish(String status, boolean accepted) {
        ChargeSession session = current;
        if (session == null) return;
        MAIN.removeCallbacksAndMessages(session);
        lastStatus = status + "\n" + session.summary();
        if (!accepted && session.delivery != null)
            ErrorLog.write(VoiceLaunchService.connected(), "Передача в ChatGPT · " + status);
        if (session.delivery == null && session.kind != ChargeSession.Kind.BATTERY)
            CompanionFlow.status = status;
        current = null;
        tree = null;
        if (session.delivery != null) session.delivery.accept(accepted);
    }

    static void start(Context context, ChargeSession.Kind kind, String text) {
        VoiceLaunchService service = VoiceLaunchService.connected();
        if (current != null || CompanionFlow.active() || service == null || !unlocked(context)) {
            Toast.makeText(context, service == null ? "Включите Accessibility Даши."
                    : "Разблокируйте телефон и завершите предыдущее поручение.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!VoiceLaunchService.open(context, VoiceLaunchService.CHAT)) {
            lastStatus = "Не удалось открыть ChatGPT.";
            Toast.makeText(context, lastStatus, Toast.LENGTH_SHORT).show();
            return;
        }
        begin(service, new ChargeSession(SystemClock.elapsedRealtime(), kind, text), false);
    }

    static void voiceReply(VoiceLaunchService service, int window, String text,
                           java.util.function.Consumer<Boolean> delivery) {
        sendInVoice(service, window, text, delivery, false);
    }

    static void sendInVoice(VoiceLaunchService service, int window, String text,
                            java.util.function.Consumer<Boolean> delivery, boolean restoreDraft) {
        begin(service, new ChargeSession(SystemClock.elapsedRealtime(), ChargeSession.Kind.RELAY,
                text, window, delivery), restoreDraft);
    }

    private static void begin(VoiceLaunchService service, ChargeSession session, boolean restoreDraft) {
        current = session;
        tree = new ChargeTreeReader(service, session);
        if (restoreDraft) tree.resumeDraft();
        MAIN.postAtTime(() -> {
            if (current == session) finish("Не удалось передать сообщение. " + session.status, false);
        }, session, SystemClock.uptimeMillis() + Math.max(0, session.deadline - SystemClock.elapsedRealtime()));
        tree.changed();
    }
}
