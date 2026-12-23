package com.oddsouls.dasha;

import android.app.Activity;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.widget.Toast;
import android.view.WindowManager;
import androidx.annotation.RequiresApi;

import java.nio.ByteOrder;

@RequiresApi(34)
public final class ChargeCaptureService extends Service {
    private static final String CHANNEL = "charge_bridge";
    static final Handler MAIN = new Handler(Looper.getMainLooper());
    static ChargeSession current;
    static String lastStatus = "Тест не запущен.";
    static Runnable keyboardUpdate;
    static ChargeTreeReader tree;
    private static ChargeCaptureService capture;
    private HandlerThread thread;
    private Handler worker;
    private volatile ImageReader reader;
    private MediaProjection projection;
    private VirtualDisplay display;
    private volatile boolean visible;
    private volatile boolean closed;
    private int width, height;

    static boolean unlocked(Context context) {
        return context.getSystemService(PowerManager.class).isInteractive()
                && !context.getSystemService(KeyguardManager.class).isKeyguardLocked();
    }

    private static final BroadcastReceiver SCREEN = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            finishTest(context, "Экран погас. Тест остановлен.");
        }
    };

    static void finishTest(Context context, String status) {
        if (current == null) return;
        MAIN.removeCallbacksAndMessages(current);
        lastStatus = status + "\n" + current.summary();
        context.getSharedPreferences("charge", MODE_PRIVATE).edit().putString("last", lastStatus).apply();
        current.consume();
        current = null;
        tree = null;
        context.getApplicationContext().unregisterReceiver(SCREEN);
        if (capture != null) capture.stopCapture();
        if (keyboardUpdate != null) keyboardUpdate.run();
    }

    static void startTree(Context context) {
        if (current != null) return;
        VoiceLaunchService service = VoiceLaunchService.connected();
        if (service == null) {
            lastStatus = "Включите Accessibility Даши в настройках Android.";
            return;
        }
        Intent chat = context.getPackageManager().getLaunchIntentForPackage("com.openai.chatgpt");
        if (chat == null) {
            lastStatus = "ChatGPT не найден.";
            return;
        }
        VoiceLaunchService.cancel();
        VoiceLaunchService.cancelMcp();
        ChargeSession session = begin(context, false, true);
        session.visible = false;
        tree = new ChargeTreeReader(service, session);
        try {
            context.startActivity(chat);
            tree.changed();
        } catch (RuntimeException error) {
            finishTest(context, "Не удалось открыть ChatGPT.");
        }
    }

    private static ChargeSession begin(Context context, boolean automatic, boolean accessibility) {
        Context app = context.getApplicationContext();
        app.registerReceiver(SCREEN, new IntentFilter(Intent.ACTION_SCREEN_OFF), Context.RECEIVER_NOT_EXPORTED);
        current = new ChargeSession(SystemClock.elapsedRealtime(), automatic, accessibility);
        app.getSharedPreferences("charge", MODE_PRIVATE).edit().putString("last",
                "Прошлый тест прервался без сообщения о завершении. Начните новый тест.").apply();
        scheduleTimeout(app, current);
        return current;
    }

    private static void scheduleTimeout(Context app, ChargeSession session) {
        MAIN.removeCallbacksAndMessages(session);
        MAIN.postDelayed(() -> {
            if (current == session) finishTest(app, session.answer == null
                    ? "За 3 минуты код не найден. " + session.status
                    : "Код был принят. Время передачи заряда истекло.");
        }, session, ChargeSession.TIMEOUT);
    }

    private final MediaProjection.Callback callback = new MediaProjection.Callback() {
        @Override public void onStop() {
            if (!closed) finishTest(ChargeCaptureService.this, "Android остановил показ окна.");
        }

        @Override public void onCapturedContentVisibilityChanged(boolean isVisible) {
            if (closed) return;
            visible = isVisible;
            if (capture == ChargeCaptureService.this && current != null) current.visible = isVisible;
        }

        @Override public void onCapturedContentResize(int w, int h) {
            if (!closed && w > 0 && h > 0) configure(w, h);
        }
    };

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent == null || "stop".equals(intent.getAction())) {
            finishTest(this, "Тест остановлен.");
            stopSelf();
            return START_NOT_STICKY;
        }
        if (current != null) return START_NOT_STICKY;
        begin(this, intent.getBooleanExtra("automatic", false), false);
        capture = this;
        try {
            startForeground(2301, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            if (!unlocked(this)) throw new IllegalStateException();
            Intent permission = intent.getParcelableExtra("permission", Intent.class);
            projection = getSystemService(MediaProjectionManager.class)
                    .getMediaProjection(Activity.RESULT_OK, permission);
            projection.registerCallback(callback, MAIN);
            thread = new HandlerThread("DashaCharge");
            thread.start();
            worker = new Handler(thread.getLooper());
            Rect bounds = getSystemService(WindowManager.class).getMaximumWindowMetrics().getBounds();
            visible = true;
            configure(bounds.width(), bounds.height());
            if (keyboardUpdate != null) keyboardUpdate.run();
        } catch (RuntimeException error) {
            finishTest(this, "Не удалось запустить показ окна. Повторите разрешение.");
        }
        return START_NOT_STICKY;
    }

    private Notification notification() {
        NotificationChannel channel = new NotificationChannel(CHANNEL, "Тест заряда",
                NotificationManager.IMPORTANCE_LOW);
        channel.setSound(null, null);
        channel.enableVibration(false);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, ChargeCaptureService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, ChargeActivity.class), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_dasha_notification)
                .setContentTitle("Даша ищет код заряда").setContentText("До 3 минут • без звука и записи")
                .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(null, "Остановить", stop).build()).build();
    }

    private void configure(int w, int h) {
        double scale = Math.min(1, 2000.0 / Math.max(w, h));
        int nextW = Math.max(1, (int) Math.round(w * scale));
        int nextH = Math.max(1, (int) Math.round(h * scale));
        if (nextW == width && nextH == height) return;
        width = nextW;
        height = nextH;
        int dpi = getResources().getDisplayMetrics().densityDpi;
        ImageReader old = reader;
        try {
            reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3);
            reader.setOnImageAvailableListener(new Scanner(current), worker);
            if (display == null) {
                display = projection.createVirtualDisplay("DashaCharge", width, height, dpi,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.getSurface(), null, MAIN);
                if (display == null) throw new IllegalStateException();
            } else {
                display.resize(width, height, dpi);
                display.setSurface(reader.getSurface());
            }
        } catch (RuntimeException error) {
            finishTest(this, "Не удалось получить изображение окна.");
        } finally {
            if (old != null && old != reader) worker.post(old::close);
        }
    }

    private final class Scanner implements ImageReader.OnImageAvailableListener {
        private final ChargeSession session;
        private Image newest;
        private long nextScan;

        Scanner(ChargeSession session) { this.session = session; }

        @Override public void onImageAvailable(ImageReader source) {
            if (closed || source != reader) return;
            try {
                // Drain immediately, even when hidden. Throttle only the CPU work.
                Image image = source.acquireLatestImage();
                if (image == null) return;
                if (!visible) {
                    image.close();
                    return;
                }
                if (newest != null) newest.close();
                else worker.postAtTime(() -> scanLatest(source), Math.max(nextScan, SystemClock.uptimeMillis()));
                newest = image;
            } catch (RuntimeException error) {
                failed(source, error);
            }
        }

        private void scanLatest(ImageReader source) {
            if (closed || source != reader) return;
            try (Image image = newest) {
                newest = null;
                if (!visible || image == null) return;
                nextScan = SystemClock.uptimeMillis() + 150;
                Image.Plane plane = image.getPlanes()[0];
                if (plane.getPixelStride() != 4) throw new IllegalStateException();
                ChargeMarker.Result result = session.marker.scan(plane.getBuffer().order(ByteOrder.BIG_ENDIAN),
                        image.getWidth(), image.getHeight(), plane.getRowStride());
                MAIN.post(() -> {
                    if (!closed && source == reader && visible)
                        observed(ChargeCaptureService.this, session, result);
                });
            } catch (RuntimeException error) {
                failed(source, error);
            }
        }

        private void failed(ImageReader source, RuntimeException error) {
            MAIN.post(() -> {
                if (!closed && source == reader) finishTest(ChargeCaptureService.this,
                        "Ошибка чтения кадра (" + error.getClass().getSimpleName() + ").");
            });
        }
    }

    static void observed(Context context, ChargeSession session, ChargeMarker.Result result) {
        long now = SystemClock.elapsedRealtime();
        if (current != session || !session.waiting(now) || !unlocked(context)) return;
        boolean first = !session.frameReceived;
        session.observed(now, result);
        if (result != ChargeMarker.Result.MATCH) {
            if (!session.accessibility && first && session.frameReceived && keyboardUpdate != null) keyboardUpdate.run();
            return;
        }
        if (!session.recognize(now, DeviceStatus.batteryPercent(context))) {
            finishTest(context, session.status);
            return;
        }
        scheduleTimeout(context.getApplicationContext(), session);
        if (session.accessibility) return;
        if (capture != null) capture.stopCapture();
        if (keyboardUpdate != null) keyboardUpdate.run();
        if (current == session) {
            Toast.makeText(context, "Код принят. Заряд готов в Даше и её клавиатуре.", Toast.LENGTH_LONG).show();
        }
    }

    private void stopCapture() {
        closed = true;
        capture = null;
        if (display != null) display.release();
        if (projection != null) {
            projection.unregisterCallback(callback);
            projection.stop();
        }
        if (reader != null) worker.post(reader::close);
        if (thread != null) thread.quitSafely();
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    @Override public void onDestroy() {
        if (capture == this) finishTest(this, "Служба остановлена.");
        super.onDestroy();
    }
}
