package com.termux.app;

import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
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
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.json.JSONObject;
import org.hamcrest.Description;
import org.hamcrest.TypeSafeMatcher;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 26)
public class IdeLaunchAndLogUiTest {
    @Test(timeout = 900000) public void realVariantIdsRejectUninstalledDebugAndStaleConfigThenLaunchInstalledReleaseWithoutSavingDraft() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        IdeJobStore jobs = new IdeJobStore(context); Properties previous = jobs.read(); assertFalse(IdeJobStore.active(previous));
        File project;
        try (InputStream wrapper = context.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");
             InputStream license = context.getAssets().open("ide/GRADLE-LICENSE.txt")) {
            project = IdeTemplate.create(workspace, "ui-launch-" + UUID.randomUUID(), "com.termux.test", wrapper, license);
        }
        Set<String> jobIds = new HashSet<>(); AtomicInteger launches = new AtomicInteger(); CountDownLatch launched = new CountDownLatch(1);
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if ("com.termux.test".equals(i.getStringExtra("package"))) { launches.incrementAndGet(); launched.countDown(); }
            }
        };
        if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, new IntentFilter(IdeLaunchProbeActivity.ACTION), Context.RECEIVER_EXPORTED);
        else context.registerReceiver(receiver, new IntentFilter(IdeLaunchProbeActivity.ACTION));
        try {
            File script = new File(project, "app/build.gradle");
            workspace.write(script, read(script) + "\nandroid.buildTypes.debug.applicationIdSuffix = '.debug'\n");
            String before = jobs.read().getProperty("id"); IdeBuildService.start(context, "sync", project.getName());
            Properties firstJob = waitJob(jobs, before); jobIds.add(firstJob.getProperty("id"));
            IdeProjectModelStore models = new IdeProjectModelStore(context.getFilesDir());
            JSONObject debug = models.readForLanguage(project, new IdeToolchain(context).identity());
            IdeLaunchTargets debugTargets = new IdeLaunchTargets(debug);
            assertEquals("com.termux.test.debug", debugTargets.applications.get(0).applicationId);
            File document = new File(project, "Notes.txt"); workspace.write(document, "disk\n");
            try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
                openProject(scenario, project); open(scenario, document, "disk\n");
                scenario.onActivity(a -> editor(a.findViewById(android.R.id.content)).getText().replace(0, 5, "draft 😀\n"));
                chooseLaunch(scenario, context, debugTargets.applications.get(0));
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                assertFalse("uninstalled debug app launched", launched.await(1, TimeUnit.SECONDS)); assertEquals(0, launches.get());
                before = jobs.read().getProperty("id");
                IdeBuildService.start(context, "sync", project.getName(), null, new JSONObject().put(":app", "release").toString(), debug.getLong("syncedAt"));
                Properties releaseJob = waitJob(jobs, before); jobIds.add(releaseJob.getProperty("id"));
                IdeLaunchTargets releaseTargets = new IdeLaunchTargets(models.readForLanguage(project, new IdeToolchain(context).identity()));
                IdeLaunchTargets.Target target = releaseTargets.applications.get(0);
                assertEquals("release", target.variant); assertEquals("com.termux.test", target.applicationId);
                chooseLaunch(scenario, context, target);
                onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
                assertEquals(0, launches.get());
                chooseLaunch(scenario, context, target); scenario.recreate();
                await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null);
                assertEquals(0, launches.get());
                chooseLaunch(scenario, context, target);
                File properties = new File(project, "gradle.properties"); String unchanged = read(properties);
                workspace.write(properties, unchanged + "\nchanged.before.launch=true\n");
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                assertFalse("stale project launched", launched.await(1, TimeUnit.SECONDS)); assertEquals(0, launches.get());
                workspace.write(properties, unchanged);
                chooseLaunch(scenario, context, target);
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                assertTrue("real launcher activity did not signal", launched.await(20, TimeUnit.SECONDS)); assertEquals(1, launches.get());
                await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null
                    && editor(a.findViewById(android.R.id.content)).getText().toString().equals("draft 😀\n"));
                assertEquals("disk\n", read(document));
                assertEquals(releaseJob.getProperty("id"), jobs.read().getProperty("id"));
            }
        } finally {
            context.unregisterReceiver(receiver); IdePreference.setEnabled(context, enabled);
            Properties current = jobs.read();
            if (project.getName().equals(current.getProperty("project")) && IdeJobStore.active(current)) {
                IdeBuildService.start(context, "cancel", null);
                long deadline = SystemClock.uptimeMillis() + 15000;
                while (IdeJobStore.active(jobs.read()) && SystemClock.uptimeMillis() < deadline) SystemClock.sleep(100);
            }
            current = jobs.read();
            if (!IdeJobStore.active(current) && project.getName().equals(current.getProperty("project"))) {
                jobIds.add(current.getProperty("id")); jobs.write(previous);
            }
            for (String id : jobIds) deleteTree(jobs.directory(id));
            if (!IdeJobStore.active(jobs.read())) workspace.deleteProject(project);
        }
    }
    @Test(timeout = 180000) public void logExportKeepsFullRotationAndTaskIdentityAndCancelCleansSnapshot() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation(); Context context = instrumentation.getTargetContext();
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project = workspace.project("ui-log-export-" + UUID.randomUUID()); assertTrue(project.mkdir());
        File document = new File(project, "Notes.txt"); workspace.write(document, "disk\n");
        IdeJobStore jobs = new IdeJobStore(context); Properties previous = jobs.read(); assertFalse(IdeJobStore.active(previous));
        String id = UUID.randomUUID().toString(), nextId = UUID.randomUUID().toString();
        File directory = jobs.directory(id); assertTrue(directory.mkdir()); File next = jobs.directory(nextId); assertTrue(next.mkdir());
        Properties task = new Properties(); task.setProperty("id", id); task.setProperty("state", "failed"); task.setProperty("operation", "build");
        task.setProperty("project", project.getName()); task.setProperty("exit", "1"); jobs.write(task);
        StringBuilder text = new StringBuilder("ROTATED-START\n"); for (int i = 0; i < 10000; i++) text.append("line ").append(i).append('\n');
        text.append("boundary 😀 current\n"); byte[] bytes = text.toString().getBytes(StandardCharsets.UTF_8);
        int split = bytes.length - " current\n".length() - 2;
        Files.write(new File(directory, "output.previous.log").toPath(), Arrays.copyOfRange(bytes, 0, split));
        Files.write(new File(directory, "output.log").toPath(), Arrays.copyOfRange(bytes, split, bytes.length));
        Uri destination = Uri.parse("content://com.termux.test.ide-exports/" + UUID.randomUUID() + ".txt");
        AtomicReference<File> snapshot = new AtomicReference<>(); AtomicInteger requests = new AtomicInteger();
        AtomicReference<IdeActivity> activity = new AtomicReference<>();
        Instrumentation.ActivityMonitor monitor = new Instrumentation.ActivityMonitor() {
            @Override public Instrumentation.ActivityResult onStartActivity(Intent intent) {
                if (!Intent.ACTION_CREATE_DOCUMENT.equals(intent.getAction())) return null;
                assertEquals("text/plain", intent.getType()); assertTrue(intent.hasCategory(Intent.CATEGORY_OPENABLE));
                String name = intent.getStringExtra(Intent.EXTRA_TITLE).substring("ide-task-".length());
                snapshot.set(new File(context.getCacheDir(), "ide-log-exports/" + name)); assertTrue(snapshot.get().isFile());
                int count = requests.incrementAndGet();
                if (count == 1) {
                    Properties replacement = new Properties(); replacement.setProperty("id", nextId); replacement.setProperty("state", "succeeded");
                    try { jobs.write(replacement); Files.write(new File(next, "output.log").toPath(), "UNRELATED-TASK".getBytes(StandardCharsets.UTF_8)); }
                    catch (Exception error) { throw new AssertionError(error); }
                    // Fault injection: a recreated Activity may still be loading its file when
                    // the picker result arrives. The result must queue rather than be dropped.
                    setBusy(activity.get(), true);
                    new Handler(Looper.getMainLooper()).postDelayed(() -> setBusy(activity.get(), false), 1200);
                    return new Instrumentation.ActivityResult(Activity.RESULT_OK, new Intent().setData(destination));
                }
                return new Instrumentation.ActivityResult(Activity.RESULT_CANCELED, null);
            }
        };
        instrumentation.addMonitor(monitor);
        try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
            openProject(scenario, project); open(scenario, document, "disk\n");
            scenario.onActivity(activity::set);
            scenario.onActivity(a -> editor(a.findViewById(android.R.id.content)).getText().replace(0, 5, "draft 😀\n"));
            menu(scenario, context, R.string.ide_export_build_log);
            String output = awaitExport(context, destination);
            assertTrue(output, output.contains("id: " + id + "\n")); assertTrue(output, output.contains("ROTATED-START\n"));
            assertTrue(output.endsWith(text.toString())); assertFalse(output.contains("UNRELATED-TASK"));
            await(scenario, a -> snapshot.get() != null && !snapshot.get().exists());
            jobs.write(task); menu(scenario, context, R.string.ide_export_build_log);
            await(scenario, a -> requests.get() == 2 && snapshot.get() != null && !snapshot.get().exists());
            scenario.recreate(); await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null
                && editor(a.findViewById(android.R.id.content)).getText().toString().equals("draft 😀\n"));
            assertEquals("disk\n", read(document));
        } finally {
            instrumentation.removeMonitor(monitor); context.getContentResolver().delete(destination, null, null);
            Properties current = jobs.read(); if (id.equals(current.getProperty("id")) || nextId.equals(current.getProperty("id"))) jobs.write(previous);
            deleteTree(directory); deleteTree(next); IdePreference.setEnabled(context, enabled); workspace.deleteProject(project);
        }
    }
    private static void setBusy(IdeActivity activity, boolean value) {
        try {
            java.lang.reflect.Field busy = IdeActivity.class.getDeclaredField("busy"); busy.setAccessible(true); busy.setBoolean(activity, value);
        } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
    private static String awaitExport(Context context, Uri uri) throws Exception {
        long deadline = SystemClock.uptimeMillis() + 20000;
        while (SystemClock.uptimeMillis() < deadline) {
            try (InputStream input = context.getContentResolver().openInputStream(uri); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] bytes = new byte[8192]; int n; while ((n = input.read(bytes)) != -1) output.write(bytes, 0, n);
                String text = new String(output.toByteArray(), StandardCharsets.UTF_8);
                if (text.endsWith("current\n")) return text;
            } catch (IOException ignored) { }
            SystemClock.sleep(100);
        }
        throw new AssertionError("Export did not reach the provider");
    }
    private static void chooseLaunch(ActivityScenario<IdeActivity> scenario, Context context, IdeLaunchTargets.Target target) {
        menu(scenario, context, R.string.ide_launch_installed_app);
        onData(equalTo(target.toString())).inRoot(isDialog()).perform(click());
    }
    private static Properties waitJob(IdeJobStore jobs, String previous) throws Exception {
        long deadline = SystemClock.uptimeMillis() + 600000;
        while (SystemClock.uptimeMillis() < deadline) {
            Properties task = jobs.read();
            if (task.getProperty("id") != null && !task.getProperty("id").equals(previous) && !IdeJobStore.active(task)) {
                assertEquals(jobs.log(task), "succeeded", task.getProperty("state")); return task;
            }
            SystemClock.sleep(200);
        }
        throw new AssertionError("Native synchronization did not finish");
    }
    private static String read(File file) throws IOException { return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8); }
    private static void deleteTree(File root) throws IOException {
        if (!root.exists()) return;
        try (java.util.stream.Stream<java.nio.file.Path> paths = Files.walk(root.toPath())) {
            for (java.nio.file.Path path : (Iterable<java.nio.file.Path>)paths.sorted(Comparator.reverseOrder())::iterator) Files.deleteIfExists(path);
        }
    }
    private static void openProject(ActivityScenario<IdeActivity> scenario, File project) {
        await(scenario, a -> {
            java.util.ArrayList<View> loading = new java.util.ArrayList<>();
            a.findViewById(android.R.id.content).findViewsWithText(loading, a.getString(R.string.ide_loading_projects), View.FIND_VIEWS_WITH_TEXT);
            return loading.isEmpty() && clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_open_project), false);
        });
        onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
    }
    private static void open(ActivityScenario<IdeActivity> scenario, File file, String text) {
        await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), file.getName(), false));
        await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null
            && editor(a.findViewById(android.R.id.content)).getText().toString().equals(text));
    }
    private static void menu(ActivityScenario<IdeActivity> scenario, Context context, int action) {
        closeSoftKeyboard();
        await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_more), false));
        choosePopup(context.getString(action));
    }
    private static void choosePopup(String title) {
        onData(new TypeSafeMatcher<Object>() {
            @Override public boolean matchesSafely(Object value) { return value instanceof MenuItem && title.contentEquals(((MenuItem)value).getTitle()); }
            @Override public void describeTo(Description description) { description.appendText(title); }
        }).inRoot(isPlatformPopup()).onChildView(withText(title)).perform(click());
    }
    private interface Condition { boolean matches(IdeActivity activity); }
    private static void await(ActivityScenario<IdeActivity> scenario, Condition condition) {
        long deadline = SystemClock.uptimeMillis() + 20000;
        while (SystemClock.uptimeMillis() < deadline) {
            AtomicBoolean result = new AtomicBoolean(); scenario.onActivity(a -> result.set(condition.matches(a)));
            if (result.get()) return; SystemClock.sleep(100);
        }
        fail("Close files UI did not reach expected state");
    }
    private static boolean clickLabel(View view, String label, boolean held) {
        if (view.isShown() && view instanceof TextView && (label.contentEquals(((TextView)view).getText())
            || view.getContentDescription() != null && label.contentEquals(view.getContentDescription()))) {
            if (held) { if (view.isLongClickable()) return view.performLongClick(); }
            else {
                View target = view;
                while (!target.isClickable() && target.getParent() instanceof View) target = (View)target.getParent();
                return target.performClick();
            }
        }
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++)
            if (clickLabel(((ViewGroup)view).getChildAt(i), label, held)) return true;
        return false;
    }
    private static IdeCodeEditor editor(View view) {
        if (view instanceof IdeCodeEditor) return (IdeCodeEditor)view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++) {
            IdeCodeEditor found = editor(((ViewGroup)view).getChildAt(i)); if (found != null) return found;
        }
        return null;
    }
}
