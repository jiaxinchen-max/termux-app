package com.termux.ui.platform;

import android.app.Activity;

/** App-page orientation only; game and desktop sessions keep their own policy. */
public final class AppUiOrientation {
    private AppUiOrientation() {}

    /** Call before creating views, including the host terminal's super.onCreate. */
    public static void apply(Activity activity) {
        int requested = OrientationPreference.load(activity).getRequestedOrientation();
        if (activity.getRequestedOrientation() != requested) {
            activity.setRequestedOrientation(requested);
        }
    }

}
