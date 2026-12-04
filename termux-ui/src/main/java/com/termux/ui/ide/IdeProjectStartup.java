package com.termux.ui.ide;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.util.List;
import java.util.Map;

/** Uses the IDE's existing recent-project history on a fresh launch. */
public final class IdeProjectStartup {
    private static final String AUTO_OPEN = "reopen_last_project";
    private static final String CONFIRM = "confirm_reopen_last_project";

    public final boolean autoOpen, confirm;

    private IdeProjectStartup(boolean autoOpen, boolean confirm) {
        this.autoOpen = autoOpen;
        this.confirm = confirm;
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("termux_ide", Context.MODE_PRIVATE);
    }

    public static IdeProjectStartup load(Context context) {
        Map<String, ?> values = preferences(context).getAll();
        return new IdeProjectStartup(Boolean.TRUE.equals(values.get(AUTO_OPEN)), Boolean.TRUE.equals(values.get(CONFIRM)));
    }

    public static void save(Context context, boolean autoOpen, boolean confirm) {
        preferences(context).edit().putBoolean(AUTO_OPEN, autoOpen).putBoolean(CONFIRM, confirm).apply();
    }

    public File lastOpened(Context context, List<File> projects) {
        if (!autoOpen) return null;
        Map<String, ?> history = context.getSharedPreferences("termux_ide_recent_projects", Context.MODE_PRIVATE).getAll();
        File latest = null;
        long latestTime = 0;
        for (File project : projects) {
            Object opened = history.get(project.getAbsolutePath());
            if (!(opened instanceof Long) || (Long) opened <= latestTime) continue;
            latestTime = (Long) opened;
            latest = project;
        }
        return latest;
    }
}
