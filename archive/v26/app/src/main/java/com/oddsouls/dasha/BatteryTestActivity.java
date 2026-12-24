package com.oddsouls.dasha;

import android.app.Activity;
import android.app.appfunctions.AppFunctionException;
import android.app.appfunctions.AppFunctionManager;
import android.app.appfunctions.ExecuteAppFunctionRequest;
import android.app.appfunctions.ExecuteAppFunctionResponse;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.OutcomeReceiver;
import android.os.SystemClock;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.annotation.RequiresApi;
import java.text.DateFormat;

import static com.oddsouls.dasha.BatteryFunctionService.*;

/** Independent entry point so a test never starts the normal voice/MCP launch sequence. */
@RequiresApi(36)
public final class BatteryTestActivity extends Activity {
    private LinearLayout column;
    private TextView device, local, external;
    private Button check;
    private Button allowCall;
    private final Runnable refresh = this::showLastCall;
    private CancellationSignal pending;
    private SharedPreferences history;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener =
            (prefs, key) -> showLastCall();

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        history = getSharedPreferences(PREFS, MODE_PRIVATE);
        ScrollView scroll = new ScrollView(this);
        column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        int margin = Math.round(20 * getResources().getDisplayMetrics().density);
        column.setPadding(margin, margin, margin, margin);
        column.setFitsSystemWindows(true);
        scroll.setFitsSystemWindows(true);
        scroll.addView(column);
        setContentView(scroll);
        label("Заряд через AppFunctions", 22);
        device = label("", 15);
        column.addView(new AccessibilityControl(this, this::updateDevice));
        label("1. Проверка Android", 19);
        local = label("Даша вызовет свою функцию через Android. ChatGPT в этой проверке не участвует.", 15);
        check = button("Проверить функцию", this::checkFunction);
        label("2. Голос ChatGPT", 19);
        if (Build.VERSION.SDK_INT >= 37) {
            label("Android скрывает источник запроса. Можно на 3 минуты разрешить один запрос заряда от любого допущенного системой помощника.", 15);
            allowCall = button("Начать тест на 3 минуты", () -> {
                if (SESSION.active(SystemClock.elapsedRealtime())) {
                    SESSION.close();
                } else {
                    history.edit().clear().apply();
                    SESSION.open(SystemClock.elapsedRealtime());
                }
                showLastCall();
            });
        }
        label("Скажите в голосовом чате\n«Вызови у Даши функцию getBatteryLevel через Android AppFunctions. Назови заряд и контрольный номер».", 16);
        button("Открыть ChatGPT Voice", this::openVoice);
        label("3. Последний внешний вызов", 19);
        external = label("", 16);
        label("Вернитесь сюда и сверьте время, процент и номер с голосовым ответом. Для новой проверки можно удалить прошлый результат.", 15);
        button("Очистить результат", () -> {
            SESSION.close();
            history.edit().clear().apply();
            showLastCall();
        });
        if (state != null) local.setText(state.getString("local", local.getText().toString()));
    }

    private TextView label(String text, int size) {
        TextView view = new TextView(this);
        view.setTextSize(size);
        view.setTextColor(Color.rgb(28, 42, 59));
        view.setText(text);
        int gap = Math.round((size >= 19 ? 14 : 6) * getResources().getDisplayMetrics().density);
        view.setPadding(0, gap, 0, gap / 2);
        column.addView(view);
        return view;
    }

    private Button button(String text, Runnable action) {
        Button view = new Button(this);
        view.setAllCaps(false);
        view.setText(text);
        view.setOnClickListener(v -> action.run());
        column.addView(view);
        return view;
    }

    @Override protected void onResume() {
        super.onResume();
        updateDevice();
        history.registerOnSharedPreferenceChangeListener(listener);
        showLastCall();
    }

    private void updateDevice() {
        PackageManager pm = getPackageManager();
        String status;
        try {
            android.content.pm.PackageInfo info = pm.getPackageInfo(CHATGPT, PackageManager.GET_PERMISSIONS);
            String permission = "android.permission.EXECUTE_APP_FUNCTIONS";
            boolean declared = info.requestedPermissions != null
                    && java.util.Arrays.asList(info.requestedPermissions).contains(permission);
            boolean granted = pm.checkPermission(permission, CHATGPT) == PackageManager.PERMISSION_GRANTED;
            status = "ChatGPT " + info.versionName + " · AppFunctions\n" + (granted
                    ? "Разрешение выдано. Возможность вызова проверяется отдельно."
                    : declared ? "Разрешение запрошено, но Android не подтвердил выдачу."
                    : "Android не показывает разрешение среди запрошенных.");
        } catch (PackageManager.NameNotFoundException e) {
            status = "ChatGPT не найден в этом профиле";
        }
        device.setText(getString(R.string.battery_check_state, status, accessibilityState(this)));
    }

    @Override protected void onPause() {
        history.unregisterOnSharedPreferenceChangeListener(listener);
        external.removeCallbacks(refresh);
        super.onPause();
    }

    private void showLastCall() {
        external.removeCallbacks(refresh);
        if (allowCall != null) {
            boolean active = SESSION.active(SystemClock.elapsedRealtime());
            allowCall.setText(active ? "Завершить тест" : "Начать тест на 3 минуты");
            if (active) {
                external.setText(R.string.battery_call_waiting);
                external.postDelayed(refresh, 1000);
                return;
            }
        }
        long time = history.getLong("time", 0);
        String source = history.getBoolean("identifiedChatGPT", false)
                ? "ChatGPT" : "Источник скрыт Android";
        external.setText(time == 0 ? "Внешний вызов не зафиксирован."
                : source + " · " + DateFormat.getDateTimeInstance().format(time) + "\n"
                + history.getString("response", "") + "\n" + history.getString("accessibility", ""));
    }

    private void checkFunction() {
        AppFunctionManager manager = getSystemService(AppFunctionManager.class);
        if (manager == null) {
            local.setText(R.string.battery_service_missing);
            return;
        }
        CancellationSignal signal = new CancellationSignal();
        pending = signal;
        check.setEnabled(false);
        local.setText(R.string.battery_check_running);
        check.postDelayed(() -> {
            if (pending == signal) {
                finishCheck(signal, "Android не ответил за 15 секунд. Повторите проверку.");
                signal.cancel();
            }
        }, 15000);
        try {
            Bundle extras = new Bundle();
            extras.putString(BatteryTestSession.EXTRA, SESSION.selfMarker());
            manager.executeAppFunction(new ExecuteAppFunctionRequest.Builder(getPackageName(), FUNCTION)
                            .setExtras(extras).build(),
                    getMainExecutor(), signal,
                    new OutcomeReceiver<ExecuteAppFunctionResponse, AppFunctionException>() {
                        @Override public void onResult(ExecuteAppFunctionResponse response) {
                            String value = response.getResultDocument().getPropertyString(
                                    ExecuteAppFunctionResponse.PROPERTY_RETURN_VALUE);
                            finishCheck(signal, value == null ? "Android вернул пустой ответ."
                                    : "Самопроверка пройдена. " + value);
                        }
                        @Override public void onError(AppFunctionException error) {
                            finishCheck(signal, error.getErrorCode() == AppFunctionException.ERROR_FUNCTION_NOT_FOUND
                                    ? "Android пока не нашёл функцию. Повторите через минуту после установки."
                                    : "Ошибка AppFunctions " + error.getErrorCode() + ". " + error.getMessage());
                        }
                    });
        } catch (RuntimeException error) {
            finishCheck(signal, "Вызов недоступен. " + error.getClass().getSimpleName());
        }
    }

    private void finishCheck(CancellationSignal signal, String result) {
        if (pending != signal) return;
        pending = null;
        local.setText(result);
        check.setEnabled(true);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        if (pending == null) state.putString("local", local.getText().toString());
        super.onSaveInstanceState(state);
    }

    @Override protected void onDestroy() {
        if (pending != null) pending.cancel();
        super.onDestroy();
    }

    private void openVoice() {
        Intent voice = new Intent(Intent.ACTION_VIEW, Uri.parse("https://chatgpt.com/voice"))
                .setPackage(CHATGPT);
        try {
            startActivity(voice);
        } catch (RuntimeException error) {
            android.widget.Toast.makeText(this, "Откройте голосовой режим в ChatGPT вручную.",
                    android.widget.Toast.LENGTH_LONG).show();
        }
    }
}
