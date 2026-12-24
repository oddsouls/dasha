package com.oddsouls.dasha;

import java.io.BufferedReader;
import java.io.IOException;

final class ServiceStatus {
    static boolean foreground(BufferedReader lines, String pkg, String name) throws IOException {
        boolean target = false;
        String line;
        while ((line = lines.readLine()) != null) {
            if (line.trim().startsWith("* ServiceRecord{")) {
                int component = line.indexOf(" " + pkg + "/");
                target = component >= 0 && line.indexOf(name, component + pkg.length() + 2) >= 0;
            } else if (target && line.trim().startsWith("isForeground=true")) {
                return true;
            }
        }
        return false;
    }
}
