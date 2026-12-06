package com.termux.ui.ide;

import android.content.Context;
import java.io.IOException;

/** New requests use the immutable project profile; existing requests retain their receipt. */
public final class IdeLinuxRunMode {
    public static final String CONSOLE = "console", GRAPHICS = "graphics";
    private IdeLinuxRunMode() { }
    public static String require(String mode) throws IOException {
        if (!CONSOLE.equals(mode) && !GRAPHICS.equals(mode)) throw new IOException("Invalid Linux run mode.");
        return mode;
    }
    public static String read(Context context, IdeLinuxProject project, String target) {
        return project.profile.graphics ? GRAPHICS : CONSOLE;
    }
}
