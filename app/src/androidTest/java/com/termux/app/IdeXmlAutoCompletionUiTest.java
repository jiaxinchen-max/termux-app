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
import io.github.rosemoe.sora.widget.component.EditorAutoCompletion;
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
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 26)
public class IdeXmlAutoCompletionUiTest {
    @Test(timeout = 1200000) public void xmlPopupUsesSdkAndOtherDraftResourcesWithNativeCancellationAndUndo() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        SharedPreferences preferences = context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0);
        Map<String, ?> previousSettings = preferences.getAll();
        IdeEditorSettings settings = IdeEditorSettings.load(context);
        settings.automaticJavaDiagnostics = false; settings.automaticJavaCompletion = false;
        settings.automaticXmlCompletion = false; settings.save(context);
        IdeJobStore jobs = new IdeJobStore(context); Properties previousTask = jobs.read(); assertFalse(IdeJobStore.active(previousTask));
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        String reused = InstrumentationRegistry.getArguments().getString("ideXmlCompletionFixture");
        boolean keep = "true".equals(InstrumentationRegistry.getArguments().getString("ideCompletionKeep"));
        File project;
        if (reused != null) {
            assertTrue(reused.startsWith("ui-auto-completion-")); project = workspace.project(reused);
            new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project, new IdeToolchain(context).identity());
        } else try (InputStream wrapper = context.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");
                    InputStream license = context.getAssets().open("ide/GRADLE-LICENSE.txt")) {
            project = IdeTemplate.create(workspace, "ui-auto-completion-" + UUID.randomUUID(), "test.xml.auto", wrapper, license);
        }
        File manifest = new File(project, "app/src/main/AndroidManifest.xml");
        File layout = new File(project, "app/src/main/res/layout/auto_screen.xml");
        File values = new File(project, "app/src/main/res/values/auto_values.xml");
        File code = new File(project, "app/code/Demo.java"), properties = new File(project, "gradle.properties");
        String manifestDisk = read(manifest), initialProperties = read(properties);
        String valuesDisk = "<resources><string name=\"disk_label\">Disk</string></resources>\n";
        String valuesDraft = "<resources><string name=\"draft_label\">Draft</string></resources>\n";
        String root = "<LinearLayout xmlns:a=\"http://schemas.android.com/apk/res/android\" a:layout_width=\"match_parent\" a:layout_height=\"match_parent\">";
        String child = "<TextView a:layout_width=\"wrap_content\" a:layout_height=\"wrap_content\" a:text=\"@string/Tail\"/>";
        String layoutDisk = root + child.replace("@string/Tail", "Disk") + "</LinearLayout>\n";
        String manifestBase = "<!-- 😀 --><manifest xmlns:a=\"http://schemas.android.com/apk/res/android\"><application><activity a:exported=\"Tail\"/></application></manifest>\n";
        File language = new File(context.getFilesDir(), "ide-language-tasks");
        Set<String> baseline = ids(language), observed = Collections.synchronizedSet(new HashSet<>()), jobIds = new HashSet<>();
        AtomicInteger peak = new AtomicInteger(); AtomicBoolean observing = new AtomicBoolean(true);
        Thread observer = new Thread(() -> {
            while (observing.get()) {
                Set<String> active = ids(language); active.removeAll(baseline); peak.accumulateAndGet(active.size(), Math::max);
                observed.addAll(active); SystemClock.sleep(20);
            }
        }, "xml-auto-completion-observer"); observer.start(); JSONObject metrics = new JSONObject();
        try {
            workspace.write(layout, layoutDisk); workspace.write(values, valuesDisk); workspace.write(code, "public class Demo {}\n");
            if (reused == null) {
                File script = new File(project, "app/build.gradle"); workspace.write(script, read(script) + "\nandroid.sourceSets.main.java.srcDir 'code'\n");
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
            }
            JSONObject model = new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project, new IdeToolchain(context).identity());
            assertTrue(new IdeModuleContexts(model).forFile(code).sources.contains(code.getParentFile().getCanonicalFile()));
            try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
                openProject(scenario, project);
                for (String name : new String[]{"app", "src", "main"}) await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), name, false));
                open(scenario, manifest, manifestDisk); prepare(scenario, manifestBase, "Tail"); type(scenario, "tr");
                SystemClock.sleep(3200); assertEquals(baseline, ids(language));
                scenario.onActivity(a -> assertEquals(View.GONE, a.findViewById(R.id.ide_xml_completion_status).getVisibility()));
                automaticSetting(scenario, context, true); assertFalse(IdeEditorSettings.load(context).automaticJavaCompletion);
                File sdkCache = new File(context.getFilesDir(), "ide-components/xml-sdk-index");
                metrics.put("sdk_indexes_before_first_request", sdkIndexes(sdkCache).size());
                prepare(scenario, manifestBase, "Tail"); type(scenario, "t"); SystemClock.sleep(150); type(scenario, "r");
                long edited = SystemClock.uptimeMillis(); awaitGroup(language, baseline, 90000);
                metrics.put("first_native_start_after_edit_ms", SystemClock.uptimeMillis() - edited);
                assertTrue(SystemClock.uptimeMillis() - edited >= IdeAutoDiagnostics.IDLE_MILLIS);
                awaitPopup(scenario); metrics.put("first_xml_popup_after_edit_ms", SystemClock.uptimeMillis() - edited);
                Map<String, String> sdkIndex = sdkIndexes(sdkCache);
                assertFalse("SDK index was not published", sdkIndex.isEmpty());
                backspace(scenario, 1); assertNoPopup(scenario);
                Group deleted = awaitGroup(language, baseline, 90000);
                backspace(scenario, 1); awaitGone(deleted); awaitPopup(scenario);
                chooseCompletion("false"); String manifestComplete = manifestBase.replace("\"Tail\"", "\"false\"");
                metrics.put("deletion_expands_bool_candidates", true);
                metrics.put("second_backspace_cancels_native_refresh", true);
                metrics.put("native_c1_verified_on_live_group", true);
                awaitText(scenario, manifestComplete); assertEquals(manifestDisk, read(manifest));
                menu(scenario, context, R.string.ide_undo); awaitText(scenario, manifestBase);
                menu(scenario, context, R.string.ide_redo); awaitText(scenario, manifestComplete);
                await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), "res", false));
                await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), "values", false));
                open(scenario, values, valuesDisk); edit(scenario, valuesDraft);
                await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), "layout", false));
                open(scenario, layout, layoutDisk);
                String resourceBase = root + child + "</LinearLayout>\n";
                prepare(scenario, resourceBase, "Tail"); type(scenario, "draft_");
                long warmEdited = SystemClock.uptimeMillis(); awaitPopup(scenario);
                metrics.put("warm_xml_popup_after_edit_ms", SystemClock.uptimeMillis() - warmEdited);
                assertEquals("Project draft changed the SDK cache", sdkIndex, sdkIndexes(sdkCache));
                chooseCompletion("@string/draft_label"); awaitText(scenario, resourceBase.replace("@string/Tail", "@string/draft_label"));
                assertEquals(valuesDisk, read(values)); metrics.put("resource_candidate_from_other_unsaved_values_draft", true);
                String attrBase = resourceBase.replace("a:layout_width=\"wrap_content\"", "a:layout_Tail=\"wrap_content\"");
                prepare(scenario, attrBase, "Tail"); type(scenario, "w"); awaitPopup(scenario); chooseCompletion("a:layout_width");
                awaitText(scenario, attrBase.replace("a:layout_Tail", "a:layout_width"));
                String tagBase = resourceBase.replace("<TextView", "<TextTail");
                prepare(scenario, tagBase, "Tail"); type(scenario, "V"); awaitPopup(scenario); chooseCompletion("TextView");
                awaitText(scenario, tagBase.replace("TextTail", "TextView"));
                String flagsBase = resourceBase.replace("a:text=\"@string/Tail\"", "a:gravity=\"top|Tail|bottom\"");
                prepare(scenario, flagsBase, "Tail"); type(scenario, "st"); awaitPopup(scenario); chooseCompletion("start");
                awaitText(scenario, flagsBase.replace("top|Tail|bottom", "top|start|bottom"));
                metrics.put("sdk_tag_namespaced_attribute_and_flags_selected", true);
                assertEquals("Warm SDK requests rewrote the index", sdkIndex, sdkIndexes(sdkCache));
                metrics.put("sdk_cache_reused_across_native_processes", true);
                tab(scenario, values); edit(scenario, "<!DOCTYPE resources><resources><string name=\"bad\">x</string></resources>\n");
                tab(scenario, manifest); prepare(scenario, manifestBase, "Tail"); type(scenario, "tr"); awaitPopup(scenario);
                scenario.onActivity(a -> {
                    TextView status = a.findViewById(R.id.ide_xml_completion_status);
                    assertEquals(a.getString(R.string.ide_xml_completion_partial, 1), status.getText().toString()); status.performClick();
                });
                onView(withText(containsString("auto_values.xml"))).inRoot(isDialog()).check(matches(isDisplayed()));
                scenario.recreate(); assertNoPopup(scenario); awaitIdle(language, baseline);
                tab(scenario, values); edit(scenario, valuesDraft); tab(scenario, manifest);
                prepare(scenario, manifestBase, "Tail"); type(scenario, "tr"); Group moved = awaitGroup(language, baseline, 90000);
                scenario.onActivity(a -> editor(a.findViewById(android.R.id.content)).setSelection(0));
                awaitGone(moved); awaitIdle(language, baseline); assertNoPopup(scenario);
                prepare(scenario, manifestBase, "Tail"); type(scenario, "tr"); Group switched = awaitGroup(language, baseline, 90000);
                tab(scenario, values); awaitGone(switched); awaitIdle(language, baseline); tab(scenario, manifest);
                prepare(scenario, manifestBase, "Tail"); type(scenario, "tr"); Group recreated = awaitGroup(language, baseline, 90000);
                scenario.recreate(); awaitGone(recreated); awaitIdle(language, baseline);
                awaitText(scenario, manifestBase.replace("Tail", "trTail")); SystemClock.sleep(3200);
                assertEquals(baseline, ids(language)); assertNoPopup(scenario);
                automaticSetting(scenario, context, false); prepare(scenario, manifestBase, "Tail"); type(scenario, "tr");
                SystemClock.sleep(3200); assertEquals(baseline, ids(language));
                automaticSetting(scenario, context, true); workspace.write(properties, initialProperties + "\nxml.auto.changed=true\n");
                prepare(scenario, manifestBase, "Tail"); type(scenario, "tr");
                await(scenario, a -> ((TextView)a.findViewById(R.id.ide_xml_completion_status)).getText().toString().contains(a.getString(R.string.ide_model_stale)));
                assertEquals(baseline, ids(language)); automaticSetting(scenario, context, false);
                assertEquals(manifestDisk, read(manifest)); assertEquals(layoutDisk, read(layout)); assertEquals(valuesDisk, read(values));
            }
            awaitIdle(language, baseline); assertTrue("Concurrent native XML requests: " + peak, peak.get() <= 1);
            metrics.put("project", project.getName()); metrics.put("real_model_reused", reused != null);
            metrics.put("maximum_new_language_task_directories", peak.get()); metrics.put("observed_native_requests", observed.size());
            metrics.put("warnings_detail_dialog_recreation", true); metrics.put("drafts_never_saved", true);
            try (OutputStream out = new FileOutputStream(new File(context.getCacheDir(), "ide-xml-auto-completion-metrics.json"))) {
                out.write(metrics.toString(2).getBytes(StandardCharsets.UTF_8));
            }
        } finally {
            observing.set(false); observer.join(2000); restore(preferences, previousSettings); IdePreference.setEnabled(context, enabled);
            Properties task = jobs.read();
            if (project.getName().equals(task.getProperty("project")) && IdeJobStore.active(task)) {
                IdeBuildService.start(context, "cancel", null); long end = SystemClock.uptimeMillis() + 15000;
                while (IdeJobStore.active(jobs.read()) && SystemClock.uptimeMillis() < end) SystemClock.sleep(100);
            }
            task = jobs.read();
            if (!IdeJobStore.active(task) && project.getName().equals(task.getProperty("project"))) { jobIds.add(task.getProperty("id")); jobs.write(previousTask); }
            for (String id : jobIds) deleteTree(jobs.directory(id));
            if (keep) { workspace.write(properties, initialProperties); System.out.println("Retained XML completion fixture=" + project.getName()); }
            if (!keep && !IdeJobStore.active(jobs.read())) {
                StringBuilder key = new StringBuilder();
                for (byte b : java.security.MessageDigest.getInstance("SHA-256").digest(project.getCanonicalPath().getBytes(StandardCharsets.UTF_8))) key.append(String.format(Locale.ROOT, "%02x", b & 255));
                File model = new File(context.getFilesDir(), "ide-project-models/" + key + ".json");
                model.delete(); new File(model.getPath() + ".bak").delete(); new File(model.getPath() + ".new").delete(); workspace.deleteProject(project);
            }
        }
    }
    private static Map<String, String> sdkIndexes(File directory) throws Exception {
        Map<String, String> result = new TreeMap<>();
        for (File file : Optional.ofNullable(directory.listFiles()).orElse(new File[0])) {
            if (!file.getName().matches("sdk-[0-9a-f]{64}\\.idx")) continue;
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file.toPath()));
            result.put(file.getName(), file.length() + ":" + file.lastModified() + ":" + Arrays.toString(digest));
        }
        return result;
    }
    private static void prepare(ActivityScenario<IdeActivity> scenario, String text, String marker) {
        edit(scenario, text); await(scenario, a -> editor(a.findViewById(android.R.id.content)).isEditable());
        scenario.onActivity(a -> { IdeCodeEditor e = editor(a.findViewById(android.R.id.content)); e.requestFocus(); e.setSelection(text.indexOf(marker)); });
    }
    private static void type(ActivityScenario<IdeActivity> scenario, String text) {
        scenario.onActivity(a -> { IdeCodeEditor e = editor(a.findViewById(android.R.id.content));
            io.github.rosemoe.sora.text.CharPosition at = e.getCursor().left(); e.getText().insert(at.line, at.column, text); });
    }
    private static void backspace(ActivityScenario<IdeActivity> scenario, int count) {
        scenario.onActivity(a -> { IdeCodeEditor e = editor(a.findViewById(android.R.id.content));
            int offset = e.getSelectionStart(); e.getText().delete(offset - count, offset); });
    }
    private static void chooseCompletion(String name) {
        onData(new TypeSafeMatcher<Object>() {
            @Override public boolean matchesSafely(Object value) { return value instanceof io.github.rosemoe.sora.lang.completion.CompletionItem
                && name.contentEquals(((io.github.rosemoe.sora.lang.completion.CompletionItem)value).label); }
            @Override public void describeTo(Description description) { description.appendText("XML completion row " + name); }
        }).inRoot(isPlatformPopup()).perform(click());
    }
    private static void awaitPopup(ActivityScenario<IdeActivity> scenario) {
        long end = SystemClock.uptimeMillis() + 180000; AtomicReference<String> last = new AtomicReference<>("");
        while (SystemClock.uptimeMillis() < end) {
            AtomicBoolean shown = new AtomicBoolean(); scenario.onActivity(a -> {
                TextView status = a.findViewById(R.id.ide_xml_completion_status); last.set(status == null ? "no XML status" : status.getText().toString());
                shown.set(editor(a.findViewById(android.R.id.content)).getComponent(EditorAutoCompletion.class).isShowing());
            });
            if (shown.get()) return; SystemClock.sleep(100);
        }
        fail("XML popup did not appear: " + last.get() + "\n" + completionError(scenario));
    }
    private static String completionError(ActivityScenario<IdeActivity> scenario) {
        AtomicReference<String> detail = new AtomicReference<>("No native exception retained");
        scenario.onActivity(a -> {
            try {
                java.lang.reflect.Field field = IdeActivity.class.getDeclaredField("automaticCompletionError");
                field.setAccessible(true); Object error = field.get(a);
                if (error instanceof Throwable) detail.set(android.util.Log.getStackTraceString((Throwable)error));
            } catch (ReflectiveOperationException error) { detail.set(error.toString()); }
        });
        return detail.get();
    }
    private static void assertNoPopup(ActivityScenario<IdeActivity> scenario) {
        await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null && editor(a.findViewById(android.R.id.content)).isEditable());
        scenario.onActivity(a -> assertFalse(editor(a.findViewById(android.R.id.content)).getComponent(EditorAutoCompletion.class).isShowing()));
    }
    private static void tab(ActivityScenario<IdeActivity> scenario, File file) {
        await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), file.getPath(), false));
        await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null && editor(a.findViewById(android.R.id.content)).isEditable());
    }
    private static void awaitText(ActivityScenario<IdeActivity> scenario, String expected) {
        await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(expected));
    }
    private static void automaticSetting(ActivityScenario<IdeActivity> scenario, Context context, boolean value) {
        menu(scenario, context, R.string.ide_editor_settings);
        onView(withText(context.getString(R.string.ide_xml_completion_enable))).inRoot(isDialog()).perform(scrollTo(), click());
        onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
        assertEquals(value, IdeEditorSettings.load(context).automaticXmlCompletion);
    }
    private static void edit(ActivityScenario<IdeActivity> scenario, String text) {
        scenario.onActivity(a -> { IdeCodeEditor e = editor(a.findViewById(android.R.id.content)); e.getText().replace(0, e.length(), text); });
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
                try {
                    String script = read(new File(task, "toolchain.sh"));
                    Group group = new Group(task, Integer.parseInt(read(new File(task, "pid")).trim()));
                    if (group.alive()) {
                        assertTrue("Native language process must use C1", script.contains(" -XX:TieredStopAtLevel=1 "));
                        return group;
                    }
                }
                catch (IOException | NumberFormatException ignored) { }
            }
            SystemClock.sleep(20);
        }
        throw new AssertionError("No live private native completion group appeared");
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
        }).inRoot(isPlatformPopup()).perform(new androidx.test.espresso.ViewAction() {
            @Override public org.hamcrest.Matcher<View> getConstraints() { return isAssignableFrom(View.class); }
            @Override public String getDescription() { return "center the menu row before the normal visibility-checked click"; }
            @Override public void perform(androidx.test.espresso.UiController controller, View view) {
                android.view.ViewParent parent = view.getParent();
                while (parent instanceof View && !(parent instanceof ListView)) parent = parent.getParent();
                assertTrue("Menu row must belong to a ListView", parent instanceof ListView);
                ListView list = (ListView)parent;
                list.setSelectionFromTop(list.getPositionForView(view), Math.max(0, (list.getHeight() - view.getHeight()) / 2));
                controller.loopMainThreadForAtLeast(250);
            }
        }, click());
    }
    private interface Condition { boolean matches(IdeActivity activity); }
    private static void await(ActivityScenario<IdeActivity> scenario, Condition condition) {
        long deadline = SystemClock.uptimeMillis() + 20000;
        while (SystemClock.uptimeMillis() < deadline) {
            AtomicBoolean result = new AtomicBoolean(); scenario.onActivity(a -> result.set(condition.matches(a)));
            if (result.get()) return; SystemClock.sleep(100);
        }
        fail("Completion UI did not reach expected state");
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
