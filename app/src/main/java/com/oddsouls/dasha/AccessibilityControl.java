package com.oddsouls.dasha;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Button;
import android.widget.Toast;

/** Changes Dasha's own service only. Android owns the enable confirmation. */
final class AccessibilityControl extends Button {
    private final Activity host;
    private final Runnable onChange;
    private final ContentObserver observer = new ContentObserver(new Handler(Looper.getMainLooper())) {
        @Override public void onChange(boolean selfChange) { refresh(); }
    };

    AccessibilityControl(Activity host, Runnable onChange) {
        super(host);
        this.host = host;
        this.onChange = onChange;
        setAllCaps(false);
        setOnClickListener(v -> {
            if (enabled(host) && VoiceLaunchService.requestDisable()) {
                setEnabled(false);
                setText(R.string.accessibility_stopping);
                postDelayed(this::refresh, 700);
            } else {
                openSettings(host);
            }
        });
    }

    static boolean enabled(Context context) {
        try {
            String services = Settings.Secure.getString(context.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (services != null) {
                ComponentName dasha = new ComponentName(context, VoiceLaunchService.class);
                for (String id : services.split(":")) {
                    if (dasha.equals(ComponentName.unflattenFromString(id))) return true;
                }
                return false;
            }
        } catch (SecurityException ignored) {
            // Some devices restrict access to secure settings.
        }
        return VoiceLaunchService.available();
    }

    static void openSettings(Activity host) {
        String service = new ComponentName(host, VoiceLaunchService.class).flattenToString();
        try {
            host.startActivity(new Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS")
                    .putExtra(Intent.EXTRA_COMPONENT_NAME, service));
        } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
            try {
                // Some Settings implementations can scroll to and highlight a named preference.
                android.os.Bundle args = new android.os.Bundle();
                args.putString(":settings:fragment_args_key", service);
                host.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        .putExtra(":settings:fragment_args_key", service)
                        .putExtra(":settings:show_fragment_args", args));
                Toast.makeText(host, R.string.accessibility_choose, Toast.LENGTH_LONG).show();
            } catch (android.content.ActivityNotFoundException | SecurityException inaccessible) {
                Toast.makeText(host, R.string.accessibility_manual, Toast.LENGTH_LONG).show();
            }
        }
    }

    private void refresh() {
        setEnabled(true);
        setText(enabled(host) ? R.string.accessibility_off : R.string.accessibility_on);
        if (onChange != null) onChange.run();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        try {
            host.getContentResolver().registerContentObserver(Settings.Secure.getUriFor(
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, observer);
        } catch (SecurityException ignored) {
            // Refresh again when the settings screen returns.
        }
        refresh();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) refresh();
    }

    @Override protected void onDetachedFromWindow() {
        host.getContentResolver().unregisterContentObserver(observer);
        super.onDetachedFromWindow();
    }
}
