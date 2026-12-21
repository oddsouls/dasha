package com.oddsouls.dasha;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.graphics.Color;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class MainActivity extends Activity {
    private TextView status;
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 48, 32, 24);
        root.setBackgroundColor(Color.WHITE);
        TextView heading = new TextView(this);
        heading.setText("Даша 0.1.3 — диагностика");
        heading.setTextSize(22);
        heading.setTextColor(Color.BLACK);
        root.addView(heading);
        status = new TextView(this);
        status.setText("Приложение запустилось. Выбери проверку.");
        status.setTextSize(16);
        status.setTextColor(Color.DKGRAY);
        root.addView(status);
        add(root, "1. Открыть обычный ChatGPT", new View.OnClickListener() {
            public void onClick(View v) {
                Intent i = getPackageManager().getLaunchIntentForPackage("com.openai.chatgpt");
                if (i == null) { status.setText("ChatGPT не найден через PackageManager."); return; }
                launch(i, "ChatGPT");
            }
        });
        add(root, "2. Системный ассистент", new View.OnClickListener() {
            public void onClick(View v) { launch(new Intent(Intent.ACTION_ASSIST), "ACTION_ASSIST"); }
        });
        add(root, "3. Голосовая команда", new View.OnClickListener() {
            public void onClick(View v) { launch(new Intent(Intent.ACTION_VOICE_COMMAND), "ACTION_VOICE_COMMAND"); }
        });
        add(root, "4. Голос через веб-ссылку", new View.OnClickListener() {
            public void onClick(View v) { launch(new Intent(Intent.ACTION_VIEW, Uri.parse("https://chatgpt.com/voice")), "WEB"); }
        });
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }
    private void add(LinearLayout root, String title, View.OnClickListener listener) {
        Button b = new Button(this); b.setText(title); b.setAllCaps(false);
        b.setOnClickListener(listener); root.addView(b);
    }
    private void launch(Intent i, String name) {
        try {
            startActivity(i);
            status.setText(name + ": Android принял запрос запуска. Проверь открывшийся экран.");
        } catch (Exception e) {
            status.setText(name + ": " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }
}
