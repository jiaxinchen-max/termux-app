package com.termux.ui.ide;

import android.app.Application;
import android.content.*;
import android.content.pm.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 26)
public class IdeInstalledAppTest {
    private IdeLaunchTargets.Target target(String id) throws Exception {
        JSONObject variant = new JSONObject().put("name", "debug").put("mainArtifact", new JSONObject()
            .put("applicationId", id).put("assembleTaskName", "assembleDebug"));
        JSONObject module = new JSONObject().put("type", "Android").put("variant", "debug")
            .put("metadata", new JSONObject().put("projectPath", ":app").put("androidType", 0))
            .put("variants", new JSONArray().put(variant)).put("tasks", new JSONArray());
        return new IdeLaunchTargets(new JSONObject().put("syncedAt", 1).put("modules", new JSONArray().put(module))).applications.get(0);
    }
    @Test public void preApi33UsesPackageManagerLauncherIntentForExactApplicationId() throws Exception {
        Application context = RuntimeEnvironment.getApplication();
        String id = "example.installed.debug";
        ActivityInfo activity = new ActivityInfo(); activity.packageName = id; activity.name = id + ".MainActivity";
        activity.exported = true; activity.enabled = true; activity.applicationInfo = new ApplicationInfo();
        activity.applicationInfo.packageName = id; activity.applicationInfo.enabled = true;
        ResolveInfo resolve = new ResolveInfo(); resolve.activityInfo = activity;
        Shadows.shadowOf(context.getPackageManager()).addResolveInfoForIntent(new Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_INFO).setPackage(id), resolve);
        IdeInstalledApp.launch(context, target(id));
        Intent launch = Shadows.shadowOf(context).getNextStartedActivity();
        assertNotNull(launch); assertEquals(id, launch.getComponent().getPackageName());
        assertEquals(activity.name, launch.getComponent().getClassName());
        assertTrue((launch.getFlags() & Intent.FLAG_ACTIVITY_NEW_TASK) != 0);
    }
    @Test public void missingLauncherDoesNotStartAnyActivity() throws Exception {
        Application context = RuntimeEnvironment.getApplication();
        try { IdeInstalledApp.launch(context, target("example.notinstalled")); fail(); }
        catch (IdeInstalledApp.UnavailableException expected) { }
        assertNull(Shadows.shadowOf(context).getNextStartedActivity());
    }
}
