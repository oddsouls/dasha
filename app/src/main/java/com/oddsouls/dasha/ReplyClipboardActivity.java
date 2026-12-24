package com.oddsouls.dasha;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import java.util.function.Consumer;

/** Android only exposes clipboard text while this app has input focus. No clipboard history. */
public final class ReplyClipboardActivity extends Activity {
    private static Pending current;
    private static final class Pending {
        final long since, deadline = SystemClock.elapsedRealtime() + 2600;
        final boolean telegram;
        final String visible;
        final Consumer<String> callback;
        Pending(long since, boolean telegram, String visible, Consumer<String> callback) {
            this.since = since;
            this.telegram = telegram;
            this.visible = visible;
            this.callback = callback;
        }
    }

    static void read(VoiceLaunchService service, long since, boolean telegram,
                     String visible, Consumer<String> callback) {
        current = new Pending(since, telegram, visible, callback);
        service.startActivity(new Intent(service, ReplyClipboardActivity.class)
                .putExtra("request", since)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    }

    static void cancel() { current = null; }
    private Pending request;
    private final Runnable check = this::readOnce;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        request = current;
        if (request == null || request.since != getIntent().getLongExtra("request", -1)) {
            finish();
            return;
        }
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        getWindow().setLayout(1, 1);
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        ChargeBridge.MAIN.post(check);
    }

    private void readOnce() {
        if (request != current || !ResidentService.automatic() || !VoiceLaunchService.unlocked(this)) {
            finish();
            return;
        }
        String text = null;
        if (hasWindowFocus()) {
            try {
                ClipData clip = getSystemService(ClipboardManager.class).getPrimaryClip();
                if (clip != null && clip.getItemCount() == 1
                        && clip.getDescription().getTimestamp() >= request.since) {
                    String value = WindowUi.text(clip.getItemAt(0).getText());
                    if (ReplyTracker.sameReply(request.visible, value, request.telegram)) text = value;
                }
            } catch (RuntimeException denied) { /* Stop at deadline. */ }
        }
        if (text == null && SystemClock.elapsedRealtime() < request.deadline) {
            ChargeBridge.MAIN.postDelayed(check, 80);
            return;
        }
        current = null;
        finish();
        request.callback.accept(text);
    }

    @Override protected void onDestroy() {
        ChargeBridge.MAIN.removeCallbacks(check);
        super.onDestroy();
    }
}
