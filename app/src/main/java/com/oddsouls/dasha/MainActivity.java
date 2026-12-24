package com.oddsouls.dasha;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Toast;

public final class MainActivity extends Activity {
    static final String MENU = "com.oddsouls.dasha.SHOW_MENU";
    static final String LAST_ASSISTANT_ACTION = "lastAssistantAction";
    static final String LAST_ASSISTANT_TIME = "lastAssistantTime";
    static final int REQUEST_NOTIFICATIONS = 17;
    private static boolean choosing;
    static boolean controlsVisible() { return choosing || SettingsActivity.showing(); }
    static boolean choosing() { return controlsVisible() || ControlTileService.choosing(); }

    private ControlCards cards;
    private boolean settingsOpened;
    private boolean launch, delegate, permission, resumed;
    private final Runnable tick = this::refresh;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (state == null) recordAssistantInvocation(getIntent());
        cards = new ControlCards(this, this::chooseDasha, this::chooseUser,
                () -> startActivity(new Intent(this, SettingsActivity.class)));
        launch = state == null ? !MENU.equals(getIntent().getAction()) : state.getBoolean("launch");
        delegate = state == null ? launch : state.getBoolean("delegate");
        settingsOpened = state != null && state.getBoolean("settingsOpened");
        permission = state != null && state.getBoolean("permission");
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        settingsOpened = false;
        recordAssistantInvocation(intent);
        launch = delegate = !MENU.equals(intent.getAction());
        if (resumed) refresh();
    }

    private void chooseDasha() {
        settingsOpened = false;
        launch = delegate = true;
        refresh();
    }

    private void chooseUser() {
        delegate = false;
        ResidentService.takeBack();
        launch = !ResidentService.running();
        refresh();
    }

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(MainActivity.class.getSimpleName(), Context.MODE_PRIVATE);
    }

    static boolean requestNotificationPermission(Activity activity) {
        if (Build.VERSION.SDK_INT < 33 || activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED || preferences(activity).getBoolean("asked", false)) return false;
        preferences(activity).edit().putBoolean("asked", true).apply();
        activity.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_NOTIFICATIONS);
        return true;
    }

    private void recordAssistantInvocation(Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!Intent.ACTION_ASSIST.equals(action) && !Intent.ACTION_VOICE_COMMAND.equals(action)) return;
        // Only record the action and receipt time; never inspect assistant extras or voice content.
        preferences(this).edit()
                .putString(LAST_ASSISTANT_ACTION, action)
                .putLong(LAST_ASSISTANT_TIME, System.currentTimeMillis()).apply();
    }

    private void startMonitoring() {
        if (!launch || permission || !resumed) return;
        if (!VoiceLaunchService.unlocked(this)) {
            launch = delegate = false;
            ErrorLog.write(this, getString(R.string.voice_locked));
            Toast.makeText(this, R.string.voice_locked, Toast.LENGTH_SHORT).show();
            return;
        }
        if (!VoiceLaunchService.available()) return;
        permission = requestNotificationPermission(this);
        if (permission) return;
        boolean monitoring = ResidentService.start(this, delegate);
        if (monitoring && delegate) {
            choosing = false;
            finish();
        }
        launch = delegate = false;
        if (!monitoring || !VoiceLaunchService.available()) {
            int warning = monitoring ? R.string.voice_access : R.string.voice_failed;
            ErrorLog.write(this, getString(warning));
            Toast.makeText(this, warning, Toast.LENGTH_LONG).show();
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] names, int[] grants) {
        super.onRequestPermissionsResult(code, names, grants);
        if (code == REQUEST_NOTIFICATIONS) {
            permission = false;
            startMonitoring();
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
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
        cards.view().removeCallbacks(tick);
        super.onPause();
    }

    private void refresh() {
        cards.view().removeCallbacks(tick);
        if (!resumed) return;
        cards.select(delegate || ResidentService.controlsPhone());
        if (launch && !settingsOpened && VoiceLaunchService.unlocked(this)) {
            settingsOpened = true;
            if (!VoiceLaunchService.available() && !AccessibilityControl.enabled(this)) {
                AccessibilityControl.openSettings(this);
                return;
            }
        }
        if (launch) startMonitoring();
        if (!isFinishing()) cards.view().postDelayed(tick, 750);
    }
}
