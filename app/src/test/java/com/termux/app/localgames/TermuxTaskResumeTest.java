package com.termux.app.localgames;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Intent;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;
import java.util.*;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={21,30},application=android.app.Application.class,shadows=TermuxTaskResumeTest.Task.class)
public class TermuxTaskResumeTest {
    public static class ResumedActivity extends Activity {
        int task;
        @Override public int getTaskId(){return task;}
    }
    @Implements(ActivityManager.AppTask.class)
    public static class Task {
        ActivityManager.RecentTaskInfo info;boolean moved;
        @Implementation protected ActivityManager.RecentTaskInfo getTaskInfo(){return info;}
        @Implementation protected void moveToFront(){moved=true;}
    }
    private ActivityManager.AppTask task(String pkg,String name,int id) {
        ActivityManager.AppTask app=Shadow.newInstanceOf(ActivityManager.AppTask.class);Task shadow=Shadow.extract(app);
        shadow.info=new ActivityManager.RecentTaskInfo();shadow.info.id=id;
        if(android.os.Build.VERSION.SDK_INT>=29)shadow.info.taskId=id;
        shadow.info.baseIntent=new Intent().setComponent(new ComponentName(pkg,name));return app;
    }
    @Test public void ordinaryLauncherRaisesExistingPageInsteadOfLaunchingTaskRoot() {
        try(org.robolectric.android.controller.ActivityController<Activity> controller=Robolectric.buildActivity(Activity.class)) {
            Activity a=controller.get();a.setTheme(android.R.style.Theme_Material);controller.setup();a.setIntent(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER));
            ActivityManager.AppTask real=task(a.getPackageName(),"com.termux.ui.activity.LocalGamesActivity",703);
            ActivityManager.AppTask temporary=task(a.getPackageName(),"com.termux.app.localgames.TermuxLauncherActivity",704);
            ActivityManager manager=(ActivityManager)a.getSystemService(Activity.ACTIVITY_SERVICE);
            shadowOf(manager).setAppTasks(Arrays.asList(temporary,real,task("other.app","other.Activity",705)));
            assertTrue(TermuxTaskResume.restore(a));assertTrue(((Task)Shadow.extract(real)).moved);
            assertFalse(((Task)Shadow.extract(temporary)).moved);assertNull(shadowOf(a).getNextStartedActivity());
        }
    }
    @Test public void explicitActionsAndColdLaunchAreNotSwallowed() {
        try(org.robolectric.android.controller.ActivityController<Activity> controller=Robolectric.buildActivity(Activity.class)) {
            Activity a=controller.get();a.setTheme(android.R.style.Theme_Material);controller.setup();ActivityManager manager=(ActivityManager)a.getSystemService(Activity.ACTIVITY_SERVICE);
            shadowOf(manager).setAppTasks(Collections.singletonList(task(a.getPackageName(),"com.termux.ui.activity.LocalGamesActivity",803)));
            for(Intent explicit:Arrays.asList(new Intent("com.termux.RUN_COMMAND"),new Intent(Intent.ACTION_VIEW).setData(android.net.Uri.parse("content://files/path")))){
                a.setIntent(explicit);assertFalse(TermuxTaskResume.restore(a));
            }
            shadowOf(manager).setAppTasks(Collections.emptyList());a.setIntent(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER));assertFalse(TermuxTaskResume.restore(a));
        }
    }
    @Test public void temporaryAndForeignTasksAreNotMainTasks() {
        String pkg="com.termux";
        for(String name:Arrays.asList("TermuxLauncherActivity","TermuxRestartActivity","TermuxExitActivity","api.FileReceiverActivity","ui.platform.ExternalStoragePermissionActivity","TerminalLauncher","UiLauncher"))
            assertFalse(TermuxTaskResume.isMainTask(pkg,new ComponentName(pkg,pkg+"."+name)));
        assertFalse(TermuxTaskResume.isMainTask(pkg,new ComponentName("foreign",pkg+".TermuxActivity")));
    }

    @Test public void mostRecentlyResumedTaskWinsWhenThereAreMultipleRealTasks() {
        try(org.robolectric.android.controller.ActivityController<Activity> controller=Robolectric.buildActivity(Activity.class)) {
            Activity a=controller.get();a.setTheme(android.R.style.Theme_Material);controller.setup();
            a.setIntent(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER));
            ActivityManager.AppTask older=task(a.getPackageName(),"com.termux.ui.activity.LocalGamesActivity",903);
            ActivityManager.AppTask latest=task(a.getPackageName(),"com.termux.app.TermuxActivity",904);
            ActivityManager manager=(ActivityManager)a.getSystemService(Activity.ACTIVITY_SERVICE);
            shadowOf(manager).setAppTasks(Arrays.asList(older,latest));
            TermuxTaskResume tracker=new TermuxTaskResume();
            for(int id:new int[]{903,904}) {
                try(org.robolectric.android.controller.ActivityController<ResumedActivity> page=Robolectric.buildActivity(ResumedActivity.class)) {
                    ResumedActivity resumed=page.get();resumed.setTheme(android.R.style.Theme_Material);page.setup();resumed.task=id;
                    tracker.onActivityResumed(resumed);
                }
            }
            assertTrue(TermuxTaskResume.restore(a));
            assertTrue(((Task)Shadow.extract(latest)).moved);assertFalse(((Task)Shadow.extract(older)).moved);
        }
    }
}
