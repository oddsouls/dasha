package com.oddsouls.dasha;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

public final class ResidentService extends Service {
    private static final String CHANNEL = "dasha_resident_v2";
    public static boolean start(Context context) {
        Intent intent = new Intent(context, ResidentService.class);
        try { context.startForegroundService(intent); return true; }
        catch (Exception error) { android.util.Log.e("DashaResident", "Unable to start foreground service", error); return false; }
    }
    @Override public void onCreate() {
        super.onCreate();
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Даша работает", NotificationManager.IMPORTANCE_LOW));
        Intent open = new Intent(this, MainActivity.class);
        open.setAction("com.oddsouls.dasha.SHOW_MENU");
        open.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pending = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_dasha_notification)
            .setContentTitle("Даша")
            .setContentText("Фоновая служба · открыть меню")
            .setContentIntent(pending)
            .setOnlyAlertOnce(true)
            .setOngoing(true).build();
        startForeground(10, n);
    }
    @Override public int onStartCommand(Intent intent, int flags, int startId) { return START_STICKY; }
    @Override public IBinder onBind(Intent intent) { return null; }
}
