package com.oddsouls.dasha;

import android.app.Activity;
import android.os.Bundle;
import android.os.SystemClock;
import android.widget.Button;
import android.widget.TextView;

/** Launcher shortcut and progress for the known battery round trip. */
public final class ChargeActivity extends Activity {
    private TextView status;
    private Button start;
    private final Runnable tick = this::refresh;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        Panel panel = new Panel(this, "Заряд в чате");
        panel.text("Даша откроет ChatGPT, отправит инструкцию, проверит цветной код и вернёт процент заряда. Говорит только ChatGPT.");
        status = panel.text("");
        panel.addView(new AccessibilityControl(this, null));
        start = panel.button("", () -> {
            if (ChargeBridge.current == null) ChargeBridge.start(this, ChargeSession.Kind.BATTERY, null);
            else ChargeBridge.finishTest(this, "Остановлено.");
            refresh();
        });
    }

    @Override protected void onResume() { super.onResume(); refresh(); }
    @Override protected void onPause() { status.removeCallbacks(tick); super.onPause(); }

    private void refresh() {
        status.removeCallbacks(tick);
        ChargeSession session = ChargeBridge.current;
        String text = session == null ? ChargeBridge.lastStatus : session.status + "\n" + session.summary()
                + "\nОсталось " + Math.max(0, (session.deadline - SystemClock.elapsedRealtime()) / 1000) + " с";
        status.setText(text);
        start.setText(session == null ? "Запросить заряд в ChatGPT" : "Остановить поручение");
        status.postDelayed(tick, 750);
    }
}
