package com.termux.ui.platform;

import android.content.Context;

/** Optional IDE UI; hiding it never removes projects or installed tools. */
public final class IdePreference {
    private IdePreference() { }

    public static boolean isEnabled(Context context) {
        return RootTabPreference.IDE.isEnabled(context);
    }

    public static void setEnabled(Context context, boolean enabled) {
        RootTabPreference.IDE.setEnabled(context, enabled);
    }
}
