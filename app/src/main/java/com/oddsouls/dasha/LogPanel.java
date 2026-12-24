package com.oddsouls.dasha;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Color;
import android.view.MotionEvent;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

final class LogPanel {
    private final Activity host;
    private final Button copy, clear;
    private final TextView entries;
    private String previous;

    LogPanel(Activity host, Panel panel) {
        this.host = host;
        panel.text("Журнал ошибок").setTextSize(19);
        LinearLayout row = new LinearLayout(host);
        row.setOrientation(LinearLayout.HORIZONTAL);
        panel.addView(row);
        copy = button(row, "Копировать", this::copyLog);
        clear = button(row, "Очистить", () -> {
            ErrorLog.clear(host);
            refresh();
        });

        ScrollView scroll = new ScrollView(host) {
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN
                        && (canScrollVertically(1) || canScrollVertically(-1)))
                    getParent().requestDisallowInterceptTouchEvent(true);
                return super.dispatchTouchEvent(event);
            }
        };
        scroll.setVerticalScrollBarEnabled(true);
        scroll.setBackgroundColor(Color.rgb(240, 244, 247));
        entries = new TextView(host);
        entries.setTextColor(Color.rgb(26, 47, 67));
        entries.setTextSize(14);
        int padding = Math.round(10 * host.getResources().getDisplayMetrics().density);
        entries.setPadding(padding, padding, padding, padding);
        scroll.addView(entries);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, padding * 26));
    }

    private Button button(LinearLayout parent, String label, Runnable action) {
        Button button = new Button(host);
        button.setAllCaps(false);
        button.setText(label);
        button.setOnClickListener(v -> action.run());
        parent.addView(button, new LinearLayout.LayoutParams(0, -2, 1));
        return button;
    }

    private void copyLog() {
        try {
            String log = ErrorLog.read(host);
            if (log.isEmpty()) return;
            host.getSystemService(ClipboardManager.class).setPrimaryClip(
                    ClipData.newPlainText("Журнал ошибок Даши", log));
            if (android.os.Build.VERSION.SDK_INT < 33)
                Toast.makeText(host, "Журнал скопирован.", Toast.LENGTH_SHORT).show();
        } catch (RuntimeException denied) {
            ErrorLog.write(host, "Android не разрешил скопировать журнал.");
            Toast.makeText(host, "Не удалось скопировать журнал.", Toast.LENGTH_SHORT).show();
        }
    }

    void refresh() {
        String log = ErrorLog.read(host);
        if (log.equals(previous)) return;
        previous = log;
        entries.setText(log.isEmpty() ? "Ошибок пока нет." : log);
        copy.setEnabled(!log.isEmpty());
        clear.setEnabled(!log.isEmpty());
    }
}
