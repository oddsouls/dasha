package com.oddsouls.dasha;

import android.app.Activity;
import android.Manifest;
import android.app.NotificationManager;
import android.app.role.RoleManager;
import android.provider.Settings;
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
    private TextView assistantStatus;
    private static final String LAST_ASSISTANT_ACTION = "lastAssistantAction";
    private static final String LAST_ASSISTANT_TIME = "lastAssistantTime";
    private android.widget.Switch nativeSwitch;
    private android.widget.RadioGroup priority;
    private android.widget.RadioButton accessibility;
    private android.widget.RadioButton shizuku;
    private String launchDiagnostics = "";
    private static final int REQUEST_NOTIFICATIONS = 17;
    private static final int REQUEST_ASSISTANT_ROLE = 18;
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
        heading.setText("Даша — управление");
        heading.setTextSize(22);
        heading.setTextColor(Color.BLACK);
        root.addView(heading);
        status = new TextView(this);
        launchDiagnostics = describeIncomingIntent(getIntent());
        recordAssistantInvocation(getIntent());
        status.setText("Запуск MCP и голоса выполняется автоматически.");
        status.setTextSize(16);
        status.setTextColor(Color.DKGRAY);
        root.addView(status);
        nativeSwitch = new android.widget.Switch(this);
        nativeSwitch.setText("Встроенный MCP");
        nativeSwitch.setChecked(NativeMcpController.enabled(this));
        nativeSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (NativeMcpController.enabled(this) == checked) return;
            boolean requested = checked ? ResidentService.startNativeMcp(this) : ResidentService.stopNativeMcp(this);
            if (!requested) appendLog("Не удалось отправить запрос фоновой службе.");
        });
        root.addView(nativeSwitch);
        LinearLayout settings = new LinearLayout(this);
        settings.setOrientation(LinearLayout.VERTICAL);
        settings.setVisibility(View.GONE);
        add(root, "Настройки", v -> {
            settings.setVisibility(settings.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
        });
        TextView priorityLabel = new TextView(this);
        priorityLabel.setText("Приоритет запуска MCP:");
        root.addView(priorityLabel);
        priority = new android.widget.RadioGroup(this);
        accessibility = new android.widget.RadioButton(this);
        accessibility.setText("Accessibility");
        shizuku = new android.widget.RadioButton(this);
        shizuku.setText("Shizuku");
        priority.addView(accessibility);
        priority.addView(shizuku);
        updateMode();
        priority.setOnCheckedChangeListener((group, checkedId) -> {
            boolean enabled = checkedId == accessibility.getId();
            if (enabled == ModeTile.usesAccessibility(this)) return;
            waitingForAccessibility = false;
            ModeTile.select(this, enabled);
        });
        root.addView(priority);
        if (Build.VERSION.SDK_INT >= 33) {
            add(settings, "Добавить плитку в шторку", v ->
                getSystemService(android.app.StatusBarManager.class).requestAddTileService(
                    new ComponentName(this, ModeTile.class), "Даша",
                    android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_dasha_notification),
                    getMainExecutor(), result -> {
                        if (result != android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED
                                && result != android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED)
                            appendLog("Плитку можно добавить вручную в настройках шторки.");
                    }));
        }
        add(settings, "Встроенный MCP: повторить запуск", v -> {
            if (!NativeMcpController.enabled(this)) {
                appendLog("Сначала включите MCP на главном экране.");
                return;
            }
            if (!ResidentService.ensureNativeMcp(this)) appendLog("Не удалось отправить запрос запуска.");
        });
        add(settings, "Встроенный MCP: состояние", v ->
                appendLog("Встроенный MCP: " + ResidentService.nativeMcpStatus()));
        add(settings, "Локальное сопряжение MCP", v -> showNativePairing());
        add(settings, "Открыть внешний MCP (резерв)", v -> {
            Intent mcp = getPackageManager().getLaunchIntentForPackage(VoiceLaunchService.MCP);
            if (mcp != null) startActivity(mcp);
            else appendLog("MCP не установлен.");
        });
        add(settings, "Назначить Дашу голосовым помощником (тест)", v -> requestAssistantRole());
        add(settings, "Открыть системные настройки помощника", v -> openAssistantSettings());
        assistantStatus = new TextView(this);
        assistantStatus.setTextColor(Color.DKGRAY);
        assistantStatus.setTextSize(14);
        settings.addView(assistantStatus);
        updateAssistantStatus();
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
        add(settings, "0. Только голос", v -> launchVoice());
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
        if (isMenuIntent(getIntent()) && ModeTile.usesAccessibility(this)) appendLog(VoiceLaunchService.mcpLog());
        root.post(this::prepareNotificationAndLaunch);
    }

    // The owner chooses the assistant in Android's own UI; never change the role silently.
    private void showNativePairing() {
        String token = ResidentService.nativePairingToken();
        if (token == null) {
            appendLog("Для сопряжения разблокируйте телефон и запустите встроенный MCP.");
            return;
        }
        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
                .setTitle("Локальное сопряжение")
                .setMessage("http://127.0.0.1:" + NativeMcpServer.PORT + "/mcp\nAuthorization: Bearer " + token)
                .setPositiveButton("Закрыть", null).create();
        if (dialog.getWindow() == null) return;
        dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
    }

    private void requestAssistantRole() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                RoleManager roleManager = getSystemService(RoleManager.class);
                if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_ASSISTANT)
                        && !roleManager.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
                    appendLog("Запрашиваю выбор системного помощника Android. Подтверди Дашу в системном окне.");
                    startActivityForResult(roleManager.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT),
                            REQUEST_ASSISTANT_ROLE);
                    return;
                }
            }
        } catch (RuntimeException e) {
            appendLog("Запрос роли недоступен: " + e.getClass().getSimpleName());
        }
        openAssistantSettings();
    }

    private void openAssistantSettings() {
        // Use Android's own selector; never change the role or launcher directly.
        try {
            appendLog("Открываю системные настройки помощника.");
            startActivity(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS));
        } catch (RuntimeException e) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
            } catch (RuntimeException fallback) {
                appendLog("Не удалось открыть настройки. Открой вручную: приложения по умолчанию → цифровой помощник.");
            }
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_ASSISTANT_ROLE) return;
        appendLog(resultCode == RESULT_OK
                ? "Android подтвердил выбор помощника. Проверяю активность голосовой службы."
                : "Назначение не подтверждено. Если окно не появилось, открой системные настройки помощника отдельной кнопкой.");
        updateAssistantStatus();
    }

    private void recordAssistantInvocation(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_ASSIST.equals(action) && !Intent.ACTION_VOICE_COMMAND.equals(action)) return;
        // Only record the action and receipt time; never inspect assistant extras or voice content.
        getPreferences(MODE_PRIVATE).edit()
                .putString(LAST_ASSISTANT_ACTION, action)
                .putLong(LAST_ASSISTANT_TIME, System.currentTimeMillis()).apply();
    }

    private void updateAssistantStatus() {
        if (assistantStatus == null) return;
        String role = "Статус назначения доступен в системных настройках.";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RoleManager manager = getSystemService(RoleManager.class);
            if (manager != null && manager.isRoleAvailable(RoleManager.ROLE_ASSISTANT))
                role = manager.isRoleHeld(RoleManager.ROLE_ASSISTANT)
                        ? "Даша — системный помощник." : "Даша не назначена системным помощником.";
        }
        String action = getPreferences(MODE_PRIVATE).getString(LAST_ASSISTANT_ACTION, null);
        long time = getPreferences(MODE_PRIVATE).getLong(LAST_ASSISTANT_TIME, 0);
        String event = action == null ? "Вызовы помощника пока не получены."
                : "Последний вызов: " + action + " — "
                + java.text.DateFormat.getDateTimeInstance().format(new java.util.Date(time));
        boolean active = DashaSystemVoiceService.active(this);
        String service = active ? "Голосовая служба Android: активна."
                : "Голосовая служба Android: не активна.";
        if (!getResources().getBoolean(R.bool.dasha_system_voice_service_enabled))
            service = "Голосовая служба: требуется Android 12 или новее.";
        String shortcuts;
        try {
            LauncherApps apps = getSystemService(LauncherApps.class);
            shortcuts = apps != null && apps.hasShortcutHostPermission()
                    ? "Доступ к ярлыкам: есть." : "Доступ к ярлыкам: нет.";
        } catch (RuntimeException e) {
            shortcuts = "Доступ к ярлыкам: проверка не удалась (" + e.getClass().getSimpleName() + ").";
        }
        assistantStatus.setText(role + "\n" + service + "\n" + shortcuts + "\n"
                + event + "\n" + DashaSystemVoiceService.lastSession(this));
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

    void appendLog(String line) {
        status.append("\n" + line);
    }

    private void updateMode() {
        priority.check(ModeTile.usesAccessibility(this) ? accessibility.getId() : shizuku.getId());
    }

    boolean requestVoice() {
        Intent assist = new Intent(Intent.ACTION_ASSIST).setPackage(CHATGPT);
        if (launch(assist, "ChatGPT Assistant")) return true;
        Intent assistant = new Intent().setComponent(new ComponentName(CHATGPT,
                "com.openai.voice.assistant.AssistantActivity"));
        if (launch(assistant, "AssistantActivity")) return true;
        Intent proxy = new Intent(Intent.ACTION_ASSIST).setComponent(new ComponentName(CHATGPT, ASSIST_PROXY));
        if (launch(proxy, "AssistantProxy")) return true;
        return launch(new Intent(Intent.ACTION_VIEW, Uri.parse(VOICE_URL)).setPackage(CHATGPT), "Voice");
    }

    private void startBoth() {
        if (VoiceLaunchService.busy()) return;
        status.setText(launchDiagnostics + "\nСначала запускаю голос ChatGPT, затем MCP.");
        if (!ModeTile.usesAccessibility(this)) {
            boolean requested = requestVoice();
            ResidentService.report(requested ? "Запрос голосового режима отправлен; голос не подтверждён." : "Запустить голос не удалось.");
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
                if (!ResidentService.ensureNativeMcp(this)) appendLog("Не удалось запустить встроенный MCP.");
            }, 800);
            return;
        }
        if (!VoiceLaunchService.available()) {
            ResidentService.report("Включи службу Даши в специальных возможностях или смени режим.");
            appendLog("Включи службу Даши в специальных возможностях.");
            waitingForAccessibility = true;
            startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));
            return;
        }
        waitingForAccessibility = false;
        VoiceLaunchService.arm(true);
        Intent voice = new Intent(Intent.ACTION_VIEW, Uri.parse(VOICE_URL)).setPackage(CHATGPT);
        if (!launch(voice, "VOICE_FIRST") && !requestVoice()) VoiceLaunchService.voiceUnavailable();
    }

    @Override protected void onResume() {
        super.onResume();
        updateMode();
        if (nativeSwitch != null) nativeSwitch.setChecked(NativeMcpController.enabled(this));
        updateAssistantStatus();
        if (!ModeTile.usesAccessibility(this)) waitingForAccessibility = false;
        if (waitingForAccessibility && VoiceLaunchService.available()) {
            waitingForAccessibility = false;
            startBoth();
        }
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && priority != null) { updateMode(); updateAssistantStatus(); }
    }

    private void launchVoice() {
        if (!ModeTile.usesAccessibility(this)) { requestVoice(); return; }
        if (!VoiceLaunchService.available()) {
            appendLog("Разреши Даша — запуск голоса в специальных возможностях.");
            startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS));
            return;
        }
        VoiceLaunchService.cancelMcp();
        VoiceLaunchService.arm(false);
        Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(VOICE_URL));
        i.setPackage(CHATGPT);
        if (!launch(i, "VOICE_AUTO")) VoiceLaunchService.cancel();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        launchDiagnostics = describeIncomingIntent(intent);
        recordAssistantInvocation(intent);
        updateAssistantStatus();
        if (status == null) return;
        if (isMenuIntent(intent)) {
            waitingForAccessibility = false;
            updateMode();
            if (ModeTile.usesAccessibility(this)) appendLog(VoiceLaunchService.mcpLog());
        }
        else if (!notificationRequestPending) {
            autoStartPending = true;
            finishPreparation();
        }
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
