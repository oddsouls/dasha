package com.oddsouls.dasha;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class MainActivity extends Activity {
    private static final String CHATGPT = "com.openai.chatgpt";
    private static final String ASSIST_PROXY = "com.openai.feature.assistant.impl.AssistantProxyActivity";
    private static final String VOICE_URL = "https://chatgpt.com/voice";
    private TextView status;
    private String launchDiagnostics = "";


    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ResidentService.start(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 48, 32, 24);
        root.setBackgroundColor(Color.WHITE);
        TextView heading = new TextView(this);
        heading.setText("Даша 0.1.8 — запуск MCP и голоса");
        heading.setTextSize(22);
        heading.setTextColor(Color.BLACK);
        root.addView(heading);
        status = new TextView(this);
        launchDiagnostics = describeIncomingIntent(getIntent());
        status.setText(launchDiagnostics + "\nВыбери способ. Запрос не подтверждает запуск голоса.");
        status.setTextSize(16);
        status.setTextColor(Color.DKGRAY);
        root.addView(status);
        add(root, "Скопировать диагностику запуска", v -> {
            ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            clipboard.setPrimaryClip(ClipData.newPlainText("Dasha launch diagnostics", status.getText()));
        });
        add(root, "Запустить MCP и голос", v -> startBoth());
        add(root, "0. Только голос (проверенный запуск)", v -> launchVoice());
        add(root, "1. Голос ChatGPT (ссылка в приложение)", v -> {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(VOICE_URL));
            i.setPackage(CHATGPT);
            launch(i, "VOICE_LINK");
        });
        add(root, "2. ChatGPT AssistantProxy (прямой вызов)", v -> {
            Intent i = new Intent(Intent.ACTION_ASSIST);
            i.setComponent(new ComponentName(CHATGPT, ASSIST_PROXY));
            launch(i, "ASSIST_PROXY");
        });
        add(root, "3. ChatGPT ASSIST (только пакет)", v -> {
            Intent i = new Intent(Intent.ACTION_ASSIST);
            i.setPackage(CHATGPT);
            launch(i, "ASSIST_PACKAGE");
        });
        add(root, "4. Открыть обычный ChatGPT", v -> {
            Intent i = getPackageManager().getLaunchIntentForPackage(CHATGPT);
            if (i == null) { status.setText("ChatGPT не найден через PackageManager."); return; }
            launch(i, "ChatGPT");
        });
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        if ("com.oddsouls.dasha.SHOW_MCP_RESULT".equals(getIntent().getAction())) appendLog(VoiceLaunchService.mcpLog());
        else if (state == null) root.post(this::startBoth);
    }

    private void appendLog(String line) {
        status.append("\n" + line);
    }

    private void startBoth() {
        if (VoiceLaunchService.mcpBusy()) return;
        status.setText(launchDiagnostics + "\nНачинаю запуск MCP и голоса.");
        if (!VoiceLaunchService.available()) {
            appendLog("ОШИБКА: включи Даша — запуск голоса в специальных возможностях.");
            startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));
            return;
        }
        if (VoiceLaunchService.voiceAlreadyActive()) { appendLog("Голосовой экран ChatGPT уже открыт."); moveTaskToBack(true); return; }
        Intent i = getPackageManager().getLaunchIntentForPackage("com.danielealbano.androidremotecontrolmcp");
        if (i == null) { appendLog("ОШИБКА: приложение MCP не найдено."); return; }
        VoiceLaunchService.armMcp();
        if (!launch(i, "MCP")) VoiceLaunchService.cancelMcp();
        appendLog(VoiceLaunchService.mcpLog());
    }

    @Override protected void onResume() {
        super.onResume();
        if (status != null && !VoiceLaunchService.mcpLog().isEmpty()) appendLog(VoiceLaunchService.mcpLog());
    }

    private void launchVoice() {
        if (!VoiceLaunchService.available()) {
            appendLog("Разреши Даша — запуск голоса в специальных возможностях.");
            startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));
            return;
        }
        VoiceLaunchService.cancelMcp();
        VoiceLaunchService.arm();
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(VOICE_URL));
        i.setPackage(CHATGPT);
        if (!launch(i, "VOICE_AUTO")) VoiceLaunchService.cancel();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        launchDiagnostics = describeIncomingIntent(intent);
        if (status == null) return;
        if ("com.oddsouls.dasha.SHOW_MCP_RESULT".equals(intent.getAction())) appendLog(VoiceLaunchService.mcpLog());
        else if (!VoiceLaunchService.mcpBusy()) startBoth();
    }

    private String describeIncomingIntent(Intent intent) {
        if (intent == null) return "Launch intent: null";
        // Do not record extras, voice queries, or other potentially private assistant data.
        String action = intent.getAction();
        String categories = intent.getCategories() == null ? "none" : intent.getCategories().toString();
        return "Launch action: " + (action == null ? "none" : action)
                + "\nCategories: " + categories
                + "\nData scheme: " + (intent.getData() == null ? "none" : intent.getData().getScheme());
    }

    private void add(LinearLayout root, String title, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(title);
        b.setAllCaps(false);
        b.setOnClickListener(listener);
        root.addView(b);
    }

    private boolean launch(Intent i, String name) {
        try {
            ResolveInfo resolved = getPackageManager().resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
            if (resolved == null || resolved.activityInfo == null) {
                appendLog(name + ": нет доступного обработчика.");
                return false;
            }
            ActivityInfo info = resolved.activityInfo;
            if (!info.exported || !info.enabled) {
                status.setText(name + ": компонент недоступен для сторонних приложений: " + info.name);
                return false;
            }
            i.setComponent(new ComponentName(info.packageName, info.name));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            status.setText(name + ": запрос отправлен в " + info.name +
                    ". Запуск голосового режима не подтверждён.");
            return true;
        } catch (Exception e) {
            status.setText(name + ": " + e.getClass().getSimpleName() + ": " + e.getMessage());
            return false;
        }
    }
}
