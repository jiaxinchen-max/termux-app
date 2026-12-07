package com.termux.ui.ide;

import android.content.SharedPreferences;
import java.io.IOException;
import java.util.Properties;

/** Durable at-most-once submission, including Activity recreation before service receipt. */
public final class IdeLinuxRunRequest {
    public enum Mode { NEW, ATTACH, FINISHED, BUSY }
    private final SharedPreferences preferences;
    private final String id;
    public IdeLinuxRunRequest(SharedPreferences preferences, String id) {
        this.preferences = preferences;
        this.id = id;
    }
    public Mode mode(Properties state, String project) {
        boolean matching = id.equals(state.getProperty("linuxRequest"))
            && "linux".equals(state.getProperty("operation"))
            && ("run".equals(state.getProperty("linuxAction"))||"debug".equals(state.getProperty("linuxAction")))
            && project.equals(state.getProperty("project"));
        if (matching) return IdeJobStore.active(state) ? Mode.ATTACH : Mode.FINISHED;
        if (preferences.getBoolean(id, false)) return Mode.FINISHED;
        return IdeJobStore.active(state) ? Mode.BUSY : Mode.NEW;
    }
    public boolean claim() throws IOException {
        synchronized (IdeLinuxRunRequest.class) {
            if (preferences.getBoolean(id, false)) return false;
            if (!preferences.edit().putBoolean(id, true).commit())
                throw new IOException("Cannot record Linux run request.");
            return true;
        }
    }
}
