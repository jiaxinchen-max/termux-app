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
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.hamcrest.Description;
import org.hamcrest.TypeSafeMatcher;
import org.json.JSONArray;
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
public class IdeAutoCompletionUiTest {
    @Test(timeout = 180000) public void staticSdkMembersCompleteFromThePopupAndNavigateToInstalledSources() throws Exception {
        verifyStaticSdkCompletion(true, completionProjectName());
    }
    @Test(timeout = 120000) public void defaultCompletionAcceptsCandidatesByTouchOrTab() throws Exception {
        String platform = InstrumentationRegistry.getArguments().getString("completionAndroidJar");
        if (platform == null) {
            verifyStaticSdkCompletion(false, completionProjectName());
            return;
        }
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project = workspace.project("ui-static-completion-" + UUID.randomUUID());
        File app = new File(project, "app");
        File sources = new File(app, "src/main/java");
        File androidJar = new File(platform).getCanonicalFile();
        assertTrue(androidJar.isFile());
        assertTrue(sources.mkdirs());
        byte[] pathDigest = MessageDigest.getInstance("SHA-256")
            .digest(project.getCanonicalPath().getBytes(StandardCharsets.UTF_8));
        StringBuilder modelName = new StringBuilder();
        for (byte value : pathDigest) modelName.append(String.format(Locale.ROOT, "%02x", value & 255));
        File model = new File(context.getFilesDir(), "ide-project-models/" + modelName + ".json");
        try {
            workspace.write(new File(project, "settings.gradle"), "include ':app'\n");
            workspace.write(new File(app, "build.gradle"), "");
            JSONObject module = new JSONObject().put("type", "Android").put("variant", "debug")
                .put("metadata", new JSONObject().put("projectPath", ":app").put("projectDir", app.getCanonicalPath())
                    .put("namespace", "probe")
                    .put("javaCompileOptions", new JSONObject().put("javaSourceVersion", "17")))
                .put("bootClasspaths", new JSONArray().put(androidJar.getPath()))
                .put("selectedSourceSets", new JSONArray().put(new JSONObject().put("name", "main")
                    .put("javaDirectories", new JSONArray().put(sources.getCanonicalPath()))));
            new IdeProjectModelStore(context.getFilesDir()).write(project, new JSONObject()
                .put("project", project.getCanonicalPath()).put("syncedAt", System.currentTimeMillis())
                .put("configurationFingerprint", IdeModelFingerprint.capture(project))
                .put("toolchainIdentity", new IdeToolchain(context).identity()).put("modules", new JSONArray().put(module)));
            verifyStaticSdkCompletion(false, project.getName());
        } finally {
            Files.deleteIfExists(model.toPath());
            workspace.deleteProject(project);
        }
    }

    private static String completionProjectName() {
        return InstrumentationRegistry.getArguments().getString("completionProject", "RainbowVulkanSnake");
    }

