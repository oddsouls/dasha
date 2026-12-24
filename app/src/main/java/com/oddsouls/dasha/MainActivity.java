package com.oddsouls.dasha;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.TextView;

public final class MainActivity extends Activity {
    static final String MENU = "com.oddsouls.dasha.SHOW_MENU";
    private TextView status, info;
    private Button toggle;
    private LogPanel log;
    private boolean launch, permission, resumed;
    private long nextStart;
    private final Runnable tick = this::refresh;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        Panel panel = new Panel(this, "Даша");
        status = panel.text("");
        toggle = panel.button("", () -> {
            if (ResidentService.running()) {
                launch = false;
                ResidentService.stop(this);
            } else {
                launch = true;
                startVoice();
            }
            refresh();
        });
        panel.text("Пока идёт контроль, Даша не даёт телефону уснуть. В темноте при закрытом датчике приближения Даша гасит или затемняет экран. Кнопка питания завершает контроль.");
        panel.addView(new AccessibilityControl(this, null));
        panel.button("Предложения инструментов", () -> startActivity(new Intent(this, ToolSuggestionsActivity.class)));
        info = panel.text("");
        panel.text(getString(R.string.app_version, BuildConfig.VERSION_CODE));
        log = new LogPanel(this, panel);
        launch = state == null ? !MENU.equals(getIntent().getAction()) : state.getBoolean("launch");
        permission = state != null && state.getBoolean("permission");
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        launch = !MENU.equals(intent.getAction());
        if (launch && resumed) startVoice();
    }

    private void startVoice() {
        if (!launch || permission || !resumed || android.os.SystemClock.uptimeMillis() < nextStart) return;
        if (!VoiceLaunchService.unlocked(this)) {
            ErrorLog.write(this, getString(R.string.voice_locked));
            info.setText(R.string.voice_locked);
            return;
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED && !getPreferences(MODE_PRIVATE).getBoolean("asked", false)) {
            permission = true;
            getPreferences(MODE_PRIVATE).edit().putBoolean("asked", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 17);
            return;
        }
        VoiceLaunchService voice = VoiceLaunchService.connected();
        if (voice != null) {
            if (!ResidentService.running()) voice.reset();
            voice.requestVoiceLaunch();
        }
        boolean monitoring = ResidentService.start(this);
        if (!monitoring || voice == null) {
            int warning = monitoring ? R.string.voice_access : R.string.voice_failed;
            ErrorLog.write(this, getString(warning));
            android.widget.Toast.makeText(this, warning, android.widget.Toast.LENGTH_LONG).show();
        }
        if (VoiceLaunchService.launchConversation(this)) {
            launch = false;
            finish();
        } else {
            ErrorLog.write(this, getString(R.string.voice_missing));
            info.setText(R.string.voice_missing);
            nextStart = android.os.SystemClock.uptimeMillis() + 5000;
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] grants) {
        super.onRequestPermissionsResult(code, names, grants);
        if (code == 17) {
            permission = false;
            startVoice();
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("launch", launch);
        state.putBoolean("permission", permission);
        super.onSaveInstanceState(state);
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        refresh();
    }
    @Override protected void onPause() {
        resumed = false;
        status.removeCallbacks(tick);
        super.onPause();
    }
    private void refresh() {
        status.removeCallbacks(tick);
        if (!resumed) return;
        status.setText(ResidentService.details());
        log.refresh();
        toggle.setText(ResidentService.running() ? "Остановить контроль" : "Запустить голос ChatGPT");
        if (launch) startVoice();
        else info.setText(VoiceLaunchService.available() ? "" : getString(R.string.voice_access));
        status.postDelayed(tick, 750);
    }
}
