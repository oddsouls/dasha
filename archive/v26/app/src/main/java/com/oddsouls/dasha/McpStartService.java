package com.oddsouls.dasha;

import android.os.Binder;
import android.os.Parcel;
import android.os.RemoteException;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.concurrent.TimeUnit;

/** Only fixed launch and status operations are exposed, never an arbitrary shell. */
public final class McpStartService extends Binder {
    static final String DESCRIPTOR = "com.oddsouls.dasha.McpStartService";
    static final int START = FIRST_CALL_TRANSACTION;
    static final int VOICE_STATUS = START + 1;
    static final int MCP_STATUS = START + 2;
    static final int GEMINI_START = START + 3;
    static final int TELEGRAM_START = START + 4;
    private static final String COMPONENT =
        "com.danielealbano.androidremotecontrolmcp/com.danielealbano.androidremotecontrolmcp.services.mcp.AdbServiceTrampolineActivity";

    public McpStartService() { attachInterface(null, DESCRIPTOR); }

    @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
        if (code == START || code == VOICE_STATUS || code == MCP_STATUS
                || code == GEMINI_START || code == TELEGRAM_START) {
            data.enforceInterface(DESCRIPTOR);
            boolean success;
            try {
                if (code == START) success = startServer();
                else if (code == GEMINI_START) success = startCompanion("com.google.android.apps.bard");
                else if (code == TELEGRAM_START) success = startCompanion("org.telegram.messenger");
                else success = running(code == VOICE_STATUS);
            } catch (Exception e) { success = false; }
            reply.writeNoException();
            reply.writeInt(success ? 1 : 0);
            return true;
        }
        if (code == 16777115) {
            if (reply != null) reply.writeNoException();
            System.exit(0);
            return true;
        }
        return super.onTransact(code, data, reply, flags);
    }

    private boolean startCompanion(String pkg) throws Exception {
        Process process = new ProcessBuilder("/system/bin/am", "start",
                "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER",
                "-p", pkg).redirectErrorStream(true).start();
        try {
            if (!process.waitFor(6, TimeUnit.SECONDS) || process.exitValue() != 0) return false;
            try (BufferedReader lines = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = lines.readLine()) != null)
                    if (line.contains("Error") || line.contains("Exception")) return false;
            }
            return true;
        } finally { process.destroy(); }
    }

    private boolean startServer() throws Exception {
        Process process = new ProcessBuilder("/system/bin/am", "start", "-n", COMPONENT,
            "--es", "action", "start").redirectErrorStream(true).start();
        try {
            if (!process.waitFor(6, TimeUnit.SECONDS) || process.exitValue() != 0) return false;
            try (BufferedReader lines = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = lines.readLine()) != null) {
                    if (line.contains("Error") || line.contains("Exception")) return false;
                }
            }
            return true;
        } finally { process.destroy(); }
    }

    // Only return a status bit. Never send service dumps or notification text to Dasha.
    private boolean running(boolean voice) throws Exception {
        String pkg = voice ? "com.openai.chatgpt" : "com.danielealbano.androidremotecontrolmcp";
        Process process = new ProcessBuilder("/system/bin/dumpsys", "-t", "2", "activity",
            "services", pkg).redirectErrorStream(true).start();
        try (BufferedReader lines = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            return ServiceStatus.foreground(lines, pkg, voice ? "Voice" : "McpServerService");
        } finally { process.destroy(); }
    }
}
