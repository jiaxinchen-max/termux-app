package com.termux.ui.runtime;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** The executable and bridge must both have this build contract before launch. */
public final class LibxserverContract {
    public static final int PROTOCOL_VERSION = 2;
    public static boolean isReady(File prefix) {
        File executable = new File(prefix, "bin/Xlorie");
        File bridge = new File(prefix, "lib/libtermux-render.so");
        return executable.isFile() && executable.canExecute() && executable.length() > 0 &&
            bridge.isFile() && bridge.length() > 0 &&
            matches(new File(prefix, "share/libxserver/protocol-version")) &&
            matches(new File(prefix, "share/termux-render/protocol-version"));
    }
    private static boolean matches(File file) {
        if (!file.isFile() || file.length() > 8) return false;
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] bytes = new byte[8];
            int count = input.read(bytes);
            return count > 0 && Integer.toString(PROTOCOL_VERSION).equals(
                new String(bytes, 0, count, StandardCharsets.US_ASCII).trim());
        } catch (IOException error) { return false; }
    }
    private LibxserverContract() { }
}
