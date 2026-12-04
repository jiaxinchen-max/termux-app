package com.termux.app;

import android.content.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.ide.*;
import com.termux.ui.platform.IdePreference;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.json.JSONObject;
import org.hamcrest.Description;
import org.hamcrest.TypeSafeMatcher;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;

/** Real native Gradle, original tooling model and actual task/variant dialogs. */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 26)
public class IdeGradleUiTest {
    @Test(timeout = 900000) public void variantSourceSetsFeedRealNativeJavaAndXmlWithCustomizedDirectories() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project;
        try (InputStream wrapper = context.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");
             InputStream license = context.getAssets().open("ide/GRADLE-LICENSE.txt")) {
            project = IdeTemplate.create(workspace, "variant-sources-" + UUID.randomUUID(), "test.variant.sources", wrapper, license);
        }
        IdeJobStore jobs = new IdeJobStore(context);
        try {
            File app = new File(project, "app"), script = new File(app, "build.gradle");
            workspace.write(script, new String(Files.readAllBytes(script.toPath()), StandardCharsets.UTF_8)
                + "\nandroid.sourceSets { main.java.srcDir 'actual/shared/code'; debug.java.setSrcDirs(['actual/development/code']); "
                + "release.java.setSrcDirs(['actual/production/code']); debug.res.setSrcDirs(['actual/development/resources']); "
                + "release.res.setSrcDirs(['actual/production/resources']) }\n");
            workspace.write(new File(app, "src/main/java/test/variant/sources/MainActivity.java"),
                "package test.variant.sources; public class MainActivity extends android.app.Activity {}\n");
            File probe = new File(app, "actual/shared/code/test/variant/sources/Probe.java");
            String java = "package test.variant.sources; class Probe { ReleaseOnly value; }\n";
            workspace.write(probe, java);
            workspace.write(new File(app, "actual/development/code/test/variant/sources/DebugOnly.java"),
                "package test.variant.sources; class DebugOnly {}\n");
            workspace.write(new File(app, "actual/production/code/test/variant/sources/ReleaseOnly.java"),
                "package test.variant.sources; class ReleaseOnly {}\n");
            workspace.write(new File(app, "actual/development/resources/values/strings.xml"),
                "<resources><string name=\"debug_only\">Debug</string></resources>");
            workspace.write(new File(app, "actual/production/resources/values/strings.xml"),
                "<resources><string name=\"release_only\">Release</string></resources>");
            String before = jobs.read().getProperty("id");
            IdeBuildService.start(context, "sync", project.getName()); waitJob(jobs, before, "succeeded", 600000);
            IdeProjectModelStore models = new IdeProjectModelStore(context.getFilesDir());
            JSONObject debug = models.readForLanguage(project, new IdeToolchain(context).identity());
            IdeModuleContexts.Module first = new IdeModuleContexts(debug).forFile(probe);
            assertTrue(first.sources.toString(), first.sources.contains(new File(app, "actual/development/code").getCanonicalFile()));
            assertFalse(first.sources.contains(new File(app, "actual/production/code").getCanonicalFile()));
            JSONObject missing = new IdeNativeLanguageClient().request(context, project, probe, java, 1, 0, new org.json.JSONArray(), "diagnostics");
            assertTrue(missing.toString(), missing.getJSONArray("diagnostics").toString().contains("ReleaseOnly"));
            before = jobs.read().getProperty("id");
            IdeBuildService.start(context, "sync", project.getName(), null,
                new JSONObject().put(":app", "release").toString(), debug.getLong("syncedAt"));
            waitJob(jobs, before, "succeeded", 600000);
            IdeModuleContexts.Module second = new IdeModuleContexts(models.readForLanguage(project, new IdeToolchain(context).identity())).forFile(probe);
            assertEquals("release", second.variant);
            assertTrue(second.sources.contains(new File(app, "actual/production/code").getCanonicalFile()));
            assertFalse(second.sources.contains(new File(app, "actual/development/code").getCanonicalFile()));
            JSONObject resolved = new IdeNativeLanguageClient().request(context, project, probe, java, 2, 0, new org.json.JSONArray(), "diagnostics");
            assertEquals(resolved.toString(), 0, resolved.getJSONArray("diagnostics").length());
            String xml = "<TextView xmlns:a=\"http://schemas.android.com/apk/res/android\" a:text=\"@string/\"/>";
            JSONObject completion = new IdeNativeLanguageClient().request(context, project,
                new File(app, "src/main/res/layout/activity_main.xml"), xml, 3, xml.indexOf("@string/") + "@string/".length(),
                new org.json.JSONArray(), "xml-complete");
            Set<String> names = new HashSet<>();
            org.json.JSONArray values = completion.getJSONArray("completions");
            for (int i = 0; i < values.length(); i++) names.add(values.getJSONObject(i).getString("name"));
            assertTrue(completion.toString(), names.contains("@string/release_only"));
            assertFalse(completion.toString(), names.contains("@string/debug_only"));
        } finally {
            if (IdeJobStore.active(jobs.read())) {
                IdeBuildService.start(context, "cancel", null);
                long deadline = SystemClock.uptimeMillis() + 10000;
                while (IdeJobStore.active(jobs.read()) && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(200);
            }
            if (!IdeJobStore.active(jobs.read())) workspace.deleteProject(project);
        }
    }
    @Test(timeout = 1200000) public void variantsResyncAndSelectedTaskRunsWithoutRequiringAnApk() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project;
        try (InputStream wrapper = context.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");
             InputStream license = context.getAssets().open("ide/GRADLE-LICENSE.txt")) {
            project = IdeTemplate.create(workspace, "ui-gradle-" + UUID.randomUUID(), "test.gradle.targets", wrapper, license);
        }
        IdeJobStore jobs = new IdeJobStore(context);
        try {
            File build = new File(project, "build.gradle");
            String script = new String(Files.readAllBytes(build.toPath()), StandardCharsets.UTF_8);
            workspace.write(build, script + "\ntasks.register('verifyTarget') { doLast { file('selected-task.txt').text = 'selected' } }\n"
                + "tasks.register('holdTarget') { doLast { file('started-task.txt').text = 'started'; Thread.sleep(120000); file('unexpected-task.txt').text = 'finished' } }\n");
            String before = jobs.read().getProperty("id");
            IdeBuildService.start(context, "sync", project.getName());
            waitJob(jobs, before, "succeeded", 600000);
            IdeProjectModelStore models = new IdeProjectModelStore(context.getFilesDir());
            IdeGradleTargets initial = new IdeGradleTargets(models.readForLanguage(project, new IdeToolchain(context).identity()));
            assertEquals("debug", initial.selections().getString(":app"));
            try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
                await(scenario, a -> {
                    ArrayList<View> loading = new ArrayList<>();
                    a.findViewById(android.R.id.content).findViewsWithText(loading,
                        a.getString(R.string.ide_loading_projects), View.FIND_VIEWS_WITH_TEXT);
                    return loading.isEmpty() && clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_open_project));
                });
                onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_more)));
                clickPopup(context.getString(R.string.ide_gradle_variants));
                before = jobs.read().getProperty("id");
                executeTarget(":app · release");
                waitJob(jobs, before, "succeeded", 600000);
                IdeGradleTargets release = new IdeGradleTargets(models.readForLanguage(project, new IdeToolchain(context).identity()));
                assertEquals("release", release.selections().getString(":app"));
                assertTrue(release.syncedAt > initial.syncedAt);
                scenario.recreate();
                await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_build)));
                before = jobs.read().getProperty("id");
                executeTarget(":app · release ✓");
                Properties apk = waitJob(jobs, before, "succeeded", 300000);
                assertEquals(":app:assembleRelease", apk.getProperty("gradleTask"));
                assertTrue(Integer.parseInt(apk.getProperty("apk.count")) > 0);
                try (java.util.zip.ZipFile artifact = new java.util.zip.ZipFile(apk.getProperty("apk.0"))) {
                    assertNotNull(artifact.getEntry("AndroidManifest.xml"));
                }
                filterTasksFromMenu(scenario, context, ":verifyTarget");
                before = jobs.read().getProperty("id");
                executeTarget(":verifyTarget");
                Properties result = waitJob(jobs, before, "succeeded", 180000);
                assertEquals(":verifyTarget", result.getProperty("gradleTask"));
                assertEquals("0", result.getProperty("apk.count"));
                assertEquals("selected", new String(Files.readAllBytes(new File(project, "selected-task.txt").toPath()), StandardCharsets.UTF_8));
                filterTasksFromMenu(scenario, context, ":holdTarget");
                before = jobs.read().getProperty("id");
                executeTarget(":holdTarget");
                long deadline = SystemClock.uptimeMillis() + 180000;
                while (!new File(project, "started-task.txt").isFile() && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(200);
                assertTrue("Gradle task did not start", new File(project, "started-task.txt").isFile());
                IdeBuildService.start(context, "cancel", null);
                waitJob(jobs, before, "cancelled", 30000);
                assertFalse(new File(project, "unexpected-task.txt").exists());
                // A configuration edit after opening the list invalidates its model before execution.
                filterTasksFromMenu(scenario, context, ":verifyTarget");
                workspace.write(new File(project, "gradle.properties"), "org.gradle.workers.max=1\n");
                before = jobs.read().getProperty("id");
                executeTarget(":verifyTarget");
                Properties rejected = waitJob(jobs, before, "failed", 30000);
                assertFalse(new File(jobs.directory(rejected.getProperty("id")), "runner.sh").exists());
            }
        } finally {
            if (IdeJobStore.active(jobs.read())) {
                IdeBuildService.start(context, "cancel", null);
                long deadline = SystemClock.uptimeMillis() + 10000;
                while (IdeJobStore.active(jobs.read()) && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(200);
            }
            IdePreference.setEnabled(context, enabled);
            if (!IdeJobStore.active(jobs.read())) workspace.deleteProject(project);
        }
    }
    private static Properties waitJob(IdeJobStore jobs, String previous, String expected, long timeout) throws Exception {
        long deadline = SystemClock.uptimeMillis() + timeout;
        while (SystemClock.uptimeMillis() < deadline) {
            Properties state = jobs.read();
            if (state.getProperty("id") != null && !state.getProperty("id").equals(previous) && !IdeJobStore.active(state)) {
                assertEquals(state + "\n" + jobs.log(state), expected, state.getProperty("state")); return state;
            }
            SystemClock.sleep(200);
        }
        fail("Timed out waiting for Gradle task: " + jobs.read() + "\n" + jobs.log(jobs.read())); return null;
    }
    private static void filterTasksFromMenu(ActivityScenario<IdeActivity> scenario, Context context, String task) {
        closeSoftKeyboard();
        AtomicBoolean shortcut = new AtomicBoolean();
        String title = context.getString(R.string.ide_gradle_tasks);
        await(scenario, a -> {
            View root = a.findViewById(android.R.id.content);
            shortcut.set(clickLabel(root, title));
            return shortcut.get() || clickLabel(root, a.getString(R.string.ide_more));
        });
        if (!shortcut.get()) clickPopup(title);
        onView(withId(R.id.ide_gradle_target_filter)).perform(replaceText(task), androidx.test.espresso.action.ViewActions.closeSoftKeyboard());
    }
    private static void executeTarget(String name) {
        onData(hasToString(name)).inAdapterView(withId(R.id.ide_gradle_target_list))
            .onChildView(withId(R.id.ide_gradle_execute)).perform(click());
    }
    private static void clickPopup(String title) {
        onData(new TypeSafeMatcher<Object>() {
            @Override public boolean matchesSafely(Object value) { return value instanceof MenuItem && title.contentEquals(((MenuItem) value).getTitle()); }
            @Override public void describeTo(Description d) { d.appendText(title); }
        }).inRoot(isPlatformPopup()).onChildView(withText(title)).perform(click());
    }
    private interface Condition { boolean matches(IdeActivity activity); }
    private static void await(ActivityScenario<IdeActivity> scenario, Condition condition) {
        long deadline = SystemClock.uptimeMillis() + 20000;
        while (SystemClock.uptimeMillis() < deadline) {
            AtomicBoolean result = new AtomicBoolean(); scenario.onActivity(a -> result.set(condition.matches(a)));
            if (result.get()) return;
            SystemClock.sleep(150);
        }
        fail("IDE menu did not become ready");
    }
    private static boolean clickLabel(View view, String label) {
        if (view.isShown() && view instanceof TextView && (label.contentEquals(((TextView) view).getText())
                || view.getContentDescription() != null && label.contentEquals(view.getContentDescription()))) {
            View target = view;
            while (!target.isClickable() && target.getParent() instanceof View) target = (View) target.getParent();
            return target.performClick();
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) if (clickLabel(group.getChildAt(i), label)) return true;
        }
        return false;
    }
}
