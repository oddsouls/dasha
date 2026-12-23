package com.oddsouls.dasha;

import android.app.KeyguardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.RemoteException;
import android.service.voice.VoiceInteractionService;
import android.service.voice.VoiceInteractionSession;
import android.service.voice.VoiceInteractionSessionService;
import android.speech.RecognitionService;
import android.speech.SpeechRecognizer;

/**
 * User-selected system assistant on Android 12+. It forwards an actual system
 * assistant invocation to the existing voice-first launcher. It does not record
 * audio, accept assist data, unlock the device, or change the assistant role.
 */
public final class DashaSystemVoiceService extends VoiceInteractionService {
    private static final String DIAGNOSTICS = "system_voice_diagnostics";

    static boolean active(Context context) {
        try {
            return VoiceInteractionService.isActiveService(context,
                    new ComponentName(context, DashaSystemVoiceService.class));
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static void record(Context context, String result) {
        context.getSharedPreferences(DIAGNOSTICS, Context.MODE_PRIVATE).edit()
                .putString("lastSessionResult", result)
                .putLong("lastSessionTime", System.currentTimeMillis()).apply();
    }

    static String lastSession(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(DIAGNOSTICS, Context.MODE_PRIVATE);
        long time = prefs.getLong("lastSessionTime", 0);
        if (time == 0) return "Системных голосовых сессий пока не было.";
        return "Последняя голосовая сессия: "
                + prefs.getString("lastSessionResult", "") + " — "
                + java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(time));
    }

    @Override public void onReady() {
        super.onReady();
        // Dasha only needs an invocation signal, never foreground app data.
        setDisabledShowContext(VoiceInteractionSession.SHOW_WITH_ASSIST
                | VoiceInteractionSession.SHOW_WITH_SCREENSHOT);
    }

    public static final class SessionService extends VoiceInteractionSessionService {
        @Override public VoiceInteractionSession onNewSession(Bundle args) {
            return new DashaSession(this);
        }
    }

    private static final class DashaSession extends VoiceInteractionSession {
        private final Context context;
        private boolean handled;

        DashaSession(Context context) {
            super(context);
            this.context = context;
        }

        @Override public void onPrepareShow(Bundle args, int flags) {
            super.onPrepareShow(args, flags);
            setUiEnabled(false);
        }

        @Override public void onShow(Bundle args, int flags) {
            super.onShow(args, flags);
            if (handled) return;
            handled = true;
            if (!active(context)) {
                record(context, "служба не активна; запуск отменён");
                hide();
                return;
            }
            KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
            if (keyguard == null || keyguard.isKeyguardLocked()) {
                record(context, "телефон заблокирован; запуск отменён");
                hide();
                return;
            }
            // Only our explicit activity is launched; do not forward system extras.
            Intent launch = new Intent(context, MainActivity.class)
                    .setAction(Intent.ACTION_ASSIST)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            try {
                context.startActivity(launch);
                record(context, "системный вызов получен; запуск Даши запрошен");
            } catch (RuntimeException e) {
                record(context, "запуск Даши не удался: " + e.getClass().getSimpleName());
            } finally {
                hide();
            }
        }

        @Override public void onHide() {
            super.onHide();
            handled = false;
        }
    }

    /**
     * Android requires a recognitionService name in the assistant metadata
     * even on Android 12+, where it no longer selects a global recognizer from
     * this attribute. This private, non-discoverable component explicitly
     * rejects speech recognition; ChatGPT handles its own audio.
     */
    public static final class RecognitionPlaceholder extends RecognitionService {
        @Override protected void onStartListening(Intent intent, Callback callback) {
            try {
                callback.error(SpeechRecognizer.ERROR_CLIENT);
            } catch (RemoteException ignored) {
                // Caller disconnected.
            }
        }

        @Override protected void onStopListening(Callback callback) {
            // No audio session was started.
        }

        @Override protected void onCancel(Callback callback) {
            // No audio session was started.
        }
    }
}
