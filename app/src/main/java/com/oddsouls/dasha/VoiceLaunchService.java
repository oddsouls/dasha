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
    private static int mcpAttempts;
    private static int voiceAttempts;
    private static boolean mcpVerified;
    private static String mcpLog = "";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile VoiceLaunchService instance;
    private static volatile long deadline;
    private final Runnable retry = new Runnable() {
        public void run() {
            if (voiceAlreadyActive()) { deadline = 0; mcpLog += "\nVoice mode confirmed."; return; }
            if (SystemClock.uptimeMillis() >= deadline || voiceAttempts >= 5) { deadline = 0; mcpLog += "\nERROR: voice mode not confirmed after five attempts."; return; }
            if (attempt()) { voiceAttempts++; mcpLog += "\nVoice activation requested (" + voiceAttempts + "/5)."; }
            MAIN.postDelayed(this, 600);
        }
    };

    // Only one Android app can be foreground. Once the Start Server action is
    // dispatched, AAR runs its own background service and voice starts independently.
    private final Runnable mcpRetry = new Runnable() {
        public void run() {
            if (mcpDeadline == 0) return;
            if (mcpClicked) {
                AccessibilityNodeInfo check = getRootInActiveWindow();
                if (check != null) {
                    try { if (MCP.contentEquals(String.valueOf(check.getPackageName())) && hasLabel(check, false)) { mcpVerified = true; handoffVoice("MCP running confirmed by Stop Server control."); return; } }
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
                            mcpVerified = true;
                            handoffVoice("MCP already running (Stop Server visible).");
                            return;
                        }
                        if (mcpAttempts >= 5) { failMcp("MCP start failed after five attempts."); return; }
                        if (clickStart(root)) {
                            mcpAttempts++;
                            mcpClicked = true;
                            mcpLog += "\nStart Server clicked. Voice handoff scheduled.";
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

    private void handoffVoice(String reason) {
        cancelMcp();
        mcpLog += "\n" + reason;
        if (!mcpVerified) { failMcp("MCP not confirmed; voice launch blocked."); return; }
        if (voiceAlreadyActive()) {
            mcpLog += "\nVoice conversation already visible.";
            return;
        }
        AccessibilityNodeInfo root = getRootInActiveWindow();
        boolean ownFlow = false;
        if (root != null) {
            try {
                CharSequence pkg = root.getPackageName();
                ownFlow = MCP.contentEquals(pkg == null ? "" : pkg)
                        || "com.oddsouls.dasha".contentEquals(pkg == null ? "" : pkg)
                        || CHATGPT.contentEquals(pkg == null ? "" : pkg);
            } finally { root.recycle(); }
        }
        if (!ownFlow) {
            mcpLog += "\nVoice handoff skipped: user has left the launch flow.";
            return;
        }
        arm();
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("https://chatgpt.com/voice"));
            i.setPackage(CHATGPT);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
            mcpLog += "\nChatGPT voice request sent.";
        } catch (Exception e) {
            cancel();
            failMcp("ChatGPT: " + e);
        }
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
    static boolean mcpBusy() { return mcpDeadline > 0; }
    static void armMcp() {
        VoiceLaunchService service = instance;
        if (service == null) return;
        cancel();
        MAIN.removeCallbacks(service.mcpRetry);
        mcpLog = "1. Открываю Android Remote Control MCP; Shizuku не нужен.";
        mcpClicked = false;
        mcpVerified = false;
        mcpAttempts = 0;
        voiceAttempts = 0;
        mcpDeadline = SystemClock.uptimeMillis() + 8000;
        MAIN.postDelayed(service.mcpRetry, 250);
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
        voiceAttempts = 0;
        deadline = SystemClock.uptimeMillis() + 15000;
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
