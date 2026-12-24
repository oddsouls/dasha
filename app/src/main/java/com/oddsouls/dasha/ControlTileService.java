package com.oddsouls.dasha;

import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;

/** Open a chooser without launching ChatGPT just because the shade was opened. */
public final class ControlTileService extends TileService {
    private static ControlTileService listening;
    private static boolean choosing;
    static boolean choosing() { return choosing; }

    @Override public void onStartListening() {
        super.onStartListening();
        listening = this;
        update();
    }

    @Override public void onStopListening() {
        if (listening == this) listening = null;
        super.onStopListening();
    }

    static void refresh() {
        if (listening != null) listening.update();
    }

    private void update() {
        Tile tile = getQsTile();
        if (tile == null) return;
        boolean active = ResidentService.controlsPhone();
        String mode = active ? "Даша" : "Я";
        int state = active ? Tile.STATE_ACTIVE : Tile.STATE_INACTIVE;
        if (tile.getState() == state && Build.VERSION.SDK_INT >= 29
                && mode.contentEquals(WindowUi.text(tile.getSubtitle()))) return;
        tile.setLabel("Даша");
        tile.setState(state);
        if (Build.VERSION.SDK_INT >= 29) tile.setSubtitle(mode);
        tile.setContentDescription(active ? "Управляет Даша" : "Управляю я");
        tile.updateTile();
    }

    @Override public void onClick() {
        super.onClick();
        if (isLocked()) unlockAndRun(this::pick);
        else pick();
    }

    private void pick() {
        if (choosing || isLocked()) return;
        AlertDialog dialog = new AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
                .setTitle("Кто управляет телефоном?")
                .setSingleChoiceItems(new String[]{"Даша", "Я"}, ResidentService.controlsPhone() ? 0 : 1,
                        (which, index) -> {
                            if (index == 1) ResidentService.takeBack();
                            which.dismiss();
                            if (index == 0) launchDasha();
                        })
                .create();
        dialog.setOnDismissListener(ignored -> {
            choosing = false;
            ResidentService.checkNow();
            refresh();
        });
        choosing = true;
        try {
            showDialog(dialog);
        } catch (RuntimeException unavailable) {
            choosing = false;
            ErrorLog.write(this, "Android отклонил выбор режима в шторке.");
            open(MainActivity.MENU);
        }
    }

    private void launchDasha() {
        if (MainActivity.controlsVisible() || !ResidentService.running()
                || !VoiceLaunchService.available() || !ResidentService.start(this, true))
            open(Intent.ACTION_MAIN);
    }

    private void open(String action) {
        Intent intent = new Intent(this, MainActivity.class).setAction(action)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 61, intent,
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
        } else {
            // showDialog has already collapsed the shade on these versions.
            startActivity(intent);
        }
    }
}
