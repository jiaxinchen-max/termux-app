package com.termux.app;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

/** Lives only in the test APK; a real cross-UID launcher target, never shipped in the host. */
public final class IdeLaunchProbeActivity extends Activity {
    public static final String ACTION = "com.termux.test.IDE_LAUNCH_PROBE";
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        sendBroadcast(new Intent(ACTION).setPackage("com.termux").putExtra("package", getPackageName()));
        finish();
    }
}
