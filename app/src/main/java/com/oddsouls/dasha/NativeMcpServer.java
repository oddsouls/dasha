package com.oddsouls.dasha;

import android.content.Context;
import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Experimental stateless legacy MCP HTTP transport. Local-only, read-only first
 * milestone; remote ChatGPT compatibility is intentionally not claimed.
 */
final class NativeMcpServer implements AutoCloseable {
    static final int PORT = 8765;
    private static final String VERSION = "2025-11-25";
    private static final int MAX_BODY = 32768;
    private final Context context;
    private final ProximityMonitor proximity;
    private final byte[] authorization;
    private volatile ServerSocket listener;
    private volatile Socket active;

    NativeMcpServer(Context context, ProximityMonitor proximity, String token) {
        if (token == null || !token.matches("[a-f0-9]{64}")) {
            throw new IllegalArgumentException("Expected a random 256-bit pairing token");
        }
        this.context = context.getApplicationContext();
        this.proximity = proximity;
        this.authorization = ("Bearer " + token).getBytes(StandardCharsets.US_ASCII);
    }

    /** Call on a worker thread; readiness means a socket successfully bound. */
    synchronized void start() throws IOException {
        if (isListening()) return;
        ServerSocket server = new ServerSocket();
        try {
            server.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORT), 8);
        } catch (IOException e) {
            server.close();
            throw e;
        }
        listener = server;
        Thread worker = new Thread(() -> serve(server), "DashaNativeMcp");
        worker.setDaemon(true);
        worker.start();
    }

    boolean isListening() {
        ServerSocket s = listener;
        return s != null && s.isBound() && !s.isClosed();
    }

    private void serve(ServerSocket server) {
        try {
            while (!server.isClosed()) {
                try (Socket client = server.accept()) {
                    synchronized (this) {
                        if (listener != server || server.isClosed()) return;
                        active = client;
                    }
                    client.setSoTimeout(1800);
                    handle(client);
                } catch (IOException | RuntimeException ignored) {
                    // Do not log request content, tokens, or app data.
                } finally {
                    synchronized (this) {
                        if (listener == server) active = null;
                    }
                }
            }
        } finally {
            try { server.close(); } catch (IOException ignored) {}
            synchronized (this) {
                if (listener == server) { listener = null; active = null; }
            }
        }
    }

    private static String line(BufferedInputStream input, int limit, long deadline) throws IOException {
        StringBuilder text = new StringBuilder();
        while (text.length() <= limit) {
            if (SystemClock.elapsedRealtime() > deadline) throw new IOException("Timeout");
            int b = input.read();
            if (b < 0) throw new IOException("Unexpected EOF");
            if (b == 13) {
                if (input.read() != 10) throw new IOException("Invalid line ending");
                return text.toString();
            }
            if (b < 32 || b > 126) throw new IOException("Invalid HTTP header");
            text.append((char) b);
        }
        throw new IOException("Header limit");
    }

    private void handle(Socket client) throws IOException {
        long deadline = SystemClock.elapsedRealtime() + 4000;
        BufferedInputStream input = new BufferedInputStream(client.getInputStream());
        OutputStream output = client.getOutputStream();
        String request = line(input, 256, deadline);
        Map<String, String> headers = new HashMap<>();
        int count = 0;
        for (;;) {
            String entry = line(input, 2048, deadline);
            if (entry.isEmpty()) break;
            if (++count > 32) throw new IOException("Too many headers");
            int colon = entry.indexOf(':');
            if (colon < 1) throw new IOException("Invalid header");
            String key = entry.substring(0, colon).toLowerCase(Locale.ROOT);
            if (!key.matches("[a-z0-9-]+")) throw new IOException("Invalid header name");
            if (headers.put(key, entry.substring(colon + 1).trim()) != null) {
                throw new IOException("Duplicate header");
            }
        }
        String host = headers.get("host");
        if (!(("127.0.0.1:" + PORT).equals(host) || ("localhost:" + PORT).equalsIgnoreCase(host))
                || headers.containsKey("origin")) {
            respond(output, 403, "Forbidden", null); return;
        }
        String auth = headers.get("authorization");
        if (auth == null || !MessageDigest.isEqual(authorization, auth.getBytes(StandardCharsets.US_ASCII))) {
            respond(output, 401, "Unauthorized", null); return;
        }
        if ("GET /mcp HTTP/1.1".equals(request) || "DELETE /mcp HTTP/1.1".equals(request)) {
            respond(output, 405, "Method Not Allowed", null); return;
        }
        if (!"POST /mcp HTTP/1.1".equals(request)) {
            respond(output, 404, "Not Found", null); return;
        }
        if (headers.containsKey("transfer-encoding") || headers.containsKey("content-encoding")) {
            respond(output, 400, "Bad Request", null); return;
        }
        String type = headers.get("content-type");
        if (type == null || !"application/json".equalsIgnoreCase(type.split(";", 2)[0].trim())) {
            respond(output, 415, "Unsupported Media Type", null); return;
        }
        int size;
        try { size = Integer.parseInt(headers.get("content-length")); }
        catch (RuntimeException e) { respond(output, 400, "Bad Request", null); return; }
        if (size <= 0 || size > MAX_BODY) {
            respond(output, 413, "Payload Too Large", null); return;
        }
        byte[] body = new byte[size];
        int offset = 0;
        while (offset < size) {
            if (SystemClock.elapsedRealtime() > deadline) throw new IOException("Timeout");
            int n = input.read(body, offset, size - offset);
            if (n < 0) throw new IOException("Unexpected EOF");
            offset += n;
        }
        try {
            JSONObject result;
            JSONObject requestJson;
            try {
                requestJson = new JSONObject(new String(body, StandardCharsets.UTF_8));
            } catch (JSONException e) {
                respond(output, 200, "OK", error(JSONObject.NULL, -32700, "Invalid JSON"));
                return;
            }
            try {
                result = dispatch(requestJson);
            } catch (JSONException | RuntimeException e) {
                result = error(requestJson.opt("id") == null ? JSONObject.NULL : requestJson.opt("id"),
                        -32603, "MCP request processing failed", new JSONObject()
                                .put("stage", "dispatch").put("code", "INTERNAL_ERROR")
                                .put("retryable", false).put("exceptionType", e.getClass().getSimpleName())
                                .put("recovery", "Check server diagnostics and request format"));
            }
            if (result == null) respond(output, 202, "Accepted", null);
            else respond(output, 200, "OK", result);
        } catch (JSONException e) {
            respond(output, 500, "Internal Server Error", null);
        }
    }

    private JSONObject dispatch(JSONObject request) throws JSONException {
        Object id = request.opt("id");
        String method = request.optString("method", "");
        if (!"2.0".equals(request.optString("jsonrpc")) || method.isEmpty()
                || (id != null && !(id instanceof String) && !(id instanceof Number))) {
            return error(JSONObject.NULL, -32600, "Invalid Request");
        }
        if (id == null) return null; // notifications receive HTTP 202
        JSONObject params = request.optJSONObject("params");
        switch (method) {
            case "initialize":
                String version = params == null ? "" : params.optString("protocolVersion");
                if (!"2025-03-26".equals(version) && !"2025-06-18".equals(version)
                        && !VERSION.equals(version)) version = VERSION;
                return success(id, new JSONObject()
                        .put("protocolVersion", version)
                        .put("capabilities", new JSONObject().put("tools", new JSONObject()))
                        .put("serverInfo", new JSONObject().put("name", "Dasha-local").put("version", "0.1")));
            case "ping":
                return success(id, new JSONObject());
            case "tools/list":
                return success(id, new JSONObject().put("tools", new JSONArray()
                        .put(readOnlyTool("get_device_status", "Read display, lock, proximity, pocket-mode, battery and phone clock."))
                        .put(readOnlyTool("get_current_time", "Read the phone clock, time zone, UTC offset and Unix timestamp."))
                        .put(readOnlyTool("get_battery_status", "Read battery charge, current, voltage and net battery power."))
                        .put(readOnlyTool("get_screenshot", "Capture a fresh screenshot when unlocked and Android permits."))
                        .put(companionTool("open_companion", "Open the authorized Gemini or Telegram app.", false, false))
                        .put(companionTool("get_companion_ui", "Read the visible authorized companion UI.", false, false))
                        .put(companionTool("open_saved_messages", "Navigate to Telegram Saved Messages; verify before sending.", false, false))
                        .put(companionTool("prepare_companion_message", "Prepare and verify an exact draft without overwriting existing drafts.", true, false))
                        .put(companionTool("send_companion_message", "Click Send only once for a verified draft; use a stable unique request ID. Verify result separately.", true, true))));
            case "tools/call":
                String operation = params == null ? "" : params.optString("name");
                if (isCompanionOperation(operation)) {
                    JSONObject arguments = params.optJSONObject("arguments");
                    if (arguments == null) return error(id, -32602, "Missing companion arguments");
                    try {
                        JSONObject result = VoiceLaunchService.nativeCompanion(operation, arguments);
                        return success(id, toolResult(result, !result.optBoolean("ok")));
                    } catch (Exception e) {
                        if (e instanceof InterruptedException) Thread.currentThread().interrupt();
                        return success(id, toolResult(new JSONObject().put("operation", operation)
                                .put("stage", "companion_action").put("code", "ACTION_ERROR")
                                .put("attempts", 1).put("exceptionType", e.getClass().getSimpleName())
                                .put("recovery", "Inspect visible UI. Never repeat a potentially sent message blindly."), true));
                    }
                }
                if (!"get_device_status".equals(operation) && !"get_current_time".equals(operation)
                        && !"get_battery_status".equals(operation) && !"get_screenshot".equals(operation)) {
                    return error(id, -32602, "Unknown tool");
                }
                JSONObject args = params.optJSONObject("arguments");
                if (params.has("arguments") && (args == null || args.length() != 0)) {
                    return error(id, -32602, "Expected empty arguments");
                }
                if ("get_screenshot".equals(operation)) {
                    try { return success(id, VoiceLaunchService.captureNativeScreenshot()); }
                    catch (Exception e) {
                        if (e instanceof InterruptedException) Thread.currentThread().interrupt();
                        return success(id, toolResult(new JSONObject().put("operation", operation)
                                .put("stage", "android_capture").put("code", "SCREENSHOT_FAILED")
                                .put("attempts", 1).put("exceptionType", e.getClass().getSimpleName())
                                .put("recovery", "Check accessibility, unlocked state and capture permission."), true));
                    }
                }
                return success(id, readWithRetry(operation));
            default:
                return error(id, -32601, "Method not found");
        }
    }

    /** Retry only safe read-only diagnostics; do not extend this to sending or editing. */
    private static boolean isCompanionOperation(String name) {
        return "open_companion".equals(name) || "get_companion_ui".equals(name)
                || "open_saved_messages".equals(name) || "prepare_companion_message".equals(name)
                || "send_companion_message".equals(name);
    }

    private static JSONObject companionTool(String name, String description, boolean text, boolean requestId) throws JSONException {
        JSONObject properties = new JSONObject().put("app", new JSONObject().put("type", "string")
                .put("enum", new JSONArray().put("gemini").put("telegram")));
        JSONArray required = new JSONArray().put("app");
        if (text) {
            properties.put("text", new JSONObject().put("type", "string").put("maxLength", 4000));
            required.put("text");
        }
        if (requestId) {
            properties.put("requestId", new JSONObject().put("type", "string")
                    .put("pattern", "^[A-Za-z0-9_-]{16,80}$"));
            required.put("requestId");
        }
        return new JSONObject().put("name", name).put("description", description)
                .put("inputSchema", new JSONObject().put("type", "object").put("properties", properties)
                        .put("required", required).put("additionalProperties", false))
                .put("annotations", new JSONObject().put("readOnlyHint", "get_companion_ui".equals(name)));
    }

    private static JSONObject readOnlyTool(String name, String description) throws JSONException {
        return new JSONObject().put("name", name).put("description", description)
                .put("inputSchema", new JSONObject().put("type", "object")
                        .put("properties", new JSONObject()).put("additionalProperties", false))
                .put("annotations", new JSONObject().put("readOnlyHint", true));
    }

    private JSONObject readWithRetry(String operation) throws JSONException {
        long started = SystemClock.elapsedRealtime();
        Exception last = null;
        int attempts = 0;
        boolean retryable = true;
        for (int i = 1; i <= 3; i++) {
            attempts = i;
            try {
                JSONObject status;
                if ("get_current_time".equals(operation)) status = DeviceStatus.timeStatus(System.currentTimeMillis());
                else if ("get_battery_status".equals(operation)) status = DeviceStatus.batteryStatus(context);
                else status = DeviceStatus.read(context, proximity);
                status.put("attempts", attempts);
                status.put("elapsedMs", SystemClock.elapsedRealtime() - started);
                return toolResult(status, false);
            } catch (SecurityException | IllegalArgumentException e) {
                retryable = false;
                last = e;
                break;
            } catch (JSONException | RuntimeException e) {
                last = e;
                if (i < 3) SystemClock.sleep(120L * i);
            }
        }
        String recovery = retryable
                ? "Check the relevant Android system service and Dasha's resident service; retry the read."
                : "Check Android permissions and request parameters before retrying.";
        JSONObject details = new JSONObject().put("operation", operation)
                .put("stage", "read_android_status")
                .put("code", retryable ? "STATUS_READ_FAILED" : "STATUS_ACCESS_DENIED")
                .put("attempts", attempts).put("retryable", retryable)
                .put("elapsedMs", SystemClock.elapsedRealtime() - started)
                .put("exceptionType", last == null ? "unknown" : last.getClass().getSimpleName())
                .put("message", "The requested phone diagnostic could not be collected.")
                .put("recovery", recovery);
        return toolResult(details, true);
    }

    private static JSONObject toolResult(JSONObject value, boolean failed) throws JSONException {
        return new JSONObject().put("isError", failed)
                .put("content", new JSONArray()
                        .put(new JSONObject().put("type", "text").put("text", value.toString())));
    }

    private static JSONObject success(Object id, JSONObject result) throws JSONException {
        return new JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result);
    }

    private static JSONObject error(Object id, int code, String message) throws JSONException {
        return error(id, code, message, null);
    }

    private static JSONObject error(Object id, int code, String message, JSONObject details) throws JSONException {
        JSONObject detail = new JSONObject().put("code", code).put("message", message);
        if (details != null) detail.put("data", details);
        return new JSONObject().put("jsonrpc", "2.0").put("id", id).put("error", detail);
    }

    private static void respond(OutputStream output, int status, String reason, JSONObject json)
            throws IOException {
        byte[] body = json == null ? new byte[0] : json.toString().getBytes(StandardCharsets.UTF_8);
        String headers = "HTTP/1.1 " + status + " " + reason + "\r\n"
                + "Connection: close\r\nCache-Control: no-store\r\n"
                + (status == 401 ? "WWW-Authenticate: Bearer\r\n" : "")
                + (status == 405 ? "Allow: POST\r\n" : "")
                + (json == null ? "" : "Content-Type: application/json\r\n")
                + "Content-Length: " + body.length + "\r\n\r\n";
        output.write(headers.getBytes(StandardCharsets.US_ASCII));
        output.write(body);
        output.flush();
    }

    @Override public synchronized void close() {
        ServerSocket server = listener;
        listener = null;
        if (server != null) try { server.close(); } catch (IOException ignored) {}
        Socket client = active;
        active = null;
        if (client != null) try { client.close(); } catch (IOException ignored) {}
    }
}