    private void verifyStaticSdkCompletion(boolean verifyNavigation, String projectName) throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File project = new IdeWorkspace(new File(context.getFilesDir(), "home/projects")).project(projectName);
        String name = "StaticPopupProbe" + UUID.randomUUID().toString().replace("-", "");
        File file = new File(project, "app/src/main/java/" + name + ".java");
        String disk = "package probe; class " + name + " {}\n";
        String header = "package probe;\r\n";
        SharedPreferences prefs = context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0);
        SharedPreferences recent = context.getSharedPreferences("termux_ide_recent_projects", 0);
        Map<String, ?> before = prefs.getAll(), recentBefore = recent.getAll();
        boolean enabled = IdePreference.isEnabled(context);
        IdeJobStore jobs = new IdeJobStore(context);
        Properties job = jobs.read();
        assertFalse(IdeJobStore.active(job));
        assertTrue(file.createNewFile());
        try {
            Files.write(file.toPath(), disk.getBytes(StandardCharsets.UTF_8));
            IdePreference.setEnabled(context, true);
            prefs.edit().remove("automaticJavaCompletion").putBoolean("automaticJavaDiagnostics", false)
                .putBoolean("automaticJavaSignature", false).putBoolean("treeSitter", false).commit();
            try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
                openProject(scenario, project);
                for (String part : new String[]{"app", "src", "main", "java"})
                    await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), part, false));
                open(scenario, file, disk);
                String[][] cases = {
                    {" {\r\n    String run() {\r\n        return Tail(\"ok\");\r\n    }\r\n}", "requireNon", "requireNonNull", "java.util.Objects.requireNonNull"},
                    {" {\r\n    int value = Tail;\r\n}", "MAX_VAL", "MAX_VALUE", "java.lang.Integer.MAX_VALUE"}
                };
                for (String[] completion : cases) {
                    String draft = header + "class " + name + completion[0];
                    prepare(scenario, draft);
                    type(scenario, completion[1]);
                    awaitPopup(scenario);
                    onData(new TypeSafeMatcher<Object>() {
                        @Override public boolean matchesSafely(Object value) {
                            if (!(value instanceof io.github.rosemoe.sora.lang.completion.CompletionItem)) return false;
                            io.github.rosemoe.sora.lang.completion.CompletionItem item =
                                (io.github.rosemoe.sora.lang.completion.CompletionItem)value;
                            return completion[2].contentEquals(item.label) && String.valueOf(item.desc).contains(completion[3]);
                        }
                        @Override public void describeTo(Description description) { description.appendText(completion[3]); }
                    }).inRoot(isPlatformPopup()).perform(new androidx.test.espresso.ViewAction() {
                        @Override public org.hamcrest.Matcher<View> getConstraints() { return isAssignableFrom(View.class); }
                        @Override public String getDescription() { return "select the Sora popup row"; }
                        @Override public void perform(androidx.test.espresso.UiController controller, View row) {
                            ViewParent parent = row.getParent();
                            while (parent instanceof View && !(parent instanceof ListView)) parent = parent.getParent();
                            assertTrue(parent instanceof ListView);
                            ListView list = (ListView)parent;
                            int position = list.getPositionForView(row);
                            assertTrue(position >= 0 && list.performItemClick(row, position, list.getItemIdAtPosition(position)));
                            controller.loopMainThreadUntilIdle();
                        }
                    });
                    String applied = "package probe;\r\nimport static " + completion[3] + ";\r\n\r\n\r\nclass "
                        + name + completion[0].replace("Tail", completion[2]);
                    scenario.onActivity(a -> assertEquals(completion[3], applied,
                        editor(a.findViewById(android.R.id.content)).getText().toString()));
                    menu(scenario, context, R.string.ide_undo);
                    await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString()
                        .equals(draft.replace("Tail", completion[1] + "Tail")));
                }

                String tabDraft = "class " + name + " {\n    int value = java.lang.Integer.Tail;\n}";
                prepare(scenario, tabDraft);
                type(scenario, "MAX_VAL");
                awaitPopup(scenario);
                scenario.onActivity(a -> {
                    IdeCodeEditor e = editor(a.findViewById(android.R.id.content));
                    assertEquals(-1, e.getComponent(EditorAutoCompletion.class).getCurrentPosition());
                    assertTrue(e.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_TAB)));
                    e.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_TAB));
                    assertEquals(tabDraft.replace("Tail", "MAX_VALUE"), e.getText().toString());
                });
                menu(scenario, context, R.string.ide_undo);
                await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString()
                    .equals(tabDraft.replace("Tail", "MAX_VALTail")));

                if (verifyNavigation) verifySdkNavigation(scenario, context, name);
            }
            assertEquals(disk, read(file));
            assertEquals(job, jobs.read());
        } finally {
            restore(prefs, before);
            restore(recent, recentBefore);
            IdePreference.setEnabled(context, enabled);
            Files.deleteIfExists(file.toPath());
        }
    }

    private static void verifySdkNavigation(ActivityScenario<IdeActivity> scenario, Context context, String name) {
        String sdkDraft = "class " + name + " {\n    boolean run(){\n"
            + "        return android.util.Log.isLoggable(\"test\", 3);\n    }\n}";
        edit(scenario, sdkDraft);
        scenario.onActivity(a -> editor(a.findViewById(android.R.id.content)).setSelection(sdkDraft.indexOf("isLoggable") + 3));
        menu(scenario, context, R.string.ide_java_definition);
        await(scenario, a -> IdeDependencySourceUiTest.clickSourceResult("android/util/Log.java"));
        await(scenario, a -> {
            IdeCodeEditor current = editor(a.findViewById(android.R.id.content));
            return current != null && !current.isEditable() && current.getText().toString().contains("package android.util;");
        });
        scenario.onActivity(a -> {
            IdeCodeEditor current = editor(a.findViewById(android.R.id.content));
            int start = current.getSelectionStart();
            assertTrue(current.getText().toString().substring(start, Math.min(current.length(), start + 180))
                .contains("boolean isLoggable("));
        });
        menu(scenario, context, R.string.ide_navigation_back);
        await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(sdkDraft));
    }

    @Test(timeout = 900000) public void semanticPopupUsesOtherDraftsAndCancelsOnNavigationAndRecreation() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        SharedPreferences preferences = context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0);
        Map<String, ?> previousSettings = preferences.getAll();
        IdeEditorSettings settings = IdeEditorSettings.load(context);
        settings.automaticJavaDiagnostics = false; settings.automaticJavaCompletion = false; settings.save(context);
        IdeJobStore jobs = new IdeJobStore(context); Properties previousTask = jobs.read(); assertFalse(IdeJobStore.active(previousTask));
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        String reused = InstrumentationRegistry.getArguments().getString("ideCompletionFixture");
        boolean keepFixture = "true".equals(InstrumentationRegistry.getArguments().getString("ideCompletionKeep"));
        File project;
        if (reused != null) {
            assertTrue(reused.startsWith("ui-auto-completion-") || reused.startsWith("ui-signature-")); project = workspace.project(reused);
            new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project, new IdeToolchain(context).identity());
        } else try (InputStream wrapper = context.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");
             InputStream license = context.getAssets().open("ide/GRADLE-LICENSE.txt")) {
            project = IdeTemplate.create(workspace, "ui-auto-completion-" + UUID.randomUUID(), "test.auto.completion", wrapper, license);
        }
        String disk = "// 😀\npublic class Demo { int value = new Helper().Tail; }\n";
        String helperDisk = "class Helper { int diskOnly; }\n", helperDraft = "class Helper { int draftOnly; int drawOnly; }\n";
        File source = new File(project, "app/code/Demo.java"), helper = new File(project, "app/code/Helper.java");
        File configuration = new File(project, "gradle.properties"); String originalProperties = read(configuration);
        File language = new File(context.getFilesDir(), "ide-language-tasks");
        Set<String> baseline = ids(language), observed = Collections.synchronizedSet(new HashSet<>()), jobIds = new HashSet<>();
        AtomicInteger peak = new AtomicInteger(); AtomicBoolean observing = new AtomicBoolean(true);
        Thread observer = new Thread(() -> {
            while (observing.get()) {
                Set<String> active = ids(language); active.removeAll(baseline); peak.accumulateAndGet(active.size(), Math::max);
                observed.addAll(active); SystemClock.sleep(20);
            }
        }, "auto-completion-device-observer"); observer.start(); JSONObject metrics = new JSONObject();
        try {
            workspace.write(source, disk); workspace.write(helper, helperDisk);
            if (reused == null) {
            File script = new File(project, "app/build.gradle"); workspace.write(script, read(script) + "\nandroid.sourceSets.main.java.srcDir 'code'\n");
            workspace.write(configuration, read(configuration) + "\norg.gradle.jvmargs=-Xmx1024m -XX:TieredStopAtLevel=1 -Dfile.encoding=UTF-8\n");
            originalProperties = read(configuration);
            metrics.put("fixture_gradle_c1", true);
            String before = jobs.read().getProperty("id"); long syncStarted = SystemClock.uptimeMillis(); IdeBuildService.start(context, "sync", project.getName());
            long deadline = SystemClock.uptimeMillis() + 600000;
            while (SystemClock.uptimeMillis() < deadline) {
                Properties task = jobs.read();
                if (task.getProperty("id") != null && !task.getProperty("id").equals(before) && !IdeJobStore.active(task)) {
                    assertEquals(jobs.log(task), "succeeded", task.getProperty("state")); jobIds.add(task.getProperty("id")); break;
                }
                SystemClock.sleep(200);
            }
            assertFalse("Native sync did not finish", jobIds.isEmpty());
            metrics.put("real_sync_ms", SystemClock.uptimeMillis() - syncStarted);
            }
            try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
                openProject(scenario, project);
                await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), "app", false));
                await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), "code", false));
                open(scenario, helper, helperDisk); edit(scenario, helperDraft);
                open(scenario, source, disk); prepare(scenario, disk); type(scenario, "d");
                SystemClock.sleep(3200); assertEquals(baseline, ids(language));
                scenario.onActivity(a -> assertEquals(View.GONE, a.findViewById(R.id.ide_java_completion_status).getVisibility()));
                automaticSetting(scenario, context, true); prepare(scenario, disk);
                type(scenario, "d"); SystemClock.sleep(150); type(scenario, "r"); SystemClock.sleep(150); type(scenario, "aft");
                long lastEdit = SystemClock.uptimeMillis(); awaitGroup(language, baseline, 90000);
                metrics.put("native_start_after_last_edit_ms", SystemClock.uptimeMillis() - lastEdit);
                assertTrue(SystemClock.uptimeMillis() - lastEdit >= IdeAutoDiagnostics.IDLE_MILLIS);
                awaitPopup(scenario); metrics.put("semantic_popup_after_last_edit_ms", SystemClock.uptimeMillis() - lastEdit);
                assertCandidate(scenario, "draftOnly", true); assertCandidate(scenario, "drawOnly", false);
                backspace(scenario, 1); assertNoPopup(scenario);
                Group deleted = awaitGroup(language, baseline, 90000);
                backspace(scenario, 1); awaitGone(deleted); awaitPopup(scenario);
                assertCandidate(scenario, "drawOnly", true);
                metrics.put("deletion_expands_semantic_candidates", true);
                metrics.put("second_backspace_cancels_native_refresh", true);
                metrics.put("native_c1_verified_on_live_group", true);
                scenario.onActivity(a -> {
                    IdeCodeEditor e = editor(a.findViewById(android.R.id.content));
                    e.subscribeEvent(io.github.rosemoe.sora.event.SelectionChangeEvent.class, (event, unsubscribe) ->
                        System.out.println("Completion selection cause=" + event.getCause() + " selected=" + event.isSelected()));
                    e.subscribeEvent(io.github.rosemoe.sora.event.EditorFocusChangeEvent.class, (event, unsubscribe) ->
                        System.out.println("Completion editor focus=" + event.isGainFocus()));
                });
                // Select through Sora's actual PopupWindow/ListView, not the manual host dialog.
                onData(new TypeSafeMatcher<Object>() {
                    @Override public boolean matchesSafely(Object value) {
                        return value instanceof io.github.rosemoe.sora.lang.completion.CompletionItem
                            && "draftOnly".contentEquals(((io.github.rosemoe.sora.lang.completion.CompletionItem)value).label);
                    }
                    @Override public void describeTo(Description description) { description.appendText("semantic draftOnly completion row"); }
                }).inRoot(isPlatformPopup()).perform(click());
                String completed = disk.replace(".Tail", ".draftOnly"), draft = disk.replace(".Tail", ".draTail");
                try { await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(completed)); }
                catch (AssertionError failure) {
                    scenario.onActivity(a -> { IdeCodeEditor e = editor(a.findViewById(android.R.id.content));
                        System.out.println("Completion after click: text=" + e.getText() + " offset=" + e.getSelectionStart()
                            + " focus=" + e.hasFocus() + " editable=" + e.isEditable()
                            + " status=" + ((TextView)a.findViewById(R.id.ide_java_completion_status)).getText()); });
                    throw failure;
                }
                assertEquals(disk, read(source)); assertEquals(helperDisk, read(helper));
                menu(scenario, context, R.string.ide_undo);
                await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft));
                menu(scenario, context, R.string.ide_redo);
                await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(completed));
                awaitIdle(language, baseline); SystemClock.sleep(3200); assertEquals(baseline, ids(language));
                prepare(scenario, disk.replace(".Tail", ".draTail")); backspace(scenario, 1);
                SystemClock.sleep(3200); assertEquals(baseline, ids(language)); assertNoPopup(scenario);
                prepare(scenario, disk); type(scenario, "dra"); awaitPopup(scenario); backspace(scenario, 2);
                SystemClock.sleep(3200); assertEquals(baseline, ids(language)); assertNoPopup(scenario);
                metrics.put("hidden_popup_and_bulk_delete_do_not_request", true);
                prepare(scenario, disk); type(scenario, "dra"); Group moved = awaitGroup(language, baseline, 90000);
                scenario.onActivity(a -> editor(a.findViewById(android.R.id.content)).setSelection(0));
                awaitGone(moved); awaitIdle(language, baseline); assertNoPopup(scenario);
                prepare(scenario, disk); type(scenario, "dra"); Group switched = awaitGroup(language, baseline, 90000);
                await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), helper.getPath(), false));
                awaitGone(switched); awaitIdle(language, baseline);
                await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), source.getPath(), false));
                prepare(scenario, disk); type(scenario, "dra"); Group recreated = awaitGroup(language, baseline, 90000);
                scenario.recreate(); awaitGone(recreated); awaitIdle(language, baseline);
                await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null
                    && editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft));
                SystemClock.sleep(3200); assertEquals(baseline, ids(language)); assertNoPopup(scenario);
                automaticSetting(scenario, context, false); prepare(scenario, disk); type(scenario, "dra");
                SystemClock.sleep(3200); assertEquals(baseline, ids(language));
                File properties = new File(project, "gradle.properties"); workspace.write(properties, read(properties) + "\nauto.completion.changed=true\n");
                automaticSetting(scenario, context, true); prepare(scenario, disk); type(scenario, "dra");
                await(scenario, a -> ((TextView)a.findViewById(R.id.ide_java_completion_status)).getText().toString().contains(a.getString(R.string.ide_model_stale)));
                assertEquals(baseline, ids(language)); assertNoPopup(scenario); automaticSetting(scenario, context, false);
            }
            awaitIdle(language, baseline); assertTrue("Overlapping language requests: " + peak, peak.get() <= 1);
            metrics.put("maximum_new_language_task_directories", peak.get()); metrics.put("observed_native_requests", observed.size());
            metrics.put("other_unsaved_draft_semantic_member_selected", true); metrics.put("whole_token_replacement_single_undo_redo", true);
            metrics.put("drafts_never_saved", disk.equals(read(source)) && helperDisk.equals(read(helper)));
            try (OutputStream out = new FileOutputStream(new File(context.getCacheDir(), "ide-auto-completion-metrics.json"))) {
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
            if (keepFixture) {
                workspace.write(configuration, originalProperties);
                System.out.println("Retained completion fixture=" + project.getName());
            }
            if (!keepFixture && !IdeJobStore.active(jobs.read())) {
                StringBuilder key = new StringBuilder();
                for (byte b : java.security.MessageDigest.getInstance("SHA-256").digest(project.getCanonicalPath().getBytes(StandardCharsets.UTF_8))) key.append(String.format(Locale.ROOT, "%02x", b & 255));
                File model = new File(context.getFilesDir(), "ide-project-models/" + key + ".json");
                model.delete(); new File(model.getPath() + ".bak").delete(); new File(model.getPath() + ".new").delete(); workspace.deleteProject(project);
            }
        }
    }
    private static void prepare(ActivityScenario<IdeActivity> scenario, String disk) {
        edit(scenario, disk);
        await(scenario, a -> editor(a.findViewById(android.R.id.content)).isEditable());
        scenario.onActivity(a -> { IdeCodeEditor e = editor(a.findViewById(android.R.id.content)); e.requestFocus(); e.setSelection(disk.indexOf("Tail")); });
    }
    private static void type(ActivityScenario<IdeActivity> scenario, String text) {
        scenario.onActivity(a -> { IdeCodeEditor e = editor(a.findViewById(android.R.id.content));
            io.github.rosemoe.sora.text.CharPosition at = e.getCursor().left(); e.getText().insert(at.line, at.column, text); });
    }
    private static void backspace(ActivityScenario<IdeActivity> scenario, int count) {
        scenario.onActivity(a -> { IdeCodeEditor e = editor(a.findViewById(android.R.id.content));
            int offset = e.getSelectionStart(); e.getText().delete(offset - count, offset); });
    }
    private static void assertCandidate(ActivityScenario<IdeActivity> scenario, String label, boolean expected) {
        onView(isAssignableFrom(ListView.class)).inRoot(isPlatformPopup()).check((view, error) -> {
            if (error != null) throw error;
            android.widget.ListAdapter adapter = ((ListView)view).getAdapter();
            boolean present = false;
            for (int i = 0; i < adapter.getCount(); i++) {
                Object item = adapter.getItem(i);
                if (item instanceof io.github.rosemoe.sora.lang.completion.CompletionItem
                    && label.contentEquals(((io.github.rosemoe.sora.lang.completion.CompletionItem)item).label)) present = true;
            }
            assertEquals(label, expected, present);
        });
    }
    private static void awaitPopup(ActivityScenario<IdeActivity> scenario) {
        long end = SystemClock.uptimeMillis() + 120000;
        AtomicReference<String> last = new AtomicReference<>();
        while (SystemClock.uptimeMillis() < end) {
            AtomicBoolean shown = new AtomicBoolean();
            scenario.onActivity(a -> {
                last.set(((TextView)a.findViewById(R.id.ide_java_completion_status)).getText().toString());
                shown.set(editor(a.findViewById(android.R.id.content)).getComponent(EditorAutoCompletion.class).isShowing());
            });
            if (shown.get()) return; SystemClock.sleep(100);
        }
        fail("Native completion popup did not appear: " + last.get() + "\n" + completionError(scenario));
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
        scenario.onActivity(a -> assertFalse(editor(a.findViewById(android.R.id.content)).getComponent(EditorAutoCompletion.class).isShowing()));
    }
    private static void automaticSetting(ActivityScenario<IdeActivity> scenario, Context context, boolean value) {
        menu(scenario, context, R.string.ide_editor_settings);
        onView(withText(context.getString(R.string.ide_java_completion_enable))).inRoot(isDialog()).perform(scrollTo(), click());
        onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
        assertEquals(value, IdeEditorSettings.load(context).automaticJavaCompletion);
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
        }).inRoot(isPlatformPopup()).onChildView(withText(title)).perform(click());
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
