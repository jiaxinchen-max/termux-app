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
import io.github.rosemoe.sora.lang.diagnostic.DiagnosticRegion;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.hamcrest.Description;
import org.hamcrest.TypeSafeMatcher;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 26)
public class IdeAutoDiagnosticsUiTest {
    @Test(timeout = 900000) public void automaticDiagnosticsUsesCompilerDraftsAndCleansCancelledProcessesAcrossRecreation() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        SharedPreferences preferences = context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0);
        Map<String, ?> previousSettings = preferences.getAll();
        IdeEditorSettings settings = IdeEditorSettings.load(context); settings.automaticJavaDiagnostics = false; settings.save(context);
        IdeJobStore jobs = new IdeJobStore(context); Properties previousTask = jobs.read(); assertFalse(IdeJobStore.active(previousTask));
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project;
        try (InputStream wrapper = context.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");
             InputStream license = context.getAssets().open("ide/GRADLE-LICENSE.txt")) {
            project = IdeTemplate.create(workspace, "ui-auto-diagnostics-" + UUID.randomUUID(), "test.auto.diagnostics", wrapper, license);
        }
        String disk = "// 😀\npublic class Demo { int value = 1; }\n";
        String bad = "// 😀\npublic class Demo { int value = \"bad\"; }\n";
        String good = "// 😀\npublic class Demo { int value = 2; }\n";
        File source = new File(project, "app/code/Demo.java"), other = new File(project, "Other.txt");
        File language = new File(context.getFilesDir(), "ide-language-tasks");
        Set<String> baseline = ids(language); Set<String> observed = new HashSet<>(); Set<String> jobIds = new HashSet<>();
        AtomicInteger peak = new AtomicInteger(); AtomicBoolean observing = new AtomicBoolean(true);
        Thread observer = new Thread(() -> {
            while (observing.get()) {
                Set<String> active = ids(language); active.removeAll(baseline); peak.accumulateAndGet(active.size(), Math::max);
                synchronized (observed) { observed.addAll(active); }
                SystemClock.sleep(20);
            }
        }, "auto-diagnostics-device-observer"); observer.start();
        JSONObject metrics = new JSONObject();
        try {
            workspace.write(source, disk); workspace.write(other, "other\n");
            File script = new File(project, "app/build.gradle");
            workspace.write(script, read(script) + "\nandroid.sourceSets.main.java.srcDir 'code'\n");
            String before = jobs.read().getProperty("id"); IdeBuildService.start(context, "sync", project.getName());
            long deadline = SystemClock.uptimeMillis() + 600000;
            while (SystemClock.uptimeMillis() < deadline) {
                Properties task = jobs.read();
                if (task.getProperty("id") != null && !task.getProperty("id").equals(before) && !IdeJobStore.active(task)) {
                    assertEquals(jobs.log(task), "succeeded", task.getProperty("state")); jobIds.add(task.getProperty("id")); break;
                }
                SystemClock.sleep(200);
            }
            assertFalse("Native sync did not finish", jobIds.isEmpty());
            JSONObject model = new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project, new IdeToolchain(context).identity());
            assertTrue(new IdeModuleContexts(model).forFile(source).sources.contains(new File(project, "app/code").getCanonicalFile()));
            try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
                openProject(scenario, project);
                await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), "app", false));
                await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), "code", false));
                open(scenario, source, disk); edit(scenario, bad);
                SystemClock.sleep(3200); assertEquals(baseline, ids(language));
                scenario.onActivity(a -> assertEquals(View.GONE, a.findViewById(R.id.ide_java_auto_status).getVisibility()));
                automaticSetting(scenario, context, true);
                edit(scenario, bad + "//first\n"); SystemClock.sleep(150);
                edit(scenario, bad + "//second\n"); SystemClock.sleep(150); edit(scenario, bad);
                long lastEdit = SystemClock.uptimeMillis();
                Group first = awaitGroup(language, baseline, 90000);
                metrics.put("first_native_start_after_last_edit_ms", SystemClock.uptimeMillis() - lastEdit);
                assertTrue(SystemClock.uptimeMillis() - lastEdit >= IdeAutoDiagnostics.IDLE_MILLIS);
                awaitReady(scenario, true); metrics.put("bad_draft_diagnostic_after_last_edit_ms", SystemClock.uptimeMillis() - lastEdit);
                scenario.onActivity(a -> {
                    List<DiagnosticRegion> regions = new ArrayList<>(); int literal = bad.indexOf("\"bad\"");
                    editor(a.findViewById(android.R.id.content)).getDiagnostics().queryInRegion(regions, literal, literal + 5);
                    assertFalse("Type mismatch must underline the actual UTF16 literal after emoji", regions.isEmpty());
                });
                assertEquals(disk, read(source));
                edit(scenario, good);
                scenario.onActivity(a -> assertNull(editor(a.findViewById(android.R.id.content)).getDiagnostics()));
                long fix = SystemClock.uptimeMillis(); awaitReady(scenario, false);
                metrics.put("clean_draft_diagnostic_latency_ms", SystemClock.uptimeMillis() - fix);
                assertEquals(disk, read(source));
                edit(scenario, bad); Group switched = awaitGroup(language, baseline, 90000);
                open(scenario, other, "other\n"); awaitGone(switched);
                await(scenario, a -> a.findViewById(R.id.ide_java_auto_status).getVisibility() == View.GONE);
                await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), source.getPath(), false));
                Group rotated = awaitGroup(language, baseline, 90000);
                scenario.recreate(); awaitGone(rotated);
                awaitReady(scenario, true);
                await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(bad));
                menu(scenario, context, R.string.ide_undo);
                await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(good));
                menu(scenario, context, R.string.ide_redo);
                await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(bad));
                Group manual = awaitGroup(language, baseline, 90000);
                menu(scenario, context, R.string.ide_java_format);
                await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().contains("\n  int value = \"bad\";"));
                awaitGone(manual); metrics.put("manual_formatter_cancels_auto_and_uses_serial_native_lane", true);
                automaticSetting(scenario, context, false);
                await(scenario, a -> a.findViewById(R.id.ide_java_auto_status).getVisibility() == View.GONE);
                awaitIdle(language, baseline); edit(scenario, good); SystemClock.sleep(3200);
                assertEquals(baseline, ids(language)); assertEquals(disk, read(source));
                File properties = new File(project, "gradle.properties"); workspace.write(properties, read(properties) + "\nauto.test.changed=true\n");
                automaticSetting(scenario, context, true);
                await(scenario, a -> {
                    TextView status = a.findViewById(R.id.ide_java_auto_status);
                    return status.getText().toString().contains(a.getString(R.string.ide_model_stale));
                });
                assertEquals(baseline, ids(language)); automaticSetting(scenario, context, false);
            }
            awaitIdle(language, baseline); assertTrue("Overlapping language process directories: " + peak, peak.get() <= 1);
            metrics.put("maximum_new_language_task_directories", peak.get());
            synchronized (observed) { metrics.put("observed_native_requests", observed.size()); }
            metrics.put("draft_never_saved", disk.equals(read(source))); metrics.put("module", ":app");
            metrics.put("source_provider_custom_code_directory", true);
            try (OutputStream out = new FileOutputStream(new File(context.getCacheDir(), "ide-auto-diagnostics-metrics.json"))) {
                out.write(metrics.toString(2).getBytes(StandardCharsets.UTF_8));
            }
        } finally {
            observing.set(false); observer.join(2000);
            restore(preferences, previousSettings); IdePreference.setEnabled(context, enabled);
            Properties task = jobs.read();
            if (project.getName().equals(task.getProperty("project")) && IdeJobStore.active(task)) {
                IdeBuildService.start(context, "cancel", null); long end = SystemClock.uptimeMillis() + 15000;
                while (IdeJobStore.active(jobs.read()) && SystemClock.uptimeMillis() < end) SystemClock.sleep(100);
            }
            task = jobs.read();
            if (!IdeJobStore.active(task) && project.getName().equals(task.getProperty("project"))) {
                jobIds.add(task.getProperty("id")); jobs.write(previousTask);
            }
            for (String id : jobIds) deleteTree(jobs.directory(id));
            if (!IdeJobStore.active(jobs.read())) {
                StringBuilder key = new StringBuilder();
                for (byte b : java.security.MessageDigest.getInstance("SHA-256").digest(project.getCanonicalPath().getBytes(StandardCharsets.UTF_8))) key.append(String.format(Locale.ROOT, "%02x", b & 255));
                new File(context.getFilesDir(), "ide-project-models/" + key + ".json").delete();
                workspace.deleteProject(project);
            }
        }
    }
    private static void automaticSetting(ActivityScenario<IdeActivity> scenario, Context context, boolean value) {
        menu(scenario, context, R.string.ide_editor_settings);
        onView(withText(context.getString(R.string.ide_java_auto_enable))).inRoot(isDialog()).perform(scrollTo(), click());
        onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
        assertEquals(value, IdeEditorSettings.load(context).automaticJavaDiagnostics);
    }
    private static void edit(ActivityScenario<IdeActivity> scenario, String text) {
        scenario.onActivity(a -> { IdeCodeEditor e = editor(a.findViewById(android.R.id.content)); e.getText().replace(0, e.length(), text); });
    }
    private static void awaitReady(ActivityScenario<IdeActivity> scenario, boolean problems) {
        long deadline = SystemClock.uptimeMillis() + 120000;
        AtomicReference<String> last = new AtomicReference<>("");
        while (SystemClock.uptimeMillis() < deadline) {
            AtomicBoolean ready = new AtomicBoolean();
            scenario.onActivity(a -> {
                IdeCodeEditor e = editor(a.findViewById(android.R.id.content)); TextView status = a.findViewById(R.id.ide_java_auto_status);
                last.set(status.getText().toString());
                if (e == null || e.getDiagnostics() == null) return;
                List<DiagnosticRegion> regions = new ArrayList<>(); e.getDiagnostics().queryInRegion(regions, 0, e.length());
                ready.set((problems ? !regions.isEmpty() : regions.isEmpty())
                    && last.get().equals(a.getString(R.string.ide_java_auto_ready, regions.size())));
            });
            if (ready.get()) return; SystemClock.sleep(100);
        }
        fail("Automatic diagnostics did not settle: " + last.get());
    }
    private static final class Group {
        final File task; final int pid;
        Group(File task, int pid) { this.task = task; this.pid = pid; }
        boolean alive() {
            try { return IdeProcessIdentity.isTaskLeader(pid, read(new File("/proc/" + pid + "/cmdline")),
                read(new File("/proc/" + pid + "/stat")), new File(task, "runner.sh")); }
            catch (IOException error) { return false; }
        }
    }
    private static Group awaitGroup(File root, Set<String> baseline, long timeout) throws Exception {
        long deadline = SystemClock.uptimeMillis() + timeout;
        while (SystemClock.uptimeMillis() < deadline) {
            for (String id : ids(root)) if (!baseline.contains(id)) {
                File task = new File(root, id);
                try { Group group = new Group(task, Integer.parseInt(read(new File(task, "pid")).trim())); if (group.alive()) return group; }
                catch (IOException | NumberFormatException ignored) { }
            }
            SystemClock.sleep(20);
        }
        throw new AssertionError("No live private native diagnostics group appeared");
    }
    private static void awaitGone(Group group) throws Exception {
        long deadline = SystemClock.uptimeMillis() + 15000;
        while (SystemClock.uptimeMillis() < deadline && group.alive()) SystemClock.sleep(50);
        assertFalse("Cancelled language group remains alive", group.alive());
    }
    private static void awaitIdle(File root, Set<String> baseline) throws Exception {
        long deadline = SystemClock.uptimeMillis() + 15000;
        while (SystemClock.uptimeMillis() < deadline && !ids(root).equals(baseline)) SystemClock.sleep(50);
        assertEquals(baseline, ids(root));
    }
    private static Set<String> ids(File root) {
        String[] names = root.list(); return new HashSet<>(names == null ? Collections.emptyList() : Arrays.asList(names));
    }
    private static String read(File file) throws IOException { return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8); }
    private static void deleteTree(File root) throws IOException {
        if (!root.exists()) return;
        try (java.util.stream.Stream<java.nio.file.Path> paths = Files.walk(root.toPath())) {
            for (java.nio.file.Path path : (Iterable<java.nio.file.Path>)paths.sorted(Comparator.reverseOrder())::iterator) Files.deleteIfExists(path);
        }
    }
    private static void restore(SharedPreferences preferences, Map<String, ?> previous) {
        SharedPreferences.Editor editor = preferences.edit().clear();
        for (Map.Entry<String, ?> entry : previous.entrySet()) {
            String key = entry.getKey(); Object value = entry.getValue();
            if (value instanceof Boolean) editor.putBoolean(key, (Boolean)value);
            else if (value instanceof Integer) editor.putInt(key, (Integer)value);
            else if (value instanceof Float) editor.putFloat(key, (Float)value);
            else if (value instanceof Long) editor.putLong(key, (Long)value);
            else if (value instanceof String) editor.putString(key, (String)value);
            else if (value instanceof Set) editor.putStringSet(key, new HashSet<>((Set<String>)value));
        }
        assertTrue(editor.commit());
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
        await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_editor_actions), false));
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
