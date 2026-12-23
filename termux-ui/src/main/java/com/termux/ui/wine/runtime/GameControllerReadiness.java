package com.termux.ui.wine.runtime;

import android.util.AtomicFile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Private, per-launch rendezvous: scripts cannot start the game before its input listener. */
public final class GameControllerReadiness {
    private GameControllerReadiness() {}

    public static File fileFor(File spec) {
        return new File(spec.getPath() + ".controller-ready");
    }

    public static void reset(File spec) {
        new AtomicFile(fileFor(spec)).delete();
    }

    public static void publish(File spec, String taskId) throws IOException {
        AtomicFile ready = new AtomicFile(fileFor(spec));
        FileOutputStream stream = ready.startWrite();
        try {
            stream.write((taskId + "\n").getBytes(StandardCharsets.UTF_8));
            ready.finishWrite(stream);
        } catch (IOException error) {
            ready.failWrite(stream);
            throw error;
        }
    }
}
