package com.oddsouls.dasha;

import android.os.Binder;
import android.os.Parcel;
import android.os.RemoteException;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;

/** Only the fixed MCP start operation is exposed, never an arbitrary shell. */
public final class McpStartService extends Binder {
    static final String DESCRIPTOR = "com.oddsouls.dasha.McpStartService";
    static final int START = FIRST_CALL_TRANSACTION;
    private static final String COMPONENT =
        "com.danielealbano.androidremotecontrolmcp/com.danielealbano.androidremotecontrolmcp.services.mcp.AdbServiceTrampolineActivity";

    public McpStartService() { attachInterface(null, DESCRIPTOR); }

    @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) throws RemoteException {
        if (code == START) {
            data.enforceInterface(DESCRIPTOR);
            String result;
            try {
                Process p = new ProcessBuilder("/system/bin/am", "start", "-W", "-n", COMPONENT, "--es", "action", "start")
                    .redirectErrorStream(true).start();
                if (!p.waitFor(12, TimeUnit.SECONDS)) {
                    p.destroyForcibly();
                    result = "ERROR: command timed out";
                } else {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    try (InputStream input = p.getInputStream()) {
                        byte[] buffer = new byte[1024]; int n;
                        while ((n = input.read(buffer)) != -1) out.write(buffer, 0, n);
                    }
                    String output = out.toString("UTF-8");
                    result = ((p.exitValue() == 0 && !output.contains("Error") && !output.contains("Exception")) ? "OK: " : "ERROR: ")
                        + "exit=" + p.exitValue() + "\n" + output.trim();
                }
            } catch (Exception e) { result = "ERROR: " + e; }
            reply.writeNoException();
            reply.writeString(result);
            return true;
        }
        if (code == 16777115) {
            if (reply != null) reply.writeNoException();
            System.exit(0);
            return true;
        }
        return super.onTransact(code, data, reply, flags);
    }
}
