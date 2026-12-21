package com.oddsouls.dasha;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

public final class VoiceLaunchService extends AccessibilityService {
    private static final String CHATGPT = "com.openai.chatgpt";
    private static final String MCP = "com.danielealbano.androidremotecontrolmcp";
    private static long mcpDeadline;
    private static boolean mcpClicked;
    private static String mcpLog = "";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile VoiceLaunchService instance;
    private static volatile long deadline;
    private final Runnable retry = new Runnable() {
        public void run() {
            if (SystemClock.uptimeMillis() >= deadline) { deadline = 0; return; }
            if (attempt()) { deadline = 0; return; }
            MAIN.postDelayed(this, 250);
        }
    };

    private final Runnable mcpRetry = new Runnable() {
        public void run() {
            if (mcpDeadline == 0) return;
            if (SystemClock.uptimeMillis() >= mcpDeadline) {
                failMcp(mcpClicked ? "Не подтверждён запуск MCP: кнопка Stop Server не появилась." : "Не найдена кнопка Start Server.");
                return;
            }
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null) {
                try {
                    if (MCP.contentEquals(root.getPackageName() == null ? "" : root.getPackageName())) {
                        if (hasLabel(root, false)) {
                            mcpLog += "\n3. Интерфейс MCP подтверждает запущенный сервер (Stop Server).";
                            mcpDeadline = 0;
                            mcpLog += "\n4. Передаю управление голосовому ChatGPT.";
                            if (voiceAlreadyActive()) { mcpLog += "\\nГолосовой экран ChatGPT уже активен; повторный запуск пропущен."; return; }
                            arm();
                            try {
                                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://chatgpt.com/voice"));
                                i.setPackage(CHATGPT);
                                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                startActivity(i);
                            } catch (Exception e) {
                                cancel();
                                failMcp("ChatGPT: " + e);
                            }
                            return;
                        }
                        if (!mcpClicked && clickStart(root)) {
                            mcpClicked = true;
                            mcpLog += "\n2. Нажата кнопка Start Server. Ожидаю подтверждения.";
                        }
                    }
                } finally { root.recycle(); }
            }
            MAIN.postDelayed(this, 350);
        }
    };
    static boolean voiceAlreadyActive() {
        VoiceLaunchService service = instance;
        if (service == null) return false;
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) return false;
        try {
            CharSequence pkg = root.getPackageName();
            if (!CHATGPT.contentEquals(pkg == null ? "" : pkg)) return false;
            // If the voice-start control is absent, the foreground ChatGPT screen
            // may already be a voice session; do not claim certainty.
            return !service.hasVoiceStart(root);
        } finally { root.recycle(); }
    }
    private boolean hasVoiceStart(AccessibilityNodeInfo node) {
        CharSequence desc = node.getContentDescription();
        if (desc != null && ("Start a voice conversation".contentEquals(desc)
            || "Начать голосовой разговор".contentEquals(desc)
            || "Начать голосовую беседу".contentEquals(desc))) return true;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try { if (hasVoiceStart(child)) return true; }
            finally { child.recycle(); }
        }
        return false;
    }
    static String mcpLog() { return mcpLog; }
    static boolean mcpBusy() { return mcpDeadline > 0; }
    static void armMcp() {
        VoiceLaunchService service = instance;
        if (service == null) return;
        cancel();
        MAIN.removeCallbacks(service.mcpRetry);
        mcpLog = "1. Открываю Android Remote Control MCP; Shizuku не нужен.";
        mcpClicked = false;
        mcpDeadline = SystemClock.uptimeMillis() + 30000;
        MAIN.postDelayed(service.mcpRetry, 350);
    }
    static void cancelMcp() {
        mcpDeadline = 0;
        if (instance != null) MAIN.removeCallbacks(instance.mcpRetry);
    }
    private void failMcp(String reason) {
        cancelMcp();
        mcpLog += "\nОШИБКА: " + reason;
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
    static void arm() {
        VoiceLaunchService service = instance;
        if (service == null) return;
        deadline = SystemClock.uptimeMillis() + 12000;
        MAIN.removeCallbacks(service.retry);
        MAIN.postDelayed(service.retry, 250);
    }
    static void cancel() {
        deadline = 0;
        VoiceLaunchService service = instance;
        if (service != null) MAIN.removeCallbacks(service.retry);
    }
    @Override protected void onServiceConnected() { instance = this; }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (deadline > SystemClock.uptimeMillis() && CHATGPT.contentEquals(event.getPackageName() == null ? "" : event.getPackageName())) {
            MAIN.removeCallbacks(retry);
            MAIN.postDelayed(retry, 150);
        }
    }
    @Override public void onInterrupt() { cancel(); cancelMcp(); }
    @Override public void onDestroy() { cancel(); cancelMcp(); instance = null; super.onDestroy(); }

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
