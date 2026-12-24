package com.oddsouls.dasha;

import android.content.Context;
import android.content.ComponentName;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

public final class ModeTile extends TileService {
    static boolean usesAccessibility(Context context) {
        return context.getSharedPreferences("launch", MODE_PRIVATE)
            .getBoolean("accessibility", true);
    }

    static String label(boolean enabled) {
        return enabled ? "С Accessibility" : "Без Accessibility";
    }

    static void select(Context context, boolean enabled) {
        context.getSharedPreferences("launch", MODE_PRIVATE).edit()
            .putBoolean("accessibility", enabled).apply();
        VoiceLaunchService.cancel();
        VoiceLaunchService.cancelMcp();
        DirectLaunch.cancel();
        ResidentService.report(enabled ? "" : "Для автозапуска MCP нужен Shizuku.");
        ResidentService.start(context);
        requestListeningState(context, new ComponentName(context, ModeTile.class));
    }

    @Override public void onStartListening() {
        super.onStartListening();
        refresh();
    }

    @Override public void onClick() {
        super.onClick();
        if (isLocked()) unlockAndRun(this::toggle);
        else toggle();
    }

    private void toggle() {
        select(this, !usesAccessibility(this));
        refresh();
    }

    private void refresh() {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean enabled = usesAccessibility(this);
        tile.setState(enabled ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE);
        tile.setLabel(Build.VERSION.SDK_INT >= 29 ? "Даша" : "Даша · " + label(enabled));
        if (Build.VERSION.SDK_INT >= 29) tile.setSubtitle(label(enabled));
        tile.setContentDescription("Даша · " + label(enabled));
        tile.updateTile();
    }
}
