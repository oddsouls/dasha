package com.oddsouls.dasha;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.view.Display;
import android.view.accessibility.AccessibilityNodeInfo;
import java.io.ByteArrayOutputStream;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/** Explicit authenticated screenshot requests; no capture storage or logging. */
final class NativeScreenshot {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    static JSONObject capture(AccessibilityService service) throws Exception {
        if (service == null) return failure("ACCESSIBILITY_UNAVAILABLE", "Enable Dasha accessibility service.");
        if (Build.VERSION.SDK_INT < 30) return failure("API_UNSUPPORTED", "Android 11 or later is required.");
        CompletableFuture<AccessibilityService.ScreenshotResult> result = new CompletableFuture<>();
        MAIN.post(() -> {
            if (result.isDone()) return;
            KeyguardManager keyguard = service.getSystemService(KeyguardManager.class);
            if (keyguard == null || keyguard.isKeyguardLocked() || keyguard.isDeviceLocked()) {
                result.completeExceptionally(new IllegalStateException("KEYGUARD_LOCKED")); return;
            }
            AccessibilityNodeInfo root = service.getRootInActiveWindow();
            if (root == null) {
                result.completeExceptionally(new IllegalStateException("ACTIVE_WINDOW_UNAVAILABLE")); return;
            }
            try {
                if (containsPassword(root, 0, new int[]{0})) {
                    result.completeExceptionally(new IllegalStateException("SENSITIVE_WINDOW")); return;
                }
            } finally { root.recycle(); }
            try {
                service.takeScreenshot(Display.DEFAULT_DISPLAY, service.getMainExecutor(),
                        new AccessibilityService.TakeScreenshotCallback() {
                            @Override public void onSuccess(AccessibilityService.ScreenshotResult screenshot) {
                                if (!result.complete(screenshot)) screenshot.getHardwareBuffer().close();
                            }
                            @Override public void onFailure(int code) {
                                result.completeExceptionally(new IllegalStateException("ANDROID_CAPTURE_" + code));
                            }
                        });
            } catch (RuntimeException error) { result.completeExceptionally(error); }
        });
        AccessibilityService.ScreenshotResult shot;
        try {
            shot = result.get(4, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException error) {
            Throwable cause = error.getCause();
            String code = cause == null ? "CAPTURE_FAILED" : cause.getMessage();
            if (code == null || !code.matches("[A-Z0-9_]{1,60}")) code = "CAPTURE_FAILED";
            return failure(code, "Check unlocked state, accessibility permission, and Android secure-window restrictions.");
        } catch (java.util.concurrent.TimeoutException error) {
            if (!result.cancel(false)) {
                AccessibilityService.ScreenshotResult late = result.getNow(null);
                if (late != null) late.getHardwareBuffer().close();
            }
            return failure("CAPTURE_TIMEOUT", "No screenshot callback received before the timeout.");
        }
        Bitmap hardware = null, software = null, scaled = null;
        HardwareBuffer buffer = shot.getHardwareBuffer();
        try {
            hardware = Bitmap.wrapHardwareBuffer(buffer, shot.getColorSpace());
            if (hardware == null) return failure("INVALID_BUFFER", "Android supplied no usable image.");
            software = hardware.copy(Bitmap.Config.ARGB_8888, false);
            if (software == null) return failure("BITMAP_COPY_FAILED", "Could not copy Android screenshot.");
            int longest = Math.max(software.getWidth(), software.getHeight());
            if (longest > 1200) {
                float scale = 1200f / longest;
                scaled = Bitmap.createScaledBitmap(software, Math.max(1, Math.round(software.getWidth() * scale)),
                        Math.max(1, Math.round(software.getHeight() * scale)), true);
            } else scaled = software;
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            if (!scaled.compress(Bitmap.CompressFormat.JPEG, 75, bytes) || bytes.size() > 2_000_000)
                return failure("IMAGE_ENCODING_FAILED", "Screenshot could not be encoded within the size limit.");
            JSONObject metadata = new JSONObject().put("width", scaled.getWidth()).put("height", scaled.getHeight())
                    .put("sampleUnixMs", System.currentTimeMillis())
                    .put("blackMaskVisible", VoiceLaunchService.isPocketMaskVisible());
            return new JSONObject().put("isError", false).put("content", new JSONArray()
                    .put(new JSONObject().put("type", "image").put("mimeType", "image/jpeg")
                            .put("data", Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)))
                    .put(new JSONObject().put("type", "text").put("text", metadata.toString())));
        } finally {
            if (scaled != null && scaled != software) scaled.recycle();
            if (software != null) software.recycle();
            if (hardware != null) hardware.recycle();
            buffer.close();
        }
    }

    private static boolean containsPassword(AccessibilityNodeInfo node, int depth, int[] visited) {
        if (depth > 50 || ++visited[0] > 2500) return true; // fail closed if inspection is incomplete
        if (node.isPassword() && node.isVisibleToUser()) return true;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try { if (containsPassword(child, depth + 1, visited)) return true; }
            finally { child.recycle(); }
        }
        return false;
    }

    private static JSONObject failure(String code, String recovery) throws org.json.JSONException {
        JSONObject details = new JSONObject().put("operation", "get_screenshot").put("stage", "android_capture")
                .put("code", code).put("attempts", 1).put("retryable", "CAPTURE_TIMEOUT".equals(code))
                .put("recovery", recovery);
        return new JSONObject().put("isError", true).put("content", new JSONArray()
                .put(new JSONObject().put("type", "text").put("text", details.toString())));
    }
}
