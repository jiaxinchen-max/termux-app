package com.termux.app;

import android.content.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.ide.*;
import com.termux.ui.platform.IdePreference;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.ZipFile;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import androidx.test.espresso.action.GeneralLocation;
import androidx.test.espresso.action.GeneralSwipeAction;
import androidx.test.espresso.action.Press;
import androidx.test.espresso.action.Swipe;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static org.hamcrest.Matchers.*;

/** Acceptance project is retained for the user. Actual native build is owned by the IDE service. */
@RunWith(AndroidJUnit4.class)
public class IdeSnakeBuildUiTest {
    @Test(timeout=1200000) public void synchronizeAndBuildJavaCAndCppVulkanGameThroughIde()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();File project=new File(context.getFilesDir(),"home/projects/RainbowVulkanSnake");assertTrue(project.isDirectory());
        IdeJobStore jobs=new IdeJobStore(context);assertFalse("Preserve any active user job",IdeJobStore.active(jobs.read()));boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences recent=context.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> oldRecent=new HashMap<>(recent.getAll());
        File original=new File(jobs.root(),"current.properties");byte[] oldJob=original.isFile()?Files.readAllBytes(original.toPath()):null;
        try {
            IdeProjectModelStore models = new IdeProjectModelStore(context.getFilesDir());
            String identity = new IdeToolchain(context).identity();
            String before = jobs.read().getProperty("id");
            boolean reuse = "true".equals(InstrumentationRegistry.getArguments().getString("reuseSynchronizedModel"));
            JSONObject model = null;
            if (reuse) {
                try { model = models.readForLanguage(project, identity); }
                catch (IdeProjectModelStore.StaleModelException ignored) { }
            }
            String syncJob = null;
            if (model == null) {
                IdeBuildService.start(context, "sync", project.getName());
                syncJob = waitJob(jobs, before, 600000).getProperty("id");
                model = models.readForLanguage(project, identity);
            }
            IdeGradleTargets targets=new IdeGradleTargets(model);assertEquals("debug",targets.selections().getString(":app"));
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
                long deadline=SystemClock.uptimeMillis()+15000;boolean opened=false;
                while(SystemClock.uptimeMillis()<deadline&&!opened){java.util.concurrent.atomic.AtomicBoolean click=new java.util.concurrent.atomic.AtomicBoolean();scenario.onActivity(a->click.set(clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project))));opened=click.get();if(!opened)SystemClock.sleep(100);}assertTrue("Open project control",opened);
                onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());SystemClock.sleep(400);
                onView(withContentDescription("build.gradle")).perform(click());
                awaitView(scenario, R.id.ide_workspace_editor);
                java.util.concurrent.atomic.AtomicReference<View> editor = new java.util.concurrent.atomic.AtomicReference<>();
                scenario.onActivity(activity -> editor.set(activity.findViewById(R.id.ide_workspace_editor)));
                before = jobs.read().getProperty("id");
                scenario.onActivity(activity -> assertTrue(clickLabel(activity.findViewById(android.R.id.content), activity.getString(R.string.ide_build))));
                awaitView(scenario, R.id.ide_gradle_target_list);
                scenario.onActivity(activity -> {
                    View panel = activity.findViewById(R.id.ide_workspace_tool_host);
                    View input = activity.findViewById(R.id.ide_workspace_editor);
                    assertSame(editor.get(), input);
                    assertTrue(input.isShown());
                    int[] panelPosition = new int[2], editorPosition = new int[2];
                    panel.getLocationOnScreen(panelPosition);
                    input.getLocationOnScreen(editorPosition);
                    assertTrue(panelPosition[0] + panel.getWidth() <= editorPosition[0]);
                });
                onData(hasToString(":app · debug ✓")).inAdapterView(withId(R.id.ide_gradle_target_list))
                    .onChildView(withId(R.id.ide_gradle_execute)).perform(click());
                awaitView(scenario, R.id.ide_build_log_panel);
                scenario.onActivity(activity -> {
                    View input = activity.findViewById(R.id.ide_workspace_editor);
                    View log = activity.findViewById(R.id.ide_build_log_panel);
                    assertSame(editor.get(), input);
                    assertTrue(activity.findViewById(R.id.ide_gradle_target_list).isShown());
                    int[] logPosition = new int[2], editorPosition = new int[2];
                    log.getLocationOnScreen(logPosition);
                    input.getLocationOnScreen(editorPosition);
                    assertTrue(editorPosition[1] + input.getHeight() <= logPosition[1]);
                });
                Properties built=waitJob(jobs,before,600000);assertEquals(":app:assembleDebug",built.getProperty("gradleTask"));assertTrue(Integer.parseInt(built.getProperty("apk.count","0"))>0);File apk=new File(built.getProperty("apk.0"));assertTrue(apk.isFile());
                await(scenario, activity -> {
                    ScrollView scroll = activity.findViewById(R.id.ide_build_log_output);
                    TextView output = (TextView) scroll.getChildAt(0);
                    return scroll.isShown() && output.getText().toString().contains(apk.getPath())
                        && scroll.canScrollVertically(-1) && !scroll.canScrollVertically(1);
                }, "Completed build log was not scrolled to its latest output");
                android.graphics.Bitmap screenshot = InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
                if (screenshot != null) {
                    try (FileOutputStream output = new FileOutputStream(new File(context.getCacheDir(), "ide-bottom-build.png"))) {
                        screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output);
                    } finally { screenshot.recycle(); }
                }
                scenario.onActivity(activity -> activity.findViewById(R.id.ide_build_log_output).scrollTo(0, 0));
                SystemClock.sleep(1200);
                scenario.onActivity(activity -> assertEquals(0, activity.findViewById(R.id.ide_build_log_output).getScrollY()));
                verifyLogControls(scenario);
                String savedLog = jobs.log(built);
                onView(withId(R.id.ide_log_clear)).perform(click());
                SystemClock.sleep(1300);
                scenario.onActivity(activity -> assertEquals("", logText(activity)));
                assertEquals(savedLog, jobs.log(built));
                try(ZipFile archive=new ZipFile(apk)){assertNotNull(archive.getEntry("lib/arm64-v8a/libsnake.so"));assertNotNull(archive.getEntry("classes.dex"));assertNotNull(archive.getEntry("AndroidManifest.xml"));}
                JSONObject metrics=new JSONObject().put("project",project.getPath()).put("sync_job",syncJob == null ? JSONObject.NULL : syncJob).put("synchronized_model_reused",syncJob == null).put("build_job",built.getProperty("id")).put("gradleTask",built.getProperty("gradleTask")).put("apk",apk.getPath()).put("apk_bytes",apk.length()).put("native_library_packaged",true).put("java_compiled",true).put("ide_build_ui",true).put("log",jobs.log(built));
                Files.write(new File(context.getCacheDir(),"ide-snake-build.json").toPath(),metrics.toString(2).getBytes(StandardCharsets.UTF_8));
            }
        }finally{
            if(!IdeJobStore.active(jobs.read())){if(oldJob!=null)Files.write(original.toPath(),oldJob);else Files.deleteIfExists(original.toPath());}
            SharedPreferences.Editor edit=recent.edit().clear();for(Map.Entry<String,?> entry:oldRecent.entrySet()){Object v=entry.getValue();if(v instanceof String)edit.putString(entry.getKey(),(String)v);else if(v instanceof Long)edit.putLong(entry.getKey(),(Long)v);else if(v instanceof Integer)edit.putInt(entry.getKey(),(Integer)v);else if(v instanceof Boolean)edit.putBoolean(entry.getKey(),(Boolean)v);else if(v instanceof Float)edit.putFloat(entry.getKey(),(Float)v);else if(v instanceof Set)edit.putStringSet(entry.getKey(),(Set<String>)v);}edit.commit();IdePreference.setEnabled(context,enabled);
        }
    }
    private static void verifyLogControls(ActivityScenario<IdeActivity> scenario) {
        scenario.onActivity(activity -> assertLogHeight(activity, 1f / 3f));
        onView(withId(R.id.ide_log_resize)).perform(dragLog(-0.2f));
        await(scenario, activity -> logFraction(activity) > 0.48f, "Dragging up did not grow the log");
        onView(withId(R.id.ide_log_resize)).perform(dragLog(0.4f));
        await(scenario, activity -> logFraction(activity) < 0.35f, "The log did not return to its minimum");
        scenario.onActivity(activity -> assertLogHeight(activity, 1f / 3f));
        onView(withId(R.id.ide_log_maximize)).perform(click());
        await(scenario, activity -> logFraction(activity) > 0.99f, "The log was not maximized");
        scenario.onActivity(activity -> assertFalse(activity.findViewById(R.id.ide_workspace_editor).isShown()));
        onView(withId(R.id.ide_log_maximize)).perform(click());
        await(scenario, activity -> logFraction(activity) < 0.35f, "Restore did not return to the previous height");
        onView(withId(R.id.ide_log_filter_toggle)).perform(click());
        awaitView(scenario, R.id.ide_build_log_filter);
        scenario.onActivity(activity -> {
            EditText filter = activity.findViewById(R.id.ide_build_log_filter);
            filter.setText("build successful");
            assertTrue(logText(activity).contains("BUILD SUCCESSFUL"));
            assertFalse(logText(activity).contains("UP-TO-DATE"));
            filter.setText("");
            assertTrue(logText(activity).contains("UP-TO-DATE"));
        });
        onView(withId(R.id.ide_log_filter_toggle)).perform(click());
    }
    private static GeneralSwipeAction dragLog(float delta) {
        return new GeneralSwipeAction(Swipe.SLOW, GeneralLocation.CENTER, view -> {
            float[] point = GeneralLocation.CENTER.calculateCoordinates(view);
            View dock = (View) view.getParent().getParent();
            point[1] += delta * ((View) dock.getParent()).getHeight();
            return point;
        }, Press.FINGER);
    }
    private static float logFraction(IdeActivity activity) {
        View dock = activity.findViewById(R.id.ide_log_dock);
        return dock.getHeight() / (float) ((View) dock.getParent()).getHeight();
    }
    private static void assertLogHeight(IdeActivity activity, float expected) {
        assertEquals(expected, logFraction(activity), 0.005f);
    }
    private static String logText(IdeActivity activity) {
        ScrollView scroll = activity.findViewById(R.id.ide_build_log_output);
        return ((TextView) scroll.getChildAt(0)).getText().toString();
    }
    private static void awaitView(ActivityScenario<IdeActivity> scenario, int id) {
        await(scenario, activity -> {
            View view = activity.findViewById(id);
            return view != null && view.isShown() && view.getHeight() > 0;
        }, "Workspace view was not shown: " + id);
    }
    private static void await(ActivityScenario<IdeActivity> scenario, java.util.function.Predicate<IdeActivity> condition,
                              String message) {
        long end = SystemClock.uptimeMillis() + 20000;
        while (SystemClock.uptimeMillis() < end) {
            java.util.concurrent.atomic.AtomicBoolean shown = new java.util.concurrent.atomic.AtomicBoolean();
            scenario.onActivity(activity -> shown.set(condition.test(activity)));
            if (shown.get()) return;
            SystemClock.sleep(100);
        }
        fail(message);
    }
    private static Properties waitJob(IdeJobStore jobs,String previous,long timeout)throws Exception{
        long end=SystemClock.uptimeMillis()+timeout;
        while(SystemClock.uptimeMillis()<end){Properties value=jobs.read();if(value.getProperty("id")!=null&&!value.getProperty("id").equals(previous)&&!IdeJobStore.active(value)){assertEquals(value+"\n"+jobs.log(value),"succeeded",value.getProperty("state"));return value;}SystemClock.sleep(300);}
        fail("IDE task timeout: "+jobs.read()+"\n"+jobs.log(jobs.read()));return null;
    }
    private static boolean clickLabel(View view, String label) {
        if (view.isShown() && view.isClickable() && view.isEnabled() && view instanceof TextView
                && (label.contentEquals(((TextView) view).getText())
                    || view.getContentDescription() != null && label.contentEquals(view.getContentDescription()))) {
            return view.performClick();
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) if (clickLabel(group.getChildAt(i), label)) return true;
        }
        return false;
    }
}
