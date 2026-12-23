package com.oddsouls.dasha;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

public final class VoiceLaunchService extends AccessibilityService {
    private static final String CHATGPT = "com.openai.chatgpt";
    static final String MCP = "com.danielealbano.androidremotecontrolmcp";
    private static long mcpDeadline;
    private static boolean mcpClicked;
    private static int mcpAttempts;
    private static int voiceAttempts;
    private static boolean followWithMcp;
    private static boolean voiceConfirmed;
    private static String mcpLog = "";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile VoiceLaunchService instance;
    private static volatile long deadline;
    private android.view.View pocketMask;
    private static boolean companionPending;
    private final Runnable retry = new Runnable() {
        public void run() {
            if (deadline == 0 || !ModeTile.usesAccessibility(VoiceLaunchService.this)) return;
            if (voiceAlreadyActive()) { finishVoice(true); return; }
            if (SystemClock.uptimeMillis() >= deadline || voiceAttempts >= 5) { finishVoice(false); return; }
            if (attempt()) { voiceAttempts++; mcpLog += "\nVoice activation requested (" + voiceAttempts + "/5)."; }
            MAIN.postDelayed(this, 600);
        }
    };

    private void finishVoice(boolean active) {
        voiceConfirmed = active;
        boolean next = followWithMcp;
        cancel();
        String result = active ? "Голос ChatGPT активен." : "Голос не подтверждён.";
        mcpLog += "\n" + result;
        ResidentService.report(result);
        if (!next) return;
        if (!ResidentService.ensureNativeMcp(this)) {
            mcpLog += "\nНе удалось отправить запрос запуска встроенного MCP.";
            ResidentService.report(result + " Не удалось запустить встроенный MCP.");
        }
    }

