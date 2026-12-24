package com.oddsouls.dasha;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.Intent;
import android.content.pm.LauncherApps;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

public final class SettingsActivity extends Activity {
    private static final int REQUEST_ASSISTANT_ROLE = 18;
    private static boolean showing;
    static boolean showing() { return showing; }

    private TextView status;
    private EditText personality;
    private Button toggle;
    private LogPanel log;
    private final Runnable tick = this::refresh;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        Panel panel = new Panel(this, "Настройки", getString(R.string.app_version, BuildConfig.VERSION_CODE));
        panel.button("Назад", this::finish);
        if (Build.VERSION.SDK_INT >= 33)
            panel.button("Добавить плитку в шторку", this::addControlTile);
        disclosure(panel, "Управление из шторки", panel.text("В шторке Android откройте редактирование быстрых настроек и добавьте плитку «Даша». Коснитесь её и выберите «Даша» или «Я». В развёрнутом уведомлении Даши для этого есть кнопка «Даша / Я»."));
        panel.addView(new AccessibilityControl(this, this::refresh));
        android.widget.CheckBox probe = new android.widget.CheckBox(this);
        probe.setText("Периодически проверять голосовой чат ChatGPT");
        probe.setChecked(ResidentService.periodicCheck(this));
        probe.setOnCheckedChangeListener((button, checked) -> {
            getSharedPreferences("voice", MODE_PRIVATE).edit().putBoolean("periodicCheck", checked).apply();
            ResidentService.checkNow();
        });
        panel.addView(probe);
        disclosure(panel, "Как работает проверка", panel.text("Раз в минуту Даша просит голосовой ChatGPT ответить только текстом. Если ответа на экране нет 20 секунд, Даша перезапускает голос. Проверка приостанавливается в ручном режиме и при отключённом микрофоне. Она видна в истории и расходует лимит ChatGPT. Звуком управляет ChatGPT."));
        addPersonality(panel, state);
        addCommandWord(panel);
        status = panel.text("");
        disclosure(panel, "Состояние и датчики", status);
        toggle = panel.button("", this::toggleMonitoring);
        disclosure(panel, "Как давать команды", panel.text("Даша читает ваши фразы в расшифровке. Скажите «Спроси у Жанны про новости». В Gemini уйдёт дословно «про новости». «Дима» означает DeepSeek. Скажите «Спроси у Димы про новости», «Отправь Диме файл Маяк.pdf» или «Отправь Диме скриншот калькулятора». Файлы выбираются по полному имени в Загрузках. «Телега» означает Telegram. Без названия чата текст отправится в «Избранное». Перед вводом в Telegram и Gemini Даша заменяет черновик."));
        disclosure(panel, "Ручной и карманный режимы", panel.text("В ручном режиме Даша читает команды, пока на экране открыт голосовой ChatGPT. Если выйти из чата, Даша не будет запускать его сама. Если одновременно темно и датчик приближения закрыт, Даша гасит или затемняет экран, поддерживает голосовой ChatGPT и выполняет команды. Достаньте телефон, чтобы вернуть управление. Голосовой разговор останется открытым. Пока работает контроль, Даша удерживает телефон от сна. Кнопка питания останавливает контроль."));
        panel.button("Доступ к уведомлениям Telegram", this::showTelegramNotificationSettings);
        panel.button("Системный помощник", this::showAssistantSettings);
        panel.button("Предложения инструментов", () -> startActivity(new Intent(this, ToolSuggestionsActivity.class)));
        log = new LogPanel(this, panel);
    }

    private void disclosure(Panel panel, String title, View details) {
        int position = panel.indexOfChild(details);
        Button row = new Button(this);
        row.setAllCaps(false);
        row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        row.setSingleLine(true);
        row.setEllipsize(TextUtils.TruncateAt.END);
        row.setText(title);
        row.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_expand_more, 0);
        panel.addView(row, position);
        details.setVisibility(View.GONE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) row.setStateDescription("Свёрнуто");
        row.setOnClickListener(v -> {
            boolean open = details.getVisibility() == View.GONE;
            details.setVisibility(open ? View.VISIBLE : View.GONE);
            row.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0,
                    open ? R.drawable.ic_expand_less : R.drawable.ic_expand_more, 0);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                row.setStateDescription(open ? "Раскрыто" : "Свёрнуто");
        });
    }

    @android.annotation.TargetApi(33)
    private void addControlTile() {
        android.app.StatusBarManager bar = getSystemService(android.app.StatusBarManager.class);
        if (bar == null) {
            Toast.makeText(this, "Добавьте «Дашу» через редактирование шторки.", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            bar.requestAddTileService(new android.content.ComponentName(this, ControlTileService.class),
                    "Даша", android.graphics.drawable.Icon.createWithResource(this, R.drawable.ic_dasha_notification),
                    getMainExecutor(), result -> {
                        String message;
                        switch (result) {
                            case android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED:
                                message = "Плитка Даши добавлена.";
                                break;
                            case android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED:
                                message = "Плитка Даши уже есть в шторке.";
                                break;
                            default:
                                message = "Плитку можно добавить через редактирование шторки.";
                        }
                        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
                    });
        } catch (RuntimeException unavailable) {
            Toast.makeText(this, "Добавьте «Дашу» через редактирование шторки.", Toast.LENGTH_LONG).show();
        }
    }

    private void toggleMonitoring() {
        if (ResidentService.running()) {
            ResidentService.stop(this);
            refresh();
        } else {
            startMonitoring();
        }
    }

    private void startMonitoring() {
        if (!VoiceLaunchService.unlocked(this)) {
            Toast.makeText(this, R.string.voice_locked, Toast.LENGTH_SHORT).show();
        } else if (!VoiceLaunchService.available()) {
            AccessibilityControl.openSettings(this);
        } else if (!MainActivity.requestNotificationPermission(this)) {
            if (!ResidentService.start(this, false)) {
                ErrorLog.write(this, getString(R.string.voice_failed));
                Toast.makeText(this, R.string.voice_failed, Toast.LENGTH_LONG).show();
            }
            refresh();
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] grants) {
        super.onRequestPermissionsResult(code, names, grants);
        if (code == MainActivity.REQUEST_NOTIFICATIONS) startMonitoring();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("personalityDraft", personality.getText().toString());
        super.onSaveInstanceState(state);
    }

    @Override protected void onResume() {
        super.onResume();
        showing = true;
        refresh();
    }

    @Override protected void onPause() {
        showing = false;
        status.removeCallbacks(tick);
        super.onPause();
    }

    private void refresh() {
        if (!showing || status == null || toggle == null || log == null) return;
        status.removeCallbacks(tick);
        if (status.isShown()) status.setText(ResidentService.details());
        log.refresh();
        String action = ResidentService.running() ? "Остановить контроль" : "Включить контроль";
        if (!action.contentEquals(toggle.getText())) toggle.setText(action);
        status.postDelayed(tick, 750);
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
        disclosure(panel, "Как используется характер", panel.text("Даша передаёт этот промпт в ChatGPT перед списком команд при каждом подключении. Чтобы убрать его, очистите поле и сохраните."));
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
                String message = "Откройте в Android «Приложения по умолчанию» и выберите «Цифровой помощник».";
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

    private void showAssistantSettings() {
        String role = "Статус назначения доступен в системных настройках.";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            RoleManager manager = getSystemService(RoleManager.class);
            if (manager != null && manager.isRoleAvailable(RoleManager.ROLE_ASSISTANT))
                role = manager.isRoleHeld(RoleManager.ROLE_ASSISTANT)
                        ? "Даша — системный помощник." : "Даша не назначена системным помощником.";
        }
        String action = MainActivity.preferences(this).getString(MainActivity.LAST_ASSISTANT_ACTION, null);
        long time = MainActivity.preferences(this).getLong(MainActivity.LAST_ASSISTANT_TIME, 0);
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

}
