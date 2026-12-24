package com.oddsouls.dasha;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Color;
import android.media.projection.MediaProjectionConfig;
import android.media.projection.MediaProjectionManager;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.annotation.RequiresApi;

@RequiresApi(34)
public final class ChargeActivity extends Activity {
    private LinearLayout panel;
    private Button start, copy;
    private TextView status, keyboard;
    private CheckBox automatic, useTree;
    private LinearLayout captureSetup;
    private TextView treeHelp;
    private AccessibilityControl access;
    private boolean wasActive;
    private final Runnable tick = this::refresh;
    private boolean pending;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        int p = Math.round(18 * getResources().getDisplayMetrics().density);
        panel.setPadding(p, p, p, p);
        scroll.addView(panel);
        setContentView(scroll);
        label("Заряд в голосовом чате", 23);
        label("Слушает и говорит только ChatGPT. Даша проверяет цветной код и контрольную сумму. В чат передаются инструкция и процент заряда.", 16);
        if (ChargeCaptureService.current == null && "Тест не запущен.".equals(ChargeCaptureService.lastStatus))
            ChargeCaptureService.lastStatus = getSharedPreferences("charge", MODE_PRIVATE)
                    .getString("last", ChargeCaptureService.lastStatus);
        status = label("", 17);
        useTree = new CheckBox(this);
        useTree.setText(R.string.charge_tree);
        useTree.setChecked(state == null ? VoiceLaunchService.available() : state.getBoolean("tree"));
        panel.addView(useTree);
        treeHelp = label("Откройте нужный голосовой чат с текстом и вернитесь сюда. "
                + "После запуска Даша откроет ChatGPT, вставит и отправит инструкцию в пустом поле, "
                + "прочитает квадраты из интерфейса и отправит заряд в этот чат. "
                + "Оставьте разговор на экране. Если поле скрыто, коснитесь его. "
                + "Снимки экрана и смена клавиатуры не нужны. Тест длится до 3 минут.", 16);
        access = new AccessibilityControl(this, null);
        panel.addView(access);
        LinearLayout outer = panel;
        captureSetup = new LinearLayout(this);
        captureSetup.setOrientation(LinearLayout.VERTICAL);
        outer.addView(captureSetup);
        panel = captureSetup;
        label("1. Подготовьте клавиатуру", 19);
        keyboard = label("", 15);
        button("Включить клавиатуру в Android", () ->
                startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)));
        button("Выбрать или вернуть клавиатуру", () ->
                getSystemService(InputMethodManager.class).showInputMethodPicker());
        label("2. Выберите одно приложение — ChatGPT", 19);
        label("Не выбирайте весь экран. Android не сообщает Даше имя выбранного окна. "
                + "Тест завершится через 3 минуты или при выключении экрана.", 15);
        automatic = new CheckBox(this);
        automatic.setText(R.string.charge_automatic);
        panel.addView(automatic);
        if (state != null) {
            automatic.setChecked(state.getBoolean("auto"));
            pending = state.getBoolean("pending");
        }
        label("3. Откройте голосовой чат с текстом", 19);
        label("Коснитесь пустого поля сообщения. Если инструкция не появилась, нажмите "
                + "«Вставить запрос». Если она осталась в поле, отправьте её. Оставьте обе строки цветных квадратов на экране. "
                + "Если заряд не вставлен, снова коснитесь поля и нажмите «Вставить заряд». "
                + "Отправьте показание и верните обычную клавиатуру.", 16);
        button("Открыть ChatGPT", () -> {
            Intent chat = getPackageManager().getLaunchIntentForPackage("com.openai.chatgpt");
            if (chat == null) message("ChatGPT не найден.");
            else startActivity(chat);
        });
        label("С обычной клавиатурой можно скопировать запрос, а после распознавания — заряд. "
                + "Вставьте текст вручную в тот же чат.", 15);
        panel = outer;
        start = button("", this::toggle);
        copy = button("", this::copyText);
        useTree.setOnCheckedChangeListener((v, checked) -> refresh());
    }

    private TextView label(String text, int size) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(Color.rgb(26, 47, 67));
        view.setTextSize(size);
        view.setPadding(0, 20, 0, 12);
        panel.addView(view);
        return view;
    }

    private Button button(String text, Runnable action) {
        Button view = new Button(this);
        view.setText(text);
        view.setAllCaps(false);
        view.setOnClickListener(v -> action.run());
        panel.addView(view);
        return view;
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("auto", automatic.isChecked());
        state.putBoolean("tree", useTree.isChecked());
        state.putBoolean("pending", pending);
    }

    @Override protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override protected void onPause() {
        status.removeCallbacks(tick);
        super.onPause();
    }

    private void refresh() {
        status.removeCallbacks(tick);
        ComponentName ime = ComponentName.unflattenFromString(
                String.valueOf(Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD)));
        keyboard.setText(new ComponentName(this, ChargeKeyboard.class).equals(ime)
                ? "Выбрана «Даша · заряд»." : "Для автоматического ответа выберите «Даша · заряд».");
        ChargeSession session = ChargeCaptureService.current;
        boolean active = session != null;
        if (active && useTree.isChecked() != session.accessibility) {
            useTree.setChecked(session.accessibility);
            return;
        }
        boolean tree = useTree.isChecked();
        useTree.setEnabled(!active && !pending);
        access.setVisibility(tree ? View.VISIBLE : View.GONE);
        treeHelp.setVisibility(tree ? View.VISIBLE : View.GONE);
        captureSetup.setVisibility(tree ? View.GONE : View.VISIBLE);
        start.setText(active ? "Остановить тест" : tree
                ? "Открыть ChatGPT и отправить запрос" : "Начать захват на 3 минуты");
        start.setEnabled(!pending);
        automatic.setEnabled(!active && !pending);
        if (active && !tree) automatic.setChecked(session.automatic);
        if (!active && wasActive) automatic.setChecked(false);
        wasActive = active;
        copy.setVisibility(active && (!tree || session.answer != null)
                ? View.VISIBLE : View.GONE);
        if (active) {
            copy.setText(session.answer == null ? "Копировать запрос" : "Копировать заряд");
            long now = SystemClock.elapsedRealtime();
            status.setText(getString(R.string.charge_remaining, session.details(now) + "\n", session.status,
                    Math.max(0, (session.deadline - now + 999) / 1000)));
        } else status.setText(ChargeCaptureService.lastStatus);
        status.postDelayed(tick, 700);
    }

    private void copyText() {
        ChargeSession session = ChargeCaptureService.current;
        if (session == null || !ChargeCaptureService.unlocked(this)) return;
        long now = SystemClock.elapsedRealtime();
        boolean answer = session.ready(now);
        if (!answer && (!session.waiting(now) || session.accessibility)) return;
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Даша",
                answer ? session.answer : session.marker.prompt()));
        if (answer) ChargeCaptureService.finishTest(this, "Заряд скопирован. Отправьте его в ChatGPT.");
        else {
            session.arm(null);
            session.status = "Запрос скопирован. Отправьте его в ChatGPT.";
        }
        refresh();
    }

    private void toggle() {
        if (ChargeCaptureService.current != null) {
            ChargeCaptureService.finishTest(this, "Тест остановлен.");
            refresh();
            return;
        }
        if (useTree.isChecked()) {
            if (!VoiceLaunchService.available()) {
                message("Включите Accessibility Даши, затем повторите запуск.");
                AccessibilityControl.openSettings(this);
                return;
            }
            ChargeCaptureService.startTree(this);
            return;
        }
        try {
            pending = true;
            startActivityForResult(getSystemService(MediaProjectionManager.class)
                    .createScreenCaptureIntent(MediaProjectionConfig.createConfigForUserChoice()), 1);
        } catch (RuntimeException error) {
            pending = false;
            message("Показ окна недоступен.");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != 1) return;
        pending = false;
        if (result != RESULT_OK || data == null) {
            message("Показ окна отменён.");
            return;
        }
        try {
            startForegroundService(new Intent(this, ChargeCaptureService.class)
                    .putExtra("permission", data).putExtra("automatic", automatic.isChecked()));
        } catch (RuntimeException error) {
            message("Android не разрешил начать тест.");
        }
    }

    private void message(String text) {
        ChargeCaptureService.lastStatus = text;
        status.setText(text);
    }
}
