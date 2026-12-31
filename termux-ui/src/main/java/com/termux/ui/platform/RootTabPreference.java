package com.termux.ui.platform;

import android.content.Context;
import android.content.SharedPreferences;

import com.termux.ui.R;

/** Optional root tabs shared by portrait and landscape navigation. */
public enum RootTabPreference {
    WINE(R.id.local_games_navigation_library, R.string.local_games_tab_library, "wine_tab_enabled", true),
    DESKTOP(R.id.local_games_navigation_desktop, R.string.local_games_desktop, "desktop_tab_enabled", false),
    IDE(R.id.local_games_navigation_ide, R.string.ide_title, "ide_enabled", false),
    TERMINAL(R.id.local_games_navigation_terminal, R.string.local_games_terminal, "terminal_tab_enabled", true),
    FILES(R.id.local_games_navigation_file_manager, R.string.local_games_navigation_files, "files_tab_enabled", false);

    private static final RootTabPreference[] OPTIONAL_TABS = values();
    private final int destination;
    public final int label;
    private final String key;
    private final boolean defaultEnabled;

    RootTabPreference(int destination, int label, String key, boolean defaultEnabled) {
        this.destination = destination;
        this.label = label;
        this.key = key;
        this.defaultEnabled = defaultEnabled;
    }

    public boolean isEnabled(Context context) {
        return preferences(context).getBoolean(key, defaultEnabled);
    }

    public void setEnabled(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(key, enabled).apply();
    }

    public static boolean isVisible(Context context, int destination) {
        for (RootTabPreference tab : OPTIONAL_TABS) {
            if (tab.destination == destination) return tab.isEnabled(context);
        }
        return true;
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("local_games_settings", Context.MODE_PRIVATE);
    }
}
