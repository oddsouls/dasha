package com.oddsouls.dasha;

import android.app.Activity;
import android.Manifest;
import android.app.NotificationManager;
import android.os.Build;
import android.content.pm.LauncherApps;
import android.content.pm.ShortcutInfo;
import android.os.Process;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
    private static final int REQUEST_NOTIFICATIONS = 17;
    private boolean autoStartPending;
    private boolean waitingForAccessibility;
    private boolean notificationRequestPending;


    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 48, 32, 24);
        root.setBackgroundColor(Color.WHITE);
        TextView heading = new TextView(this);
        heading.setText("Панда — управление");
        heading.setTextSize(22);
        heading.setTextColor(Color.BLACK);
        root.addView(heading);
        status = new TextView(this);
        launchDiagnostics = describeIncomingIntent(getIntent());
        status.setText("Запуск MCP и голоса выполняется автоматически.");
        status.setTextSize(16);
        status.setTextColor(Color.DKGRAY);
        root.addView(status);
        LinearLayout settings = new LinearLayout(this);
        settings.setOrientation(LinearLayout.VERTICAL);
        settings.setVisibility(View.GONE);
        add(root, "Настройки", v -> {
            settings.setVisibility(settings.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
        });
        TextView priorityLabel = new TextView(this);
        priorityLabel.setText("Приоритет запуска MCP:");
        root.addView(priorityLabel);
        android.widget.RadioGroup priority = new android.widget.RadioGroup(this);
        android.widget.RadioButton accessibility = new android.widget.RadioButton(this);
        accessibility.setText("Accessibility");
        android.widget.RadioButton shizuku = new android.widget.RadioButton(this);
        shizuku.setText("Shizuku");
        priority.addView(accessibility);
        priority.addView(shizuku);
        boolean preferShizuku = getPreferences(MODE_PRIVATE).getBoolean("preferShizuku", false);
        (preferShizuku ? shizuku : accessibility).setChecked(true);
        priority.setOnCheckedChangeListener((group, checkedId) ->
            getPreferences(MODE_PRIVATE).edit().putBoolean("preferShizuku", shizuku.isChecked()).apply());
        root.addView(priority);
        final int[] pocketDurations = {0, 15, 30, 60, 120, 240};
        final String[] pocketLabels = {"Бессрочно", "15 минут", "30 минут", "1 час", "2 часа", "4 часа"};
        TextView pocketLabel = new TextView(this);
        pocketLabel.setText("Продолжительность карманного режима:");
        root.addView(pocketLabel);
        android.widget.Spinner pocketDuration = new android.widget.Spinner(this);
        android.widget.ArrayAdapter<String> pocketAdapter = new android.widget.ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, pocketLabels);
        pocketAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        pocketDuration.setAdapter(pocketAdapter);
        int savedDuration = getPreferences(MODE_PRIVATE).getInt("pocketDurationIndex", 0);
        pocketDuration.setSelection(savedDuration >= 0 && savedDuration < pocketDurations.length ? savedDuration : 0);
        root.addView(pocketDuration);
        add(root, "Включить карманный режим", v -> {
            if (!ResidentService.supportsPocket(this)) {
                appendLog("Датчик приближения не поддерживает отключение дисплея.");
                return;
            }
            if (getSystemService(android.app.KeyguardManager.class).isKeyguardLocked()) {
                appendLog("Сначала разблокируй телефон обычным способом.");
                return;
            }
            int index = pocketDuration.getSelectedItemPosition();
            if (index < 0 || index >= pocketDurations.length) index = 0;
            int minutes = pocketDurations[index];
            getPreferences(MODE_PRIVATE).edit().putInt("pocketDurationIndex", index).apply();
            if (ResidentService.startPocket(this, minutes)) {
                appendLog("Запрос карманного режима отправлен. Закрой датчик приближения, чтобы погасить дисплей; открой, чтобы вернуть изображение. Кнопка питания или системный переход в сон завершает режим; обычная защита Android сохраняется. Проверяем MCP и Жанну отдельно. " + (minutes == 0 ? "Бессрочно, пока не отключишь. Расход батареи повышен." : "Автоотключение через " + minutes + " мин."));
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() ->
                    appendLog(ResidentService.isPocketActive() ? "Карманный режим включён." : "Карманный режим не активирован."), 500);
            } else appendLog("Не удалось запустить карманный режим.");
        });
        add(root, "Выключить карманный режим", v -> {
            if (ResidentService.stopPocket(this)) appendLog("Запрос отключения отправлен.");
            else appendLog("Не удалось отправить запрос отключения.");
        });
        add(settings, "Открыть Жанну (Gemini)", v -> {
            Intent i = getPackageManager().getLaunchIntentForPackage("com.google.android.apps.bard");
            if (i == null) { appendLog("Приложение Gemini не найдено."); return; }
            launch(i, "GEMINI");
        });
        add(settings, "7. Ярлык Voice (LauncherApps, эксперимент)", v -> launchVoiceShortcut());
        add(settings, "0. Только голос (проверенный запуск)", v -> launchVoice());
        add(settings, "1. Голос ChatGPT (ссылка в приложение)", v -> {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(VOICE_URL));
            i.setPackage(CHATGPT);
            launch(i, "VOICE_LINK");
        });
        add(settings, "2. ChatGPT AssistantProxy (прямой вызов)", v -> {
            Intent i = new Intent(Intent.ACTION_ASSIST);
            i.setComponent(new ComponentName(CHATGPT, ASSIST_PROXY));
            launch(i, "ASSIST_PROXY");
        });
        add(settings, "3. ChatGPT ASSIST (только пакет)", v -> {
            Intent i = new Intent(Intent.ACTION_ASSIST);
            i.setPackage(CHATGPT);
            launch(i, "ASSIST_PACKAGE");
        });
        add(settings, "4. Открыть обычный ChatGPT", v -> {
            Intent i = getPackageManager().getLaunchIntentForPackage(CHATGPT);
            if (i == null) { status.setText("ChatGPT не найден через PackageManager."); return; }
            launch(i, "ChatGPT");
        });
        add(settings, "Запустить MCP и голос", v -> startBoth());
        add(settings, "Скопировать диагностику запуска", v -> {
            ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            clipboard.setPrimaryClip(ClipData.newPlainText("Dasha launch diagnostics", status.getText()));
        });
        add(settings, "Запустить MCP и голос", v -> startBoth());
        root.addView(settings);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
        autoStartPending = state == null && !isMenuIntent(getIntent());
        if (state != null) {
            autoStartPending = state.getBoolean("autoStartPending");
            waitingForAccessibility = state.getBoolean("waitingForAccessibility");
            notificationRequestPending = state.getBoolean("notificationRequestPending");
        }
        if (isMenuIntent(getIntent())) appendLog(VoiceLaunchService.mcpLog());
        root.post(this::prepareNotificationAndLaunch);
    }

    private boolean isMenuIntent(Intent intent) {
        if (intent == null) return false;
        String action = intent.getAction();
        return "com.oddsouls.dasha.SHOW_MENU".equals(action)
                || "com.oddsouls.dasha.SHOW_MCP_RESULT".equals(action);
    }

    private void prepareNotificationAndLaunch() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                && !notificationRequestPending
                && !getPreferences(MODE_PRIVATE).getBoolean("notificationAsked", false)) {
            notificationRequestPending = true;
            getPreferences(MODE_PRIVATE).edit().putBoolean("notificationAsked", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
            return;
        }
        if (!notificationRequestPending) finishPreparation();
    }

    private void finishPreparation() {
        if (!ResidentService.start(this)) appendLog("Не удалось запустить фоновую службу Даши.");
        if (!getSystemService(NotificationManager.class).areNotificationsEnabled()) {
            appendLog("Уведомления Даши отключены. Разрешите их в настройках для значка в трее.");
        }
        if (autoStartPending) {
            autoStartPending = false;
            startBoth();
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQUEST_NOTIFICATIONS) {
            notificationRequestPending = false;
            finishPreparation();
        }
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBoolean("autoStartPending", autoStartPending);
        outState.putBoolean("waitingForAccessibility", waitingForAccessibility);
        outState.putBoolean("notificationRequestPending", notificationRequestPending);
    }

    private void launchVoiceShortcut() {
        try {
            LauncherApps launcher = getSystemService(LauncherApps.class);
            if (launcher == null || !launcher.hasShortcutHostPermission()) {
                appendLog("7: Android не дал Даше доступ к ярлыкам. Нужна активная роль лаунчера или голосовой службы; роль автоматически не меняю.");
                return;
            }
            LauncherApps.ShortcutQuery query = new LauncherApps.ShortcutQuery();
            query.setPackage(CHATGPT);
            query.setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
                    | LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC | LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED);
            List<ShortcutInfo> shortcuts = launcher.getShortcuts(query, Process.myUserHandle());
            List<ShortcutInfo> matches = new ArrayList<>();
            if (shortcuts != null) for (ShortcutInfo shortcut : shortcuts) {
                String label = String.valueOf(shortcut.getShortLabel()) + " " + String.valueOf(shortcut.getLongLabel());
                appendLog("7: " + shortcut.getId() + " — " + label);
                String lower = label.toLowerCase(Locale.ROOT);
                if (shortcut.isEnabled() && (lower.contains("voice") || lower.contains("голос"))) matches.add(shortcut);
            }
            if (matches.size() != 1) {
                appendLog("7: найдено голосовых ярлыков: " + matches.size() + ". Не запускаю неоднозначный ярлык.");
                return;
            }
            launcher.startShortcut(matches.get(0), null, null);
            appendLog("7: запрос запуска ярлыка отправлен; голос нужно проверить.");
        } catch (Exception e) {
            appendLog("7: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    private void appendLog(String line) {
        status.append("\n" + line);
    }

    private void startBoth() {
        if (VoiceLaunchService.mcpBusy()) return;
        status.setText(launchDiagnostics + "\nСначала запускаю голос ChatGPT, затем MCP.");
        if (!VoiceLaunchService.available()) {
            appendLog("ОШИБКА: включи Даша — запуск голоса в специальных возможностях.");
            waitingForAccessibility = true;
            startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));
            return;
        }
        Intent mcp = getPackageManager().getLaunchIntentForPackage("com.danielealbano.androidremotecontrolmcp");
        if (mcp == null) { appendLog("ОШИБКА: приложение MCP не найдено."); return; }
        if (!VoiceLaunchService.voiceAlreadyActive()) {
            VoiceLaunchService.arm();
            Intent voice = new Intent(Intent.ACTION_VIEW, Uri.parse(VOICE_URL));
            voice.setPackage(CHATGPT);
            if (!launch(voice, "VOICE_FIRST")) {
                VoiceLaunchService.cancel();
                appendLog("ОШИБКА: запрос запуска ChatGPT не отправлен.");
                return;
            }
        } else appendLog("Голосовой режим уже открыт.");
        // Dispatch MCP after the ChatGPT launch request, without waiting for voice startup.
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            if (!VoiceLaunchService.available()) return;
            VoiceLaunchService.armMcp();
            if (!launch(mcp, "MCP_SECOND")) {
                VoiceLaunchService.cancelMcp();
                appendLog("ОШИБКА: MCP не открылся.");
            }
        }, 1200);
    }

    @Override protected void onResume() {
        super.onResume();
        if (status != null && !VoiceLaunchService.mcpLog().isEmpty()) appendLog(VoiceLaunchService.mcpLog());
        if (waitingForAccessibility && VoiceLaunchService.available()) {
            waitingForAccessibility = false;
            startBoth();
        }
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
        if (isMenuIntent(intent)) appendLog(VoiceLaunchService.mcpLog());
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
