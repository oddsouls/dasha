package com.oddsouls.dasha;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.UUID;

/** One transient image. The provider is not exported and only ChatGPT receives a read grant. */
public final class ShotProvider extends ContentProvider {
    private static volatile ShotProvider current;
    private byte[] image;
    private Uri uri;
    private long expires;

    @Override public boolean onCreate() { current = this; return true; }

    static void discard() { if (current != null) current.clear(); }

    static Uri offer(byte[] bytes) { return current.publish(bytes); }

    private synchronized Uri publish(byte[] bytes) {
        clear();
        Uri next = Uri.parse("content://com.oddsouls.dasha.shot/" + "dasha-shot-" + UUID.randomUUID().toString().substring(0, 8) + ".jpg");
        uri = next;
        image = bytes;
        expires = SystemClock.elapsedRealtime() + 120000;
        ChargeBridge.MAIN.postDelayed(() -> {
            synchronized (this) { if (next.equals(uri)) clear(); }
        }, 120000);
        return next;
    }

    private synchronized void clear() {
        if (uri != null) getContext().revokeUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        uri = null;
        image = null;
    }

    private boolean valid(Uri request) {
        return request.equals(uri) && image != null && SystemClock.elapsedRealtime() < expires;
    }

    @Override public synchronized String getType(Uri request) { return valid(request) ? "image/jpeg" : null; }

    @Override public synchronized Cursor query(Uri request, String[] columns, String selection,
                                                String[] args, String sort) {
        if (!valid(request)) return null;
        if (columns == null) columns = new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(columns);
        MatrixCursor.RowBuilder row = cursor.newRow();
        for (String column : columns) {
            if (OpenableColumns.DISPLAY_NAME.equals(column)) row.add(uri.getLastPathSegment());
            else if (OpenableColumns.SIZE.equals(column)) row.add(image.length);
            else row.add(null);
        }
        return cursor;
    }

    @Override public synchronized ParcelFileDescriptor openFile(Uri request, String mode) throws FileNotFoundException {
        if (!valid(request) || !"r".equals(mode)) throw new FileNotFoundException();
        return openPipeHelper(request, "image/jpeg", null, image, (output, uri, type, options, bytes) -> {
            try (ParcelFileDescriptor.AutoCloseOutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(output)) {
                out.write(bytes);
            } catch (IOException closed) { /* Receiver closed a preview. */ }
        });
    }

    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String s, String[] args) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues v, String s, String[] args) { throw new UnsupportedOperationException(); }
}
