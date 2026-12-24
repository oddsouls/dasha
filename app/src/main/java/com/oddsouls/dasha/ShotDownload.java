package com.oddsouls.dasha;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.MediaStore;
import androidx.annotation.RequiresApi;
import java.io.IOException;
import java.io.OutputStream;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** Only the file we just created, never other items in Download. */
@RequiresApi(34)
final class ShotDownload {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private final Context app;
    final String name = "000-Dasha-" + UUID.randomUUID().toString().substring(0, 13) + ".jpg";

    ShotDownload(Context context) { app = context.getApplicationContext(); }

    void create(byte[] bytes, Consumer<Boolean> callback) {
        IO.execute(() -> {
            boolean ok = false;
            try {
                ContentValues row = new ContentValues();
                row.put(MediaStore.Downloads.DISPLAY_NAME, name);
                row.put(MediaStore.Downloads.MIME_TYPE, "image/jpeg");
                row.put(MediaStore.Downloads.RELATIVE_PATH, "Download/");
                row.put(MediaStore.Downloads.IS_PENDING, 1);
                Uri uri = app.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, row);
                if (uri == null) throw new IOException();
                if (!app.getSharedPreferences("temp_images", 0).edit().putString(name, uri.toString()).commit()) {
                    app.getContentResolver().delete(uri, null, null);
                    throw new IOException();
                }
                try (OutputStream out = app.getContentResolver().openOutputStream(uri)) {
                    if (out == null) throw new IOException();
                    out.write(bytes);
                }
                row.clear();
                row.put(MediaStore.Downloads.IS_PENDING, 0);
                ok = app.getContentResolver().update(uri, row, null, null) == 1;
            } catch (IOException | RuntimeException denied) { /* report via callback */ }
            boolean success = ok;
            ChargeBridge.MAIN.post(() -> callback.accept(success));
        });
    }

    static void cleanOld(Context context) {
        Context app = context.getApplicationContext();
        IO.execute(() -> {
            for (String saved : app.getSharedPreferences("temp_images", 0).getAll().keySet()) remove(app, saved);
        });
    }

    void delete() { IO.execute(() -> remove(app, name)); }

    private static void remove(Context context, String name) {
        try {
            android.content.SharedPreferences prefs = context.getSharedPreferences("temp_images", 0);
            String link = prefs.getString(name, null);
            if (link == null) return;
            Uri uri = Uri.parse(link);
            boolean present;
            try (Cursor rows = context.getContentResolver().query(uri,
                    new String[]{MediaStore.Downloads.DISPLAY_NAME, MediaStore.Downloads.OWNER_PACKAGE_NAME},
                    null, null, null)) {
                if (rows == null) throw new IOException();
                present = rows.moveToFirst();
                if (present && (!name.equals(rows.getString(0))
                        || !context.getPackageName().equals(rows.getString(1)))) throw new IOException();
            }
            if (present && context.getContentResolver().delete(uri, null, null) != 1) throw new IOException();
            prefs.edit().remove(name).apply();
        } catch (IOException | RuntimeException unavailable) {
            ChargeBridge.MAIN.post(() -> ErrorLog.write(context, "Проверьте временный JPEG Даши в Загрузках. Удаление не подтверждено."));
        }
    }
}
