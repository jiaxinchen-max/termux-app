package com.termux.app.localgames;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.Application;
import android.content.ComponentName;
import android.os.Bundle;
import java.util.ArrayList;
import java.util.List;

/** A launcher tap raises the actual app task; it must not relaunch its singleTask root. */
public final class TermuxTaskResume implements Application.ActivityLifecycleCallbacks {
    private static final List<Integer> recent = new ArrayList<>();
    public static void install(Application app) { app.registerActivityLifecycleCallbacks(new TermuxTaskResume()); }

    static boolean isMainTask(String packageName, ComponentName base) {
        if (base == null || !packageName.equals(base.getPackageName())) return false;
        String name = base.getClassName();
        return !name.endsWith("TermuxLauncherActivity") && !name.endsWith("TermuxRestartActivity")
            && !name.endsWith("TermuxExitActivity") && !name.contains("FileReceiver")
            && !name.endsWith("ExternalStoragePermissionActivity") && !name.endsWith(".UiLauncher") && !name.endsWith(".TerminalLauncher");
    }

    private static int taskId(ActivityManager.RecentTaskInfo info) {
        return android.os.Build.VERSION.SDK_INT >= 29 ? info.taskId : info.id;
    }
    public static boolean restore(Activity launcher) {
        android.content.Intent intent=launcher.getIntent();
        if(intent==null||!android.content.Intent.ACTION_MAIN.equals(intent.getAction())
                ||!intent.hasCategory(android.content.Intent.CATEGORY_LAUNCHER)||intent.getData()!=null)return false;
        ActivityManager manager = (ActivityManager) launcher.getSystemService(Activity.ACTIVITY_SERVICE);
        if (manager == null) return false;
        List<ActivityManager.AppTask> candidates = new ArrayList<>();
        try {
            for (ActivityManager.AppTask task : manager.getAppTasks()) {
                ActivityManager.RecentTaskInfo info = task.getTaskInfo();
                if (taskId(info) != launcher.getTaskId() && info.baseIntent != null
                        && isMainTask(launcher.getPackageName(), info.baseIntent.getComponent())) candidates.add(task);
            }
            for (int index = recent.size() - 1; index >= 0; index--)
                for (ActivityManager.AppTask task : candidates)
                    if (taskId(task.getTaskInfo()) == recent.get(index)) { task.moveToFront(); return true; }
            // After process recreation there may be a single system-restorable task without a callback yet.
            if (candidates.size() == 1) { candidates.get(0).moveToFront(); return true; }
        } catch (IllegalArgumentException | SecurityException staleTask) { /* The task may have just been removed. */ }
        return false;
    }

    @Override public void onActivityResumed(Activity activity) {
        if (!isMainTask(activity.getPackageName(), activity.getComponentName())) return;
        recent.remove(Integer.valueOf(activity.getTaskId())); recent.add(activity.getTaskId());
        if (recent.size() > 32) recent.remove(0);
    }
    @Override public void onActivityCreated(Activity a, Bundle b) { }
    @Override public void onActivityStarted(Activity a) { }
    @Override public void onActivityPaused(Activity a) { }
    @Override public void onActivityStopped(Activity a) { }
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
    @Override public void onActivityDestroyed(Activity a) { }
}
