package com.oddsouls.dasha;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.accessibility.AccessibilityNodeInfo;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * First companion workflow: explicit owner-authorized operations, restricted to
 * Gemini and Telegram Saved Messages; no unrestricted device or credential access.
 */
final class NativeCompanionActions {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final String TELEGRAM = "org.telegram.messenger";
    private static final String GEMINI = "com.google.android.apps.bard";
    private static final String GEMINI_UI = "com.google.android.googlequicksearchbox";
    private static final int NODE_LIMIT = 800;

    static JSONObject run(AccessibilityService service, String operation, JSONObject args) throws Exception {
        if (service == null) return fail(operation, "accessibility", "ACCESSIBILITY_UNAVAILABLE", "Enable Dasha accessibility.");
        FutureTask<JSONObject> task = new FutureTask<>(() -> runMain(service, operation, args));
        MAIN.post(task);
        try {
            return task.get(5, TimeUnit.SECONDS);
        } catch (java.util.concurrent.TimeoutException e) {
            boolean cancelled = task.cancel(false);
            return fail(operation, "main_thread", "TIMEOUT_RESULT_UNKNOWN",
                    "Read the current app state before repeating an action. Cancellation: " + cancelled);
        }
    }

    private static JSONObject runMain(AccessibilityService service, String operation, JSONObject args) throws Exception {
        KeyguardManager keyguard = service.getSystemService(KeyguardManager.class);
        if (keyguard == null || keyguard.isKeyguardLocked() || keyguard.isDeviceLocked())
            return fail(operation, "authorization", "KEYGUARD_LOCKED", "Unlock the phone normally.");
        String app = args.optString("app");
        String pkg = "gemini".equals(app) ? GEMINI : "telegram".equals(app) ? TELEGRAM : null;
        if (pkg == null) return fail(operation, "validation", "UNKNOWN_APP", "Choose gemini or telegram.");
        if ("open_companion".equals(operation)) {
            Intent intent = service.getPackageManager().getLaunchIntentForPackage(pkg);
            if (intent == null) return fail(operation, "launch", "APP_NOT_AVAILABLE", "Install the requested companion app.");
            try {
                service.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                return ok(operation, "launch_requested", "Check the visible companion UI before further actions.");
            } catch (RuntimeException e) {
                return fail(operation, "launch", "APP_LAUNCH_FAILED", e.getClass().getSimpleName());
            }
        }
        AccessibilityNodeInfo root = service.getRootInActiveWindow();
        if (root == null) return fail(operation, "screen", "NO_ACTIVE_WINDOW", "Open the companion app and retry.");
        ArrayList<AccessibilityNodeInfo> nodes = new ArrayList<>();
        try {
            String actual = String.valueOf(root.getPackageName());
            if (!pkg.equals(actual) && !(GEMINI.equals(pkg) && GEMINI_UI.equals(actual)))
                return fail(operation, "screen", "WRONG_FOREGROUND_APP", "Open the requested app first.");
            collect(root, nodes, 0);
            if (nodes.size() >= NODE_LIMIT)
                return fail(operation, "screen", "UI_LIMIT", "Open a simpler screen and retry.");
            for (AccessibilityNodeInfo node : nodes) {
                if (node.isVisibleToUser() && node.isPassword())
                    return fail(operation, "authorization", "SENSITIVE_WINDOW", "Leave authentication screens first.");
            }
            if ("get_companion_ui".equals(operation)) {
                JSONArray list = new JSONArray();
                for (AccessibilityNodeInfo node : nodes) {
                    if (!node.isVisibleToUser()) continue;
                    String text = string(node.getText()), desc = string(node.getContentDescription());
                    if (text.isEmpty() && desc.isEmpty() && !node.isEditable()) continue;
                    list.put(new JSONObject().put("text", truncate(text)).put("description", truncate(desc))
                            .put("resourceId", string(node.getViewIdResourceName()))
                            .put("editable", node.isEditable()).put("clickable", node.isClickable()));
                }
                return new JSONObject().put("operation", operation).put("ok", true).put("foregroundPackage", actual)
                        .put("savedMessagesVerified", TELEGRAM.equals(pkg) && savedMessages(nodes))
                        .put("nodes", list);
            }
            if ("open_saved_messages".equals(operation)) {
                if (!TELEGRAM.equals(pkg))
                    return fail(operation, "validation", "WRONG_APP", "Saved Messages belongs to Telegram.");
                if (savedMessages(nodes)) return ok(operation, "verified", "Saved Messages is open.");
                AccessibilityNodeInfo item = uniqueLabel(nodes, "Избранное", "Saved Messages");
                if (item == null)
                    return fail(operation, "navigation", "SAVED_MESSAGES_NOT_UNIQUE",
                            "Open Telegram's menu and select exactly Saved Messages.");
                if (!click(item)) return fail(operation, "navigation", "CLICK_FAILED", "Open Saved Messages manually or retry after checking the UI.");
                return ok(operation, "navigation_requested", "Read the UI and verify the destination before sending.");
            }
            boolean saved = !TELEGRAM.equals(pkg) || savedMessages(nodes);
            if (!saved) return fail(operation, "destination", "SAVED_MESSAGES_NOT_VERIFIED", "Open Telegram Saved Messages, not another chat.");
            AccessibilityNodeInfo composer = composer(nodes, pkg);
            if (composer == null) return fail(operation, "composer", "COMPOSER_NOT_UNIQUE", "Open the conversation and inspect its editable composer.");
            String expected = args.optString("text");
            if (expected.isEmpty() || expected.length() > 4000)
                return fail(operation, "validation", "INVALID_TEXT", "Provide 1 to 4000 characters.");
            String existing = string(composer.getText());
            if ("prepare_companion_message".equals(operation)) {
                if (expected.equals(existing)) return ok(operation, "draft_already_matches", "Draft already contains the requested text.");
                if (!existing.isEmpty() && !composer.isShowingHintText())
                    return fail(operation, "composer", "DRAFT_EXISTS", "Existing draft will not be overwritten.");
                Bundle value = new Bundle();
                value.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, expected);
                if (!composer.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, value))
                    return fail(operation, "composer", "SET_TEXT_FAILED", "Focus the composer and inspect the UI.");
                if (!composer.refresh() || !expected.equals(string(composer.getText())))
                    return fail(operation, "composer", "DRAFT_NOT_VERIFIED", "Read the composer before repeating or sending.");
                return ok(operation, "draft_verified", "Draft matches requested text. It has not been sent.");
            }
            if (!"send_companion_message".equals(operation))
                return fail(operation, "validation", "UNKNOWN_OPERATION", "Choose a documented companion operation.");
            String requestId = args.optString("requestId");
            if (!requestId.matches("[A-Za-z0-9_-]{16,80}"))
                return fail(operation, "validation", "REQUEST_ID_REQUIRED", "Use a stable unique request ID for this message.");
            String fingerprint = hash(app + "\n" + expected);
            SharedPreferences journal = service.getSharedPreferences("mcp_send_journal", Context.MODE_PRIVATE);
            String key = "send_" + requestId;
            String prior = journal.getString(key, null);
            if (prior != null) {
                if (!prior.equals(fingerprint))
                    return fail(operation, "deduplication", "REQUEST_ID_CONFLICT", "Use a new request ID for different content.");
                return fail(operation, "deduplication", "ALREADY_ATTEMPTED",
                        "Send was previously attempted; inspect the conversation instead of repeating it.");
            }
            if (!expected.equals(existing))
                return fail(operation, "composer", "DRAFT_MISMATCH", "Prepare and verify the exact draft before sending.");
            AccessibilityNodeInfo send = uniqueLabel(nodes, "Отправить", "Send", "Отправить сообщение", "Send message");
            if (send == null) return fail(operation, "send", "SEND_CONTROL_NOT_UNIQUE", "Inspect the current UI; do not click ambiguous buttons.");
            if (!journal.edit().putString(key, fingerprint).commit())
                return fail(operation, "deduplication", "JOURNAL_FAILED", "Could not safely persist the send ID.");
            if (!click(send))
                return fail(operation, "send", "SEND_RESULT_UNCERTAIN", "A send was attempted. Read the conversation; do not repeat blindly.");
            return ok(operation, "send_requested_not_verified", "Send clicked once. Verify the outgoing text in the conversation.");
        } finally {
            for (AccessibilityNodeInfo node : nodes) node.recycle();
            root.recycle();
        }
    }

    private static void collect(AccessibilityNodeInfo node, ArrayList<AccessibilityNodeInfo> out, int depth) {
        if (depth > 40 || out.size() >= NODE_LIMIT) return;
        out.add(AccessibilityNodeInfo.obtain(node));
        for (int i = 0; i < node.getChildCount() && out.size() < NODE_LIMIT; i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) continue;
            try { collect(child, out, depth + 1); } finally { child.recycle(); }
        }
    }

    private static boolean savedMessages(ArrayList<AccessibilityNodeInfo> nodes) {
        // Require an explicit action-bar/chat-header resource, not a row or message mentioning Saved Messages.
        for (AccessibilityNodeInfo node : nodes) {
            if (!node.isVisibleToUser()) continue;
            String text = string(node.getText()), id = string(node.getViewIdResourceName()).toLowerCase(java.util.Locale.ROOT);
            if (("Избранное".equals(text) || "Saved Messages".equals(text))
                    && (id.contains("title") || id.contains("header") || id.contains("action_bar"))) return true;
        }
        return false;
    }

    private static AccessibilityNodeInfo composer(ArrayList<AccessibilityNodeInfo> nodes, String pkg) {
        AccessibilityNodeInfo answer = null;
        for (AccessibilityNodeInfo node : nodes) {
            if (!node.isVisibleToUser() || !node.isEditable() || !node.isEnabled() || node.isPassword()) continue;
            String id = string(node.getViewIdResourceName());
            if (GEMINI.equals(pkg) && !id.contains("assistant_robin_input") && !id.contains("composer")) continue;
            if (answer != null) return null;
            answer = node;
        }
        return answer;
    }

    private static AccessibilityNodeInfo uniqueLabel(ArrayList<AccessibilityNodeInfo> nodes, String... labels) {
        AccessibilityNodeInfo result = null;
        for (AccessibilityNodeInfo node : nodes) {
            if (!node.isVisibleToUser() || !node.isEnabled() || node.isPassword()) continue;
            boolean found = false;
            for (String label : labels) {
                found |= label.equals(string(node.getText())) || label.equals(string(node.getContentDescription()));
            }
            if (!found) continue;
            if (result != null) return null;
            result = node;
        }
        return result;
    }

    private static boolean click(AccessibilityNodeInfo input) {
        AccessibilityNodeInfo node = AccessibilityNodeInfo.obtain(input);
        for (int depth = 0; node != null && depth < 5; depth++) {
            if (node.isVisibleToUser() && node.isEnabled() && node.isClickable() && !node.isPassword()) {
                try { return node.performAction(AccessibilityNodeInfo.ACTION_CLICK); }
                finally { node.recycle(); }
            }
            AccessibilityNodeInfo parent = node.getParent();
            node.recycle();
            node = parent;
        }
        if (node != null) node.recycle();
        return false;
    }

    private static String hash(String input) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
        StringBuilder text = new StringBuilder(64);
        for (byte b : digest) text.append(Character.forDigit((b & 255) >>> 4, 16)).append(Character.forDigit(b & 15, 16));
        return text.toString();
    }

    private static String string(CharSequence value) { return value == null ? "" : value.toString(); }
    private static String truncate(String value) { return value.length() > 2000 ? value.substring(0, 2000) : value; }
    private static JSONObject ok(String op, String stage, String detail) throws org.json.JSONException {
        return new JSONObject().put("operation", op).put("ok", true).put("stage", stage).put("detail", detail);
    }
    private static JSONObject fail(String op, String stage, String code, String recovery) throws org.json.JSONException {
        return new JSONObject().put("operation", op).put("ok", false).put("stage", stage)
                .put("code", code).put("attempts", 1).put("recovery", recovery);
    }
}
