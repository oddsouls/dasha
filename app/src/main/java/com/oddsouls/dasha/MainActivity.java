package com.oddsouls.dasha;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.Intent;
import android.content.pm.LauncherApps;
import android.provider.Settings;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;

public final class MainActivity extends Activity {
    static final String MENU = "com.oddsouls.dasha.SHOW_MENU";
    private static final String LAST_ASSISTANT_ACTION = "lastAssistantAction";
    private static final String LAST_ASSISTANT_TIME = "lastAssistantTime";
    private static final int REQUEST_ASSISTANT_ROLE = 18;
    private TextView status, info;
    private android.widget.EditText personality;
    private static final String MODE_CHOSEN = "modeChosen";
    private static boolean choosing;
    static boolean choosing() { return choosing; }

    private Button toggle;
    private ControlCards cards;
    private boolean settingsOpened;
    private LogPanel log;
    private boolean launch, delegate, permission, resumed;
    private final Runnable tick = this::refresh;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (state == null) recordAssistantInvocation(getIntent());
        Panel panel = new Panel(this, "Управление телефоном", getString(R.string.app_version, BuildConfig.VERSION_CODE));
        cards = new ControlCards(this, panel, this::chooseDasha, this::chooseUser);
        info = panel.text("");
        panel.addView(new AccessibilityControl(this, null));
        addPersonality(panel, state);
        addCommandWord(panel);
        status = panel.text("");
        toggle = panel.button("", () -> {
            if (ResidentService.running()) {
                launch = delegate = false;
                rememberChoice();
                ResidentService.stop(this);
            } else {
                launch = true;
                startMonitoring();
            }
            refresh();
        });
        panel.text("Даша читает ваши фразы в расшифровке. Скажите «Спроси у Жанны про новости». В Gemini уйдёт дословно «про новости». «Дима» означает DeepSeek. Скажите «Спроси у Димы про новости», «Отправь Диме файл Маяк.pdf» или «Отправь Диме скриншот калькулятора». Файлы выбираются по полному имени в Загрузках. «Телега» означает Telegram. Без названия чата текст отправится в «Избранное». Перед вводом в Telegram и Gemini Даша заменяет черновик.");
        panel.text("В ручном режиме Даша читает команды, пока на экране открыт голосовой ChatGPT. Если выйти из чата, Даша не будет запускать его сама. Если одновременно темно и датчик приближения закрыт, Даша гасит или затемняет экран, поддерживает голосовой ChatGPT и выполняет команды. Достаньте телефон, чтобы вернуть управление. Голосовой разговор останется открытым. Пока работает контроль, Даша удерживает телефон от сна. Кнопка питания останавливает контроль.");
        panel.button("Доступ к уведомлениям Telegram", this::showTelegramNotificationSettings);
        panel.button("Системный помощник", this::showAssistantSettings);
        panel.button("Предложения инструментов", () -> startActivity(new Intent(this, ToolSuggestionsActivity.class)));
        log = new LogPanel(this, panel);
        launch = state == null ? !MENU.equals(getIntent().getAction()) : state.getBoolean("launch");
        delegate = state == null ? firstLaunch(launch) : state.getBoolean("delegate");
        settingsOpened = state != null && state.getBoolean("settingsOpened");
        permission = state != null && state.getBoolean("permission");
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        settingsOpened = false;
        recordAssistantInvocation(intent);
        launch = !MENU.equals(intent.getAction());
        delegate = firstLaunch(launch);
        if (resumed) refresh();
    }

    private boolean firstLaunch(boolean fromLauncher) {
        return VoiceControl.initialDelegate(fromLauncher, getPreferences(MODE_PRIVATE).getBoolean(MODE_CHOSEN, false));
    }

    private void rememberChoice() {
        getPreferences(MODE_PRIVATE).edit().putBoolean(MODE_CHOSEN, true).apply();
    }

    private void chooseDasha() {
        settingsOpened = false;
        launch = delegate = true;
        refresh();
    }

    private void chooseUser() {
        delegate = false;
        rememberChoice();
        ResidentService.takeBack();
        launch = !ResidentService.running();
        refresh();
    }

    private void showTelegramNotificationSettings() {
        try {
            startActivity(TelegramNotifications.settings(this));
        } catch (android.content.ActivityNotFoundException missing) {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        }
    }

    private void addPersonality(Panel panel, Bundle state) {
        panel.text("Характер Даши").setTextSize(18);
        panel.text("При каждом подключении Даша передаёт этот промпт в ChatGPT перед списком команд. Чтобы убрать его, очистите поле и сохраните.");
        personality = new android.widget.EditText(this);
        personality.setContentDescription("Характер Даши");
        personality.setHint("Имя, приветствие и стиль общения");
        personality.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        personality.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        personality.setMinLines(3);
        personality.setTextSize(16);
        personality.setText(state != null && state.containsKey("personalityDraft")
                ? state.getString("personalityDraft") : ResidentService.personality(this));
        panel.addView(personality);
        panel.button("Сохранить характер", () -> {
            String prompt = personality.getText().toString();
            ResidentService.savePersonality(this, prompt);
            personality.clearFocus();
            getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .hideSoftInputFromWindow(personality.getWindowToken(), 0);
            android.widget.Toast.makeText(this, prompt.trim().isEmpty()
                    ? "Промпт отключён" : "Характер Даши сохранён", android.widget.Toast.LENGTH_SHORT).show();
        });
    }

    private void addCommandWord(Panel panel) {
        panel.text("Обращение к Даше (по желанию)").setTextSize(18);
        android.widget.EditText field = new android.widget.EditText(this);
        field.setSingleLine();
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setHint(VoiceText.DEFAULT_WORD);
        field.setText(ResidentService.commandWord(this));
        field.setContentDescription("Обращение к Даше");
        panel.addView(field);
        panel.button("Сохранить слово", () -> {
            String word = field.getText().toString().trim();
            if (!VoiceText.validWord(word)) {
                field.setError("Введите одно слово из 2–24 русских или английских букв.");
                return;
            }
            getSharedPreferences("voice", MODE_PRIVATE).edit().putString("word", word).apply();
            field.setText(word);
            field.clearFocus();
            getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .hideSoftInputFromWindow(field.getWindowToken(), 0);
            ResidentService.checkNow();
            android.widget.Toast.makeText(this, "Обращение сохранено. Можно говорить и без него.",
                    android.widget.Toast.LENGTH_SHORT).show();
        });
        panel.setFocusableInTouchMode(true);
        panel.requestFocus();
    }

    private void requestAssistantRole() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                RoleManager roleManager = getSystemService(RoleManager.class);
                if (roleManager != null && roleManager.isRoleAvailable(RoleManager.ROLE_ASSISTANT)
                        && !roleManager.isRoleHeld(RoleManager.ROLE_ASSISTANT)) {
                    startActivityForResult(roleManager.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT),
                            REQUEST_ASSISTANT_ROLE);
                    return;
                }
            }
        } catch (RuntimeException e) {
            ErrorLog.write(this, "Запрос роли недоступен · " + e.getClass().getSimpleName());
        }
        openAssistantSettings();
    }

    private void openAssistantSettings() {
        // Use Android's own selector; never change the role or launcher directly.
        try {
            startActivity(new Intent(Settings.ACTION_VOICE_INPUT_SETTINGS));
        } catch (RuntimeException e) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
            } catch (RuntimeException fallback) {
                String message = "В настройках Android выберите «Приложения по умолчанию» → «Цифровой помощник».";
                ErrorLog.write(this, message);
                android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_ASSISTANT_ROLE) return;
        if (resultCode != RESULT_OK)
            android.widget.Toast.makeText(this, "Даша не выбрана помощником Android.",
                    android.widget.Toast.LENGTH_SHORT).show();
        showAssistantSettings();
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

    private void showAssistantSettings() {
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
        new AlertDialog.Builder(this)
                .setTitle("Системный помощник")
                .setMessage(role + "\n" + service + "\n" + shortcuts + "\n"
                        + event + "\n" + DashaSystemVoiceService.lastSession(this))
                .setPositiveButton("Назначить Дашу", (dialog, which) -> requestAssistantRole())
                .setNeutralButton("Настройки Android", (dialog, which) -> openAssistantSettings())
                .setNegativeButton("Закрыть", null)
                .show();
    }

    private void startMonitoring() {
        if (!launch || permission || !resumed) return;
        if (!VoiceLaunchService.unlocked(this)) {
            launch = delegate = false;
            ErrorLog.write(this, getString(R.string.voice_locked));
            info.setText(R.string.voice_locked);
            return;
        }
        if (!VoiceLaunchService.available()) return;
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED && !getPreferences(MODE_PRIVATE).getBoolean("asked", false)) {
            permission = true;
            getPreferences(MODE_PRIVATE).edit().putBoolean("asked", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 17);
            return;
        }
        boolean monitoring = ResidentService.start(this, delegate);
        if (monitoring && delegate) {
            rememberChoice();
            choosing = false;
            finish();
        }
        launch = delegate = false;
        if (!monitoring || !VoiceLaunchService.available()) {
            int warning = monitoring ? R.string.voice_access : R.string.voice_failed;
            ErrorLog.write(this, getString(warning));
            android.widget.Toast.makeText(this, warning, android.widget.Toast.LENGTH_LONG).show();
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] grants) {
        super.onRequestPermissionsResult(code, names, grants);
        if (code == 17) {
            permission = false;
            startMonitoring();
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("personalityDraft", personality.getText().toString());
        state.putBoolean("launch", launch);
        state.putBoolean("delegate", delegate);
        state.putBoolean("permission", permission);
        state.putBoolean("settingsOpened", settingsOpened);
        super.onSaveInstanceState(state);
    }

    @Override protected void onResume() {
        super.onResume();
        choosing = resumed = true;
        refresh();
    }
    @Override protected void onPause() {
        choosing = resumed = false;
        status.removeCallbacks(tick);
        super.onPause();
    }
    private void refresh() {
        status.removeCallbacks(tick);
        if (!resumed) return;
        cards.select(delegate || ResidentService.delegated() || ResidentService.automatic());
        status.setText(ResidentService.details());
        log.refresh();
        toggle.setText(ResidentService.running() ? "Остановить контроль" : "Включить контроль");
        boolean available = VoiceLaunchService.available();
        if (!settingsOpened && VoiceLaunchService.unlocked(this)) {
            settingsOpened = true;
            if (!available && !AccessibilityControl.enabled(this)) AccessibilityControl.openSettings(this);
        }
        info.setText(!available ? getString(R.string.voice_access) : ResidentService.delegated() || delegate
                ? "Даша запускает голос и переключает приложения."
                : "Вы переключаете приложения. Даша читает команды в открытом голосовом чате.");
        if (launch) startMonitoring();
        status.postDelayed(tick, 750);
    }
}
