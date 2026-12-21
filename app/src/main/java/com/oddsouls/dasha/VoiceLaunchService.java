package com.oddsouls.dasha;

import android.accessibilityservice.AccessibilityService;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

public final class VoiceLaunchService extends AccessibilityService {
    private static final String CHATGPT = "com.openai.chatgpt";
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
    @Override public void onInterrupt() { cancel(); }
    @Override public void onDestroy() { cancel(); instance = null; super.onDestroy(); }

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