    private final Runnable mcpRetry = new Runnable() {
        public void run() {
            if (mcpDeadline == 0 || !ModeTile.usesAccessibility(VoiceLaunchService.this)) return;
            if (mcpClicked) {
                AccessibilityNodeInfo check = getRootInActiveWindow();
                if (check != null) {
                    try { if (MCP.contentEquals(String.valueOf(check.getPackageName())) && hasLabel(check, false)) { finishMcp("Сервер MCP запущен."); return; } }
                    finally { check.recycle(); }
                }
                if (SystemClock.uptimeMillis() >= mcpDeadline) { mcpClicked = false; mcpDeadline = SystemClock.uptimeMillis() + 4000; mcpLog += "\nMCP confirmation timeout; retrying."; }
                MAIN.postDelayed(this, 600);
                return;
            }
            if (SystemClock.uptimeMillis() >= mcpDeadline) {
                failMcp("MCP did not start after " + mcpAttempts + " attempts.");
                return;
            }
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null) {
                try {
                    if (MCP.contentEquals(root.getPackageName() == null ? "" : root.getPackageName())) {
                        if (hasLabel(root, false)) {
                            finishMcp("Сервер MCP уже работает.");
                            return;
                        }
                        if (mcpAttempts >= 5) { failMcp("MCP start failed after five attempts."); return; }
                        if (clickStart(root)) {
                            mcpAttempts++;
                            mcpClicked = true;
                            mcpLog += "\nStart Server clicked.";
                            // Give AAR's activity a brief chance to start its service,
                            // but never wait for the full server/tunnel handshake.
                            MAIN.postDelayed(this, 650);
                            return;
                        }
                    }
                } finally { root.recycle(); }
            }
            MAIN.postDelayed(this, 250);
        }
    };

    private void finishMcp(String reason) {
        cancelMcp();
        mcpLog += "\n" + reason;
        ResidentService.report((voiceConfirmed ? "Голос активен. " : "Голос не подтверждён. ") + reason);
        // Keep MCP visible until Start Server is confirmed. Android activities
        // open in order; this is not a guarantee of background process residency.
        companionPending = true;
        mcpLog += "\n" + openCompanion("com.google.android.apps.bard", "Жанна");
        MAIN.postDelayed(launchTelegram, 900);
    }

    private final Runnable launchTelegram = () -> {
        if (!companionPending || !ModeTile.usesAccessibility(this)) { companionPending = false; return; }
        companionPending = false;
        String result = openCompanion("org.telegram.messenger", "Telegram");
        mcpLog += "\n" + result;
        ResidentService.report(mcpLog);
    };

    private String openCompanion(String pkg, String label) {
        try {
            Intent intent = getPackageManager().getLaunchIntentForPackage(pkg);
            if (intent == null) return label + ": приложение не найдено.";
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return label + ": запрос открытия отправлен.";
        } catch (RuntimeException e) {
            return label + ": открыть не удалось (" + e.getClass().getSimpleName() + ").";
        }
    }

    static void voiceUnavailable() {
        if (instance != null) instance.finishVoice(false);
    }

    static boolean voiceAlreadyActive() {
        VoiceLaunchService service = instance;
        if (service == null) return false;
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) return false;
        try {
            CharSequence pkg = root.getPackageName();
            if (!CHATGPT.contentEquals(pkg == null ? "" : pkg)) return false;
            return service.hasActiveVoiceControl(root);
        } finally { root.recycle(); }
    }
    private boolean hasActiveVoiceControl(AccessibilityNodeInfo node) {
        CharSequence desc = node.getContentDescription();
        if (node.isVisibleToUser() && desc != null && ("Turn microphone off".contentEquals(desc)
            || "Turn microphone on".contentEquals(desc) || "End voice conversation".contentEquals(desc)
            || "Выключить микрофон".contentEquals(desc) || "Включить микрофон".contentEquals(desc))) return true;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try { if (hasActiveVoiceControl(child)) return true; }
            finally { child.recycle(); }
        }
        return false;
    }
    static String mcpLog() { return mcpLog; }
    static boolean busy() { return deadline > 0 || mcpDeadline > 0 || companionPending; }
    static void armMcp() {
        VoiceLaunchService service = instance;
        if (service == null) return;
        cancel();
        MAIN.removeCallbacks(service.mcpRetry);
        mcpLog += "\n2. Открываю Android Remote Control MCP после ChatGPT; Shizuku не нужен.";
        mcpClicked = false;
        mcpAttempts = 0;
        voiceAttempts = 0;
        mcpDeadline = SystemClock.uptimeMillis() + 8000;
        MAIN.postDelayed(service.mcpRetry, 250);
    }
    static void cancelMcp() {
        mcpDeadline = 0;
        companionPending = false;
        if (instance != null) {
            MAIN.removeCallbacks(instance.mcpRetry);
            MAIN.removeCallbacks(instance.launchTelegram);
        }
    }
    private void failMcp(String reason) {
        cancelMcp();
        mcpLog += "\nОШИБКА: " + reason;
        ResidentService.report(reason);
        // Return only from the two apps the user explicitly asked this service to control.
        AccessibilityNodeInfo root = getRootInActiveWindow();
        boolean ownFlow = false;
        if (root != null) {
            try {
                CharSequence pkg = root.getPackageName();
                ownFlow = MCP.contentEquals(pkg == null ? "" : pkg) || "com.oddsouls.dasha".contentEquals(pkg == null ? "" : pkg);
            } finally { root.recycle(); }
        }
        if (ownFlow) {
            Intent i = new Intent(this, MainActivity.class);
            i.setAction("com.oddsouls.dasha.SHOW_MCP_RESULT");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            try { startActivity(i); } catch (Exception ignored) {}
        }
    }
    private boolean matches(AccessibilityNodeInfo node, boolean start) {
        return node.isVisibleToUser() && (matchesText(node.getText(), start) || matchesText(node.getContentDescription(), start));
    }
    private boolean matchesText(CharSequence value, boolean start) {
        if (value == null) return false;
        String t = value.toString().trim().toLowerCase(java.util.Locale.ROOT);
        return start ? t.equals("start server") || t.equals("start mcp server") || t.equals("запустить сервер")
            : t.equals("stop server") || t.equals("stop mcp server") || t.equals("остановить сервер");
    }
    private boolean hasLabel(AccessibilityNodeInfo node, boolean start) {
        if (matches(node, start)) return true;
        for (int j = 0; j < node.getChildCount(); j++) {
            AccessibilityNodeInfo child = node.getChild(j);
            if (child == null) continue;
            try { if (hasLabel(child, start)) return true; } finally { child.recycle(); }
        }
        return false;
    }
    private boolean clickStart(AccessibilityNodeInfo node) {
        if (matches(node, true)) {
            AccessibilityNodeInfo candidate = AccessibilityNodeInfo.obtain(node);
            for (int depth = 0; candidate != null && depth < 5; depth++) {
                if (candidate.isClickable() && candidate.isEnabled() && candidate.isVisibleToUser()
                    && MCP.contentEquals(candidate.getPackageName() == null ? "" : candidate.getPackageName())
                    && !hasLabel(candidate, false)) {
                    boolean clicked = candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                    candidate.recycle();
                    return clicked;
                }
                AccessibilityNodeInfo parent = candidate.getParent();
                candidate.recycle();
                candidate = parent;
            }
            if (candidate != null) candidate.recycle();
        }
        for (int j = 0; j < node.getChildCount(); j++) {
            AccessibilityNodeInfo child = node.getChild(j);
            if (child == null) continue;
            try { if (clickStart(child)) return true; } finally { child.recycle(); }
        }
        return false;
    }
    static boolean available() { return instance != null; }
    static VoiceLaunchService connected() { return instance; }
    static boolean requestDisable() {
        VoiceLaunchService service = instance;
        if (service == null) return false;
        try {
            cancel();
            cancelMcp();
            service.disableSelf();
            return true;
        } catch (SecurityException denied) {
            return false;
        }
    }
    static org.json.JSONObject nativeCompanion(String operation, org.json.JSONObject arguments) throws Exception {
        return NativeCompanionActions.run(instance, operation, arguments);
    }
    static org.json.JSONObject captureNativeScreenshot() throws Exception {
        return NativeScreenshot.capture(instance);
    }
    static void arm(boolean both) {
        ResidentService.report("Проверяю голос ChatGPT…");
        followWithMcp = both;
        mcpLog = "Проверяю голос ChatGPT.";
        VoiceLaunchService service = instance;
        if (service == null) return;
        voiceAttempts = 0;
        deadline = SystemClock.uptimeMillis() + 15000;
        MAIN.removeCallbacks(service.retry);
        MAIN.postDelayed(service.retry, 250);
    }
    static void cancel() {
        followWithMcp = false;
        deadline = 0;
        VoiceLaunchService service = instance;
        if (service != null) MAIN.removeCallbacks(service.retry);
    }
    @Override protected void onServiceConnected() { instance = this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (android.os.Build.VERSION.SDK_INT >= 34 && CHATGPT.equals(String.valueOf(event.getPackageName()))
                && ChargeCaptureService.tree != null) ChargeCaptureService.tree.changed();
        if (deadline > SystemClock.uptimeMillis() && ModeTile.usesAccessibility(this) && CHATGPT.contentEquals(event.getPackageName() == null ? "" : event.getPackageName())) {
            if (voiceAlreadyActive()) finishVoice(true);
        }
    }
    @Override public void onInterrupt() { cancel(); cancelMcp(); }
    @Override public void onDestroy() {
        if (android.os.Build.VERSION.SDK_INT >= 34 && instance == this && ChargeCaptureService.tree != null)
            ChargeCaptureService.finishTest(this, "Android отключил Accessibility Даши.");
        cancel();
        cancelMcp();
        hidePocketMask();
        instance = null;
        super.onDestroy();
    }

    static boolean isPocketMaskVisible() {
        VoiceLaunchService service = instance;
        return service != null && service.pocketMask != null;
    }

    static void setPocketMask(boolean visible) {
        VoiceLaunchService service = instance;
        if (service == null) return;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            MAIN.post(() -> setPocketMask(visible));
            return;
        }
        if (visible) service.showPocketMask(); else service.hidePocketMask();
    }

    private void showPocketMask() {
        if (pocketMask != null || !ResidentService.isPocketActive()) return;
        android.app.KeyguardManager keyguard = getSystemService(android.app.KeyguardManager.class);
        // Never place a mask over secure keyguard or change authentication settings.
        if (keyguard == null || keyguard.isKeyguardLocked() || keyguard.isDeviceLocked()) return;
        android.view.WindowManager manager = getSystemService(android.view.WindowManager.class);
        if (manager == null) return;
        android.view.View mask = new android.view.View(this);
        mask.setBackgroundColor(android.graphics.Color.BLACK);
        mask.setContentDescription("Чёрный экран карманного режима. Долгое нажатие завершает режим.");
        mask.setClickable(true);
        mask.setOnLongClickListener(view -> {
            ResidentService.stopPocket(this);
            return true;
        });
        android.view.WindowManager.LayoutParams params = new android.view.WindowManager.LayoutParams(
                android.view.WindowManager.LayoutParams.MATCH_PARENT,
                android.view.WindowManager.LayoutParams.MATCH_PARENT,
                android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                android.graphics.PixelFormat.OPAQUE);
        params.screenBrightness = 0.01f;
        params.setTitle("Dasha pocket mask");
        try { manager.addView(mask, params); pocketMask = mask; }
        catch (RuntimeException ignored) { pocketMask = null; }
    }

    private void hidePocketMask() {
        android.view.View mask = pocketMask;
        pocketMask = null;
        if (mask == null) return;
        android.view.WindowManager manager = getSystemService(android.view.WindowManager.class);
        if (manager != null) {
            try { manager.removeViewImmediate(mask); } catch (RuntimeException ignored) {}
        }
    }

    private boolean attempt() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) return false;
        try {
            if (!CHATGPT.contentEquals(root.getPackageName() == null ? "" : root.getPackageName())) return false;
            return findAndClick(root);
        } finally { root.recycle(); }
    }
    private boolean findAndClick(AccessibilityNodeInfo node) {
        CharSequence desc = node.getContentDescription();
        if (node.isVisibleToUser() && desc != null &&
            ("Start a voice conversation".contentEquals(desc) ||
             "Начать голосовой разговор".contentEquals(desc) ||
             "Начать голосовую беседу".contentEquals(desc))) {
            AccessibilityNodeInfo candidate = AccessibilityNodeInfo.obtain(node);
            for (int depth = 0; candidate != null && depth < 5; depth++) {
                if (candidate.isClickable() && candidate.isEnabled() && candidate.isVisibleToUser()) {
                    boolean clicked = candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK);
                    candidate.recycle();
                    return clicked;
                }
                AccessibilityNodeInfo parent = candidate.getParent();
                candidate.recycle();
                candidate = parent;
            }
            if (candidate != null) candidate.recycle();
        }
        for (int index = 0; index < node.getChildCount(); index++) {
            AccessibilityNodeInfo child = node.getChild(index);
            if (child == null) continue;
            try { if (findAndClick(child)) return true; }
            finally { child.recycle(); }
        }
        return false;
    }
}
