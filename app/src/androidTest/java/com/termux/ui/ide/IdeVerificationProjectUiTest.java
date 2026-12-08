package com.termux.ui.ide;

import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.espresso.ViewInteraction;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.platform.IdePreference;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;
import org.hamcrest.Description;
import org.hamcrest.TypeSafeMatcher;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.*;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static com.termux.ui.ide.IdeOriginalModelUiTest.*;
import static org.hamcrest.Matchers.*;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Explicitly selected verification on the development emulator. */
@RunWith(AndroidJUnit4.class)
public class IdeVerificationProjectUiTest {
    private static final String NAME = "verfication";
    private static final String PACKAGE = "com.example.verfication";
    private static final String APP_PATH = "app/src/main/";
    private static final String JAVA_PATH = APP_PATH + "java/com/example/verfication/";
    private final Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();

    @Test(timeout = 240000)
    public void deleteArchivedProjectsAndCreateFromWelcome() throws Exception {
        requireOptIn();
        String backup = InstrumentationRegistry.getArguments().getString("backup");
        String digest = InstrumentationRegistry.getArguments().getString("backupSha256");
        assertNotNull(backup);
        assertTrue(backup.matches("ide-verification-backup\\.[A-Za-z0-9]+/projects\\.tar"));
        File archive = new File(app.getFilesDir(), backup);
        assertTrue(archive.isFile());
        assertEquals(digest, sha256(archive));
        Set<String> archived = new TreeSet<>(Arrays.asList("ImportedProject", "MyApplicationV",
            "RainbowVulkanSnake", "VerifyWelcome", "ui-to-string-3dffee38-7028-4340-be02-31eb707dd759"));
        IdeWorkspace workspace = workspace();
        List<File> old = workspace.projects();
        for (File file : old) assertTrue(file.getName(), archived.contains(file.getName()));
        assertFalse(IdeJobStore.active(new IdeJobStore(app).read()));
        List<String> removed = new ArrayList<>();
        IdeProjectStartup startup = IdeProjectStartup.load(app);
        boolean enabled = IdePreference.isEnabled(app);
        IdePreference.setEnabled(app, true);
        IdeProjectStartup.save(app, false, startup.confirm);
        try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app, IdeActivity.class))) {
            for (File file : old) {
                openProject(scenario, file);
                projectMenu(scenario, R.string.ide_delete_project);
                onView(withText(app.getString(R.string.ide_delete_warning, file.getName()) + "\n\n" + file.getAbsolutePath()))
                    .inRoot(isDialog()).check(matches(isDisplayed()));
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                await(scenario, a -> !file.exists() && hasControl(a, R.string.ide_new_project));
                removed.add(file.getName());
            }
            assertTrue(workspace.projects().isEmpty());

            clickControl(scenario, R.string.ide_new_project);
            onView(withText(app.getString(R.string.ide_android_project))).inRoot(isDialog()).perform(click());
            await(scenario, a -> a.getSupportFragmentManager().findFragmentByTag("ide-template-wizard") != null, 90000);
            onView(withId(R.id.ide_template_kind)).inRoot(isDialog()).perform(scrollTo(), click());
            onData(equalTo(app.getString(R.string.ide_template_platform))).inRoot(isPlatformPopup()).perform(click());
            field(R.id.ide_template_name, NAME);
            field(R.id.ide_template_package, PACKAGE);
            onView(withId(R.id.ide_template_kts)).inRoot(isDialog()).perform(scrollTo()).check((view, error) -> {
                if (error != null) throw error;
                if (((CheckBox) view).isChecked()) view.performClick();
            });
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            File project = workspace.project(NAME);
            await(scenario, a -> new File(project, ".termux-ide.properties").isFile());
            assertEquals(List.of(project), workspace.projects());
            assertTrue(new File(project, JAVA_PATH + "MainActivity.java").isFile());
            assertTrue(new File(project, APP_PATH + "res/layout/activity_main.xml").isFile());
            assertTrue(new File(project, "gradlew").canExecute());
        } finally {
            IdeProjectStartup.save(app, startup.autoOpen, startup.confirm);
            IdePreference.setEnabled(app, enabled);
        }
        record("reset", new JSONObject().put("deleted_in_ui", new JSONArray(removed))
            .put("archive", archive.getPath()).put("archive_sha256", digest)
            .put("project", NAME).put("created_with_platform_template_in_ui", true));
    }

    @Test(timeout = 810000)
    public void syncAndBuildFromWorkspace() throws Exception {
        requireOptIn();
        File project = verificationProject();
        assertTrue(new File(project, JAVA_PATH + "VerificationActions.java").isFile());
        IdeJobStore jobs = new IdeJobStore(app);
        assertFalse(IdeJobStore.active(jobs.read()));
        IdeProjectStartup startup = IdeProjectStartup.load(app);
        boolean enabled = IdePreference.isEnabled(app);
        IdePreference.setEnabled(app, true);
        IdeProjectStartup.save(app, false, startup.confirm);
        JSONObject proof = new JSONObject();
        try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app, IdeActivity.class))) {
            openProject(scenario, project);
            IdeProjectModelStore store = new IdeProjectModelStore(app.getFilesDir());
            String toolchain = new IdeToolchain(app).identity();
            String previous = jobs.read().getProperty("id");
            long started = SystemClock.elapsedRealtime();
            projectAction(scenario, R.string.ide_sync_project);
            Properties sync = awaitJob(jobs, previous, "sync", 480000);
            JSONObject model = store.readForLanguage(project, toolchain);
            assertEquals("debug", new IdeGradleTargets(model).selections().getString(":app"));
            proof.put("sync_job", sync.getProperty("id")).put("sync_ms", SystemClock.elapsedRealtime() - started);

            previous = sync.getProperty("id");
            started = SystemClock.elapsedRealtime();
            projectAction(scenario, R.string.ide_build);
            await(scenario, a -> a.findViewById(R.id.ide_gradle_target_list) != null);
            onData(hasToString(":app · debug ✓")).inAdapterView(withId(R.id.ide_gradle_target_list))
                .onChildView(withId(R.id.ide_gradle_execute)).perform(click());
            await(scenario, a -> a.findViewById(R.id.ide_build_log_panel) != null
                && a.findViewById(R.id.ide_build_log_panel).isShown());
            Properties build = awaitJob(jobs, previous, "build", 285000);
            assertEquals(":app:assembleDebug", build.getProperty("gradleTask"));
            File apk = new File(build.getProperty("apk.0"));
            assertTrue(apk.isFile());
            try (ZipFile contents = new ZipFile(apk)) {
                assertNotNull(contents.getEntry("classes.dex"));
                assertNotNull(contents.getEntry("lib/arm64-v8a/libsnake.so"));
                assertNotNull(contents.getEntry("res/layout/activity_main.xml"));
            }
            proof.put("build_job", build.getProperty("id")).put("build_ms", SystemClock.elapsedRealtime() - started)
                .put("apk", apk.getPath()).put("apk_sha256", sha256(apk)).put("apk_bytes", apk.length())
                .put("log_opened_during_build", true).put("native_library_packaged", true);
        } finally {
            IdeProjectStartup.save(app, startup.autoOpen, startup.confirm);
            IdePreference.setEnabled(app, enabled);
        }
        record("build", proof);
    }

    @Test(timeout = 260000)
    public void verifyNavigationCompletionAndLayout() throws Exception {
        requireOptIn();
        File project = verificationProject();
        File main = new File(project, JAVA_PATH + "MainActivity.java");
        File actions = new File(project, JAVA_PATH + "VerificationActions.java");
        File layout = new File(project, APP_PATH + "res/layout/activity_main.xml");
        String source = read(main), actionSource = read(actions), xml = read(layout);
        IdeProjectStartup startup = IdeProjectStartup.load(app);
        boolean enabled = IdePreference.isEnabled(app);
        IdePreference.setEnabled(app, true);
        IdeProjectStartup.save(app, false, startup.confirm);
        try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app, IdeActivity.class))) {
            openProject(scenario, project);
            openFolders(scenario, "app", "src", "main", "java", "com", "example", NAME);
            open(scenario, main, source);
            int javaCaret = source.indexOf("VerificationActions.message") + "VerificationActions.me".length();
            assertTrue(javaCaret > 0);
            scenario.onActivity(a -> editor(a.findViewById(android.R.id.content)).setSelection(javaCaret));
            menu(scenario, app, R.string.ide_java_complete);
            selectLanguageResult(scenario, text -> text.startsWith("message\n"), "Java message completion");
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().contains("VerificationActions.message("));
            // Reset the editor draft before checking the declaration against the stored project.
            scenario.onActivity(a -> {
                IdeCodeEditor editor = editor(a.findViewById(android.R.id.content));
                if (!source.contentEquals(editor.getText())) editor.getText().replace(0, editor.length(), source);
                editor.setSelection(source.indexOf("VerificationActions.message") + "VerificationActions.mess".length());
            });
            menu(scenario, app, R.string.ide_java_definition);
            selectLanguageResult(scenario, text -> text.contains("VerificationActions.java:"), "Java definition");
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(actionSource));
            menu(scenario, app, R.string.ide_navigation_back);
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(source));

            final boolean[] treeVisible = {false};
            scenario.onActivity(a -> treeVisible[0] = a.findViewById(R.id.ide_file_tree).isShown());
            if (!treeVisible[0]) projectAction(scenario, R.string.ide_files);
            openFolders(scenario, "res", "layout");
            open(scenario, layout, xml);
            int xmlCaret = xml.indexOf("@string/verification_title") + "@string/verification_ti".length();
            assertTrue(xmlCaret > 0);
            scenario.onActivity(a -> editor(a.findViewById(android.R.id.content)).setSelection(xmlCaret));
            menu(scenario, app, R.string.ide_xml_complete);
            selectLanguageResult(scenario, text -> text.startsWith("@string/verification_title\n"),
                "XML resource completion");
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(xml));

            menu(scenario, app, R.string.ide_layout_designer);
            await(scenario, a -> designerHasText("IDE Verification"));
            onView(withId(R.id.ide_designer_panes)).inRoot(isDialog()).check((view, error) -> {
                if (error != null) throw error;
                IdeCodeEditor code = view.findViewById(R.id.ide_designer_code);
                View preview = view.findViewById(R.id.ide_designer_preview_pane);
                assertTrue(code.isShown() && preview.isShown());
                boolean wide = view.getWidth() / view.getResources().getDisplayMetrics().density >= 620;
                assertEquals(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL, ((LinearLayout) view).getOrientation());
                assertTrue(wide ? Math.abs(code.getWidth() - preview.getWidth()) <= 1
                    : Math.abs(code.getHeight() - preview.getHeight()) <= 1);
            });
            tapDesigner(onView(withText(R.string.ide_designer_code_mode)));
            await(scenario, a -> !designerView(R.id.ide_designer_preview_pane).isShown());
            tapDesigner(onView(withId(R.id.ide_designer_code)));
            await(scenario, a -> {
                IdeCodeEditor editor = designerView(R.id.ide_designer_code);
                return editor.hasFocus() && editor.hasWindowFocus();
            });
            scenario.onActivity(a -> {
                IdeCodeEditor editor = designerView(R.id.ide_designer_code);
                editor.setSelection(editor.length());
            });
            onView(withId(R.id.ide_designer_code)).inRoot(isDialog()).perform(pressKey(KeyEvent.KEYCODE_SPACE));
            await(scenario, a -> designerCodeEquals(xml + " "));
            undoDesigner(scenario);
            await(scenario, a -> designerCodeEquals(xml));
            tapDesigner(onView(withText(R.string.ide_designer_preview_mode)));
            await(scenario, a -> !designerView(R.id.ide_designer_code).isShown());
            tapDesigner(onView(withText(R.string.ide_designer_split_mode)));
            await(scenario, a -> designerView(R.id.ide_designer_code).isShown()
                && designerView(R.id.ide_designer_preview_pane).isShown());
            saveDesignerScreenshot();
            String editedXml = xml.replace("@string/verification_title", "Split preview test");
            assertNotEquals(xml, editedXml);
            changeDesignerCode(editedXml);
            await(scenario, a -> designerHasText("Split preview test"));
            changeDesignerCode(editedXml + "<");
            await(scenario, a -> {
                View button = designerView(android.R.id.button1);
                TextView message = designerView(R.id.ide_designer_status);
                return button != null && !button.isEnabled() && message != null
                    && message.getText().toString().contains(app.getString(R.string.ide_designer_invalid_xml, ""))
                    && designerHasText("Split preview test");
            });
            undoDesigner(scenario);
            await(scenario, a -> designerCodeEquals(editedXml));
            undoDesigner(scenario);
            await(scenario, a -> designerCodeEquals(xml) && designerHasText("IDE Verification"));
            onView(withId(R.id.ide_designer_tree)).inRoot(isDialog()).check(matches(not(isDisplayed())));
            tapDesigner(onView(withId(R.id.ide_designer_toggle_tree)));
            onView(withId(R.id.ide_designer_tree)).inRoot(isDialog()).check((view, error) -> {
                if (error != null) throw error;
                assertEquals(5, ((ViewGroup) view).getChildCount());
            });
            tapDesigner(onView(withId(R.id.ide_designer_add)));
            onView(withId(R.id.ide_designer_tree)).inRoot(isDialog()).check((view, error) -> {
                if (error != null) throw error;
                assertEquals(6, ((ViewGroup) view).getChildCount());
            });
            undoDesigner(scenario);
            await(scenario, a -> designerCodeEquals(xml));
            verifyDesignerPreviewScale(scenario);
            changeDesignerCode(editedXml);
            await(scenario, a -> {
                View apply = designerView(android.R.id.button1);
                return apply != null && apply.isEnabled() && designerHasText("Split preview test");
            });
            tapDesigner(onView(withId(android.R.id.button1)));
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(editedXml));
            menu(scenario, app, R.string.ide_undo);
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(xml));
            assertEquals(xml, read(layout));
            assertEquals(source, read(main));
        } finally {
            IdeProjectStartup.save(app, startup.autoOpen, startup.confirm);
            IdePreference.setEnabled(app, enabled);
        }
        record("editor", new JSONObject().put("java_completion", true).put("go_to_definition_and_back", true)
            .put("xml_resource_completion", true).put("designer_preview_and_undo", true)
            .put("designer_keyboard_input", true)
            .put("designer_mode_switch_and_live_xml_preview", true).put("invalid_xml_keeps_previous_preview", true)
            .put("designer_actual_size_and_two_axis_scroll", true)
            .put("apply_to_editor_and_undo", true)
            .put("files_unchanged", true));
    }

    private void saveDesignerScreenshot() throws Exception {
        Bitmap screenshot = InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
        assertNotNull(screenshot);
        try (FileOutputStream stream = new FileOutputStream(new File(app.getCacheDir(), "ide-designer-split.png"))) {
            assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG, 100, stream));
        } finally {
            screenshot.recycle();
        }
    }

    private static void tapDesigner(ViewInteraction control) {
        int[] point = new int[2];
        control.inRoot(isDialog()).check((view, error) -> {
            if (error != null) throw error;
            assertTrue(view.isShown() && view.isEnabled());
            view.getLocationOnScreen(point);
            point[0] += view.getWidth() / 2;
            point[1] += view.getHeight() / 2;
        });
        UiAutomation automation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        long down = SystemClock.uptimeMillis();
        injectDesignerTouch(automation, down, MotionEvent.ACTION_DOWN, point[0], point[1]);
        injectDesignerTouch(automation, down, MotionEvent.ACTION_UP, point[0], point[1]);
    }

    private static void injectDesignerTouch(UiAutomation automation, long down, int action, int x, int y) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try { assertTrue(automation.injectInputEvent(event, true)); }
        finally { event.recycle(); }
    }

    private void verifyDesignerPreviewScale(ActivityScenario<IdeActivity> scenario) {
        selectDesignerPreviewScale(R.string.ide_designer_preview_actual);
        await(scenario, a -> designerView(R.id.ide_designer_canvas).getScaleX() == 1f);
        int[] start = new int[2];
        scenario.onActivity(a -> {
            View canvas = designerView(R.id.ide_designer_canvas);
            View viewport = (View) canvas.getParent();
            float density = canvas.getResources().getDisplayMetrics().density;
            assertEquals(Math.round(360 * density), canvas.getWidth());
            assertEquals(Math.round(640 * density), canvas.getHeight());
            assertEquals(1f, canvas.getScaleY(), 0f);
            assertTrue(canvas.getWidth() > viewport.getWidth());
            assertTrue(canvas.getHeight() > viewport.getHeight());
            viewport.getLocationOnScreen(start);
            start[0] += viewport.getWidth() / 2;
            start[1] += viewport.getHeight() / 2;
        });
        UiAutomation automation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        long down = SystemClock.uptimeMillis();
        injectDesignerTouch(automation, down, MotionEvent.ACTION_DOWN, start[0], start[1]);
        for (int i = 1; i <= 4; i++) {
            injectDesignerTouch(automation, down, MotionEvent.ACTION_MOVE, start[0] - 30 * i, start[1] - 30 * i);
        }
        injectDesignerTouch(automation, down, MotionEvent.ACTION_UP, start[0] - 120, start[1] - 120);
        await(scenario, a -> {
            View viewport = (View) designerView(R.id.ide_designer_canvas).getParent();
            return viewport.getScrollX() > 0 && viewport.getScrollY() > 0;
        });
        selectDesignerPreviewScale(R.string.ide_designer_preview_fit);
        await(scenario, a -> {
            View canvas = designerView(R.id.ide_designer_canvas);
            View viewport = (View) canvas.getParent();
            return canvas.getScaleX() < 1f && viewport.getScrollX() == 0 && viewport.getScrollY() == 0;
        });
    }

    private void selectDesignerPreviewScale(int scale) {
        tapDesigner(onView(withContentDescription(R.string.ide_designer_options)));
        clickPopup(app.getString(R.string.ide_designer_preview_scale));
        clickPopup(app.getString(scale));
    }

    private static void changeDesignerCode(String text) {
        onView(withId(R.id.ide_designer_code)).inRoot(isDialog()).check((view, error) -> {
            if (error != null) throw error;
            IdeCodeEditor code = (IdeCodeEditor) view;
            code.whenReady(() -> code.getText().replace(0, code.length(), text));
        });
    }

    private void undoDesigner(ActivityScenario<IdeActivity> scenario) {
        final boolean[] direct = {false};
        scenario.onActivity(a -> {
            View panes = designerView(R.id.ide_designer_panes);
            direct[0] = panes.getWidth() / panes.getResources().getDisplayMetrics().density >= 424;
        });
        if (direct[0]) tapDesigner(onView(withContentDescription(R.string.ide_undo)));
        else {
            tapDesigner(onView(withContentDescription(R.string.ide_designer_options)));
            clickPopup(app.getString(R.string.ide_undo));
        }
    }

    private static boolean designerCodeEquals(String text) {
        IdeCodeEditor code = designerView(R.id.ide_designer_code);
        return code != null && text.contentEquals(code.getText());
    }

    private static <T extends View> T designerView(int id) {
        List<View> windows = android.view.inspector.WindowInspector.getGlobalWindowViews();
        for (int i = windows.size() - 1; i >= 0; i--) {
            T view = windows.get(i).findViewById(id);
            if (view != null) return view;
        }
        return null;
    }

    @Test(timeout = 240000)
    public void preparesNativeToolsAndAllPinnedComponentsFromToolchain() throws Exception {
        requireOptIn();
        File project = verificationProject();
        IdeProjectStartup startup = IdeProjectStartup.load(app);
        boolean enabled = IdePreference.isEnabled(app);
        IdePreference.setEnabled(app, true);
        IdeProjectStartup.save(app, false, startup.confirm);
        int archiveCount;
        try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app, IdeActivity.class))) {
            openProject(scenario, project);
            projectAction(scenario, R.string.ide_preferences);
            clickControl(scenario, R.string.ide_preferences_toolchain);
            IdeJobStore jobs = new IdeJobStore(app);
            assertFalse(IdeJobStore.active(jobs.read()));
            Properties prepared = prepareToolchain(scenario, jobs, jobs.read().getProperty("id"));
            IdeToolchain tools = new IdeToolchain(app);
            for (String tool : new String[] {"aapt2", "ctags", "git", "ssh", "clang", "clang++", "clangd", "cmake", "ninja"}) {
                assertTrue(tool, new File(tools.prefix, "bin/" + tool).canExecute());
            }
            Map<File, Long> archives = installedToolchainArchives();
            archiveCount = archives.size();
            assertTrue(archives.size() >= 10);
            Properties repeated = prepareToolchain(scenario, jobs, prepared.getProperty("id"));
            for (Map.Entry<File, Long> entry : archives.entrySet()) {
                assertEquals(entry.getKey().getName(), entry.getValue().longValue(), entry.getKey().lastModified());
            }
            assertTrue(jobs.log(repeated).contains("All required Termux packages already installed"));
            assertTrue(jobs.log(repeated).contains("Existing compatible SDK reused"));
        } finally {
            IdeProjectStartup.save(app, startup.autoOpen, startup.confirm);
            IdePreference.setEnabled(app, enabled);
        }
        record("toolchain", new JSONObject().put("prepared_from_preferences", true)
            .put("native_tools", true).put("all_production_pins_verified", true)
            .put("installed_archives", archiveCount).put("repeat_reused_installed_archives", true));
    }

    private Properties prepareToolchain(ActivityScenario<IdeActivity> scenario, IdeJobStore jobs, String previous) throws Exception {
        clickControl(scenario, R.string.ide_prepare_tools);
        onView(withText(R.string.ide_accept_prepare)).inRoot(isDialog()).perform(click());
        Properties prepared = awaitJob(jobs, previous, "prepare", "", 105000);
        String log = jobs.log(prepared);
        for (String component : new String[] {"Gradle Tooling", "Java language", "XML language", "Android resources",
                "Tree-sitter", "Layout preview", "Project templates", "Template gallery", "Runtime logs", "Java debugger"}) {
            assertTrue(log, log.contains(component + " ready"));
        }
        return prepared;
    }

    private Map<File, Long> installedToolchainArchives() throws Exception {
        Map<File, Long> result = new LinkedHashMap<>();
        File directory = new File(app.getFilesDir(), "ide-components/install");
        for (String group : new String[] {"tooling", "java", "xml", "resources", "syntax", "drawables", "templates", "logsender", "debug"}) {
            for (String name : app.getAssets().list("ide/" + group)) {
                if (!name.endsWith(".properties")) continue;
                Properties pin = new Properties();
                try (InputStream input = app.getAssets().open("ide/" + group + "/" + name)) { pin.load(input); }
                String hash = pin.getProperty("sha256");
                assertNotNull(group + "/" + name, hash);
                File[] matches = directory.listFiles((parent, file) -> file.endsWith("-" + hash + ".jar"));
                assertNotNull(matches);
                assertEquals(group + "/" + name, 1, matches.length);
                File installed = matches[0];
                assertEquals(Long.parseLong(pin.getProperty("size")), installed.length());
                assertEquals(hash, sha256(installed));
                result.put(installed, installed.lastModified());
            }
        }
        return result;
    }

    @Test(timeout = 110000)
    public void jniNavigatesNamedExportsAndOverloadsInBothDirections() throws Exception {
        requireOptIn();
        File project = verificationProject();
        File java = new File(project, APP_PATH + "java/com/termux/examples/vulkansnake/GameNative.java");
        File cpp = new File(project, APP_PATH + "cpp/vulkan_renderer.cpp");
        String javaText = read(java), cppText = read(cpp);
        String prefix = "Java_com_termux_examples_vulkansnake_GameNative_";
        int closing = javaText.lastIndexOf('}');
        String javaDraft = javaText.substring(0, closing)
            + "    public static native int map_value(int value);\n"
            + "    public static native int map_value(long value);\n" + javaText.substring(closing);
        String cppDraft = cppText.replace("JNIEXPORT void JNICALL " + prefix + "reset", "JNIEXPORT void JNICALL /*🐍*/ " + prefix + "reset")
            + "\nextern \"C\" JNIEXPORT jint JNICALL " + prefix + "map_1value__I(JNIEnv*,jclass,jint value){return value;}\n"
            + "extern \"C\" JNIEXPORT jint JNICALL " + prefix + "map_1value__J(JNIEnv*,jclass,jlong value){return (jint)value;}\n";
        int javaShort = javaDraft.indexOf("reset("), cppShort = cppDraft.indexOf(prefix + "reset(");
        int javaLong = javaDraft.indexOf("map_value(long value)"), cppLong = cppDraft.indexOf(prefix + "map_1value__J(");
        assertTrue(javaShort > 0 && cppShort > 0 && javaLong > 0 && cppLong > 0);
        IdeProjectStartup startup = IdeProjectStartup.load(app);
        boolean enabled = IdePreference.isEnabled(app);
        IdePreference.setEnabled(app, true);
        IdeProjectStartup.save(app, false, startup.confirm);
        try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app, IdeActivity.class))) {
            openProject(scenario, project);
            openFolders(scenario, "app", "src", "main", "cpp");
            open(scenario, cpp, cppText);
            scenario.onActivity(a -> workspaceEditor(a).getText().replace(0, cppText.length(), cppDraft));
            openFolders(scenario, "java", "com", "termux", "examples", "vulkansnake");
            open(scenario, java, javaText);
            scenario.onActivity(a -> {
                workspaceEditor(a).getText().replace(0, javaText.length(), javaDraft);
                workspaceEditor(a).setSelection(javaShort + 2);
            });
            menu(scenario, app, R.string.ide_jni_navigation);
            waitForCodePosition(scenario, cppDraft, cppShort);
            menu(scenario, app, R.string.ide_jni_navigation);
            waitForCodePosition(scenario, javaDraft, javaShort);
            scenario.onActivity(a -> workspaceEditor(a).setSelection(javaLong + 2));
            menu(scenario, app, R.string.ide_jni_navigation);
            waitForCodePosition(scenario, cppDraft, cppLong);
            menu(scenario, app, R.string.ide_jni_navigation);
            waitForCodePosition(scenario, javaDraft, javaLong);
            menu(scenario, app, R.string.ide_navigation_back);
            waitForCodePosition(scenario, cppDraft, cppLong);
            menu(scenario, app, R.string.ide_navigation_back);
            waitForCodePosition(scenario, javaDraft, javaLong + 2);
        } finally {
            IdeProjectStartup.save(app, startup.autoOpen, startup.confirm);
            IdePreference.setEnabled(app, enabled);
        }
        assertEquals(javaText, read(java));
        assertEquals(cppText, read(cpp));
        record("jni", new JSONObject().put("named_export_both_directions", true).put("long_overload_both_directions", true)
            .put("dirty_java_and_cpp_and_utf16_cursor", true).put("history_and_files_unchanged", true));
    }

    @Test(timeout = 110000)
    public void jniNavigatesRegisteredOverloadsAndTablePointers() throws Exception {
        verifyJniRegistrationRows("jni-registrations");
    }

    @Test(timeout = 110000)
    public void jniNavigatesMacroGeneratedRows() throws Exception {
        verifyJniRegistrationRows("jni-macro-rows");
    }

    @Test(timeout = 110000)
    public void jniNavigatesRuntimeArrayWithFixedSlotAssignments() throws Exception {
        verifyJniRegistrationRows("jni-runtime-array");
    }

    private void verifyJniRegistrationRows(String evidence) throws Exception {
        requireOptIn();
        boolean macros = evidence.equals("jni-macro-rows");
        boolean runtime = evidence.equals("jni-runtime-array");
        File project = verificationProject();
        File java = new File(project, APP_PATH + "java/com/termux/examples/vulkansnake/GameNative.java");
        File cpp = new File(project, APP_PATH + "cpp/vulkan_renderer.cpp");
        String javaText = read(java), cppText = read(cpp);
        int closing = javaText.lastIndexOf('}');
        String intMethod = macros ? "explicitBridge" : "bridge";
        String longMethod = macros ? "pastedBridge" : "bridge";
        String intFunction = "registeredInt";
        String longFunction = macros ? "fixture_" + longMethod : "registeredLong";
        String javaDraft = javaText.substring(0, closing)
            + "    public static native void " + intMethod + "(int value);\n"
            + "    public static native String[] " + longMethod + "(long value);\n" + javaText.substring(closing);
        String definitions = macros ? "\n#define ROW(name, signature, function) {name, signature, reinterpret_cast<void*>(function)}\n"
            + "#define PASTED(prefix, method, signature) \\\n"
            + "  {#method, signature, reinterpret_cast<void*>(prefix ## _ ## method)}\n"
            + "#define ROWS(array) ((int) (sizeof(array) / sizeof((array)[0])))\n" : "";
        String entries = macros ? "    ROW(\"explicitBridge\", \"(I)V\", &registeredInt),\n"
            + "    PASTED(fixture, pastedBridge, \"(J)[Ljava/lang/String;\"),\n"
            + "    PASTED(wrong, pastedBridge, \"(J)I\"),\n"
            : "    {\"bridge\", \"(I)V\", reinterpret_cast<void*>(&registeredInt)},\n"
            + "    {\"bridge\", \"(J)[Ljava/lang/String;\", (void*)registeredLong},\n"
            + "    {\"bridge\", \"(J)I\", (void*)wrongReturn},\n";
        String count = macros ? "ROWS(bridgeMethods)" : "sizeof(bridgeMethods) / sizeof(bridgeMethods[0])";
        String classLookup = "    jclass game = env->FindClass(\"com/termux/examples/vulkansnake/GameNative\");\n";
        String registration = runtime ? "static void registerBridge(JNIEnv* env) {\n" + classLookup
            + "    JNINativeMethod bridgeMethods[3]{};\n"
            + "    bridgeMethods[1] = JNINativeMethod{\"bridge\", \"(J)[Ljava/lang/String;\", (void*)registeredLong};\n"
            + "    bridgeMethods[0] = {\"bridge\", \"(I)V\", (void*)supersededInt};\n"
            + "    bridgeMethods[0] = {\"bridge\", \"(I)V\", reinterpret_cast<void*>(&registeredInt)};\n"
            + "    env->RegisterNatives(game, &bridgeMethods[0], 2);\n}\n"
            : "static const JNINativeMethod bridgeMethods[] = {\n" + entries + "};\n"
            + "static void registerBridge(JNIEnv* env) {\n" + classLookup
            + "    env->RegisterNatives(game, bridgeMethods, " + count + ");\n}\n";
        String cppDraft = cppText + definitions
            + "\nstatic void /*🐍*/ " + intFunction + "(JNIEnv*, jclass, jint) {}\n"
            + "static jobjectArray " + longFunction + "(JNIEnv*, jclass, jlong) { return nullptr; }\n"
            + "static jint " + (macros ? "wrong_" + longMethod : "wrongReturn") + "(JNIEnv*, jclass, jlong) { return 0; }\n"
            + (runtime ? "static void supersededInt(JNIEnv*, jclass, jint) {}\n" : "") + registration;
        int javaInt = javaDraft.indexOf(intMethod + "(int"), javaLong = javaDraft.indexOf(longMethod + "(long");
        int cppInt = cppDraft.indexOf(intFunction + '('), cppLong = cppDraft.indexOf(longFunction + '(');
        int pointer = macros ? cppDraft.indexOf("pastedBridge,") + 2 : cppDraft.lastIndexOf(longFunction) + 2;
        assertTrue(javaInt > 0 && javaLong > 0 && cppInt > 0 && cppLong > 0 && pointer > cppLong);
        IdeProjectStartup startup = IdeProjectStartup.load(app);
        boolean enabled = IdePreference.isEnabled(app);
        IdePreference.setEnabled(app, true);
        IdeProjectStartup.save(app, false, startup.confirm);
        try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app, IdeActivity.class))) {
            openProject(scenario, project);
            openFolders(scenario, "app", "src", "main", "cpp");
            open(scenario, cpp, cppText);
            scenario.onActivity(a -> workspaceEditor(a).getText().replace(0, cppText.length(), cppDraft));
            openFolders(scenario, "java", "com", "termux", "examples", "vulkansnake");
            open(scenario, java, javaText);
            scenario.onActivity(a -> {
                workspaceEditor(a).getText().replace(0, javaText.length(), javaDraft);
                workspaceEditor(a).setSelection(javaInt + 2);
            });
            menu(scenario, app, R.string.ide_jni_navigation);
            waitForCodePosition(scenario, cppDraft, cppInt);
            menu(scenario, app, R.string.ide_jni_navigation);
            waitForCodePosition(scenario, javaDraft, javaInt);
            scenario.onActivity(a -> workspaceEditor(a).setSelection(javaLong + 2));
            menu(scenario, app, R.string.ide_jni_navigation);
            waitForCodePosition(scenario, cppDraft, cppLong);
            scenario.onActivity(a -> workspaceEditor(a).setSelection(pointer));
            menu(scenario, app, R.string.ide_jni_navigation);
            waitForCodePosition(scenario, javaDraft, javaLong);
            menu(scenario, app, R.string.ide_navigation_back);
            waitForCodePosition(scenario, cppDraft, pointer);
            menu(scenario, app, R.string.ide_navigation_back);
            waitForCodePosition(scenario, javaDraft, javaLong + 2);
        } finally {
            IdeProjectStartup.save(app, startup.autoOpen, startup.confirm);
            IdePreference.setEnabled(app, enabled);
        }
        assertEquals(javaText, read(java));
        assertEquals(cppText, read(cpp));
        JSONObject result = new JSONObject().put("return_descriptor_disambiguates", true).put("table_pointer_and_history", true)
            .put("dirty_java_and_cpp_and_utf16_cursor", true).put("files_unchanged", true);
        if (macros) {
            result.put("explicit_and_pasted_rows", true).put("verified_sizeof_count_macro", true);
        } else {
            result.put("registered_overloads_both_directions", true);
        }
        if (runtime) result.put("last_write_and_partial_prefix", true);
        record(evidence, result);
    }

    private static void waitForCodePosition(ActivityScenario<IdeActivity> scenario, String source, int position) {
        await(scenario, a -> workspaceEditor(a).getText().toString().equals(source)
            && workspaceEditor(a).getSelectionStart() == position);
    }

    @Test(timeout = 110000)
    public void jniResolvesRegistrationInAnotherTranslationUnit() throws Exception {
        requireOptIn();
        File project = verificationProject();
        File java = new File(project, APP_PATH + "java/com/termux/examples/vulkansnake/GameNative.java");
        File cpp = new File(project, APP_PATH + "cpp/vulkan_renderer.cpp");
        File c = new File(project, APP_PATH + "cpp/snake.c");
        File database = new File(project, "compile_commands.json");
        String javaText = read(java), cppText = read(cpp), cText = read(c);
        int closing = javaText.lastIndexOf('}');
        String javaDraft = javaText.substring(0, closing) + "    public static native int externalStep(int value);\n"
            + javaText.substring(closing);
        String cppDraft = cppText
            + "\nnamespace decoy { int registeredNativeStep(void*, void*, int) { return -1; } }\n"
            + "extern \"C\" int registeredNativeStep(void*, void*, int);\n"
            + "static const JNINativeMethod externalMethods[] = {\n"
            + "    {\"externalStep\", \"(I)I\", reinterpret_cast<void*>(/*🐍*/ &registeredNativeStep)},\n"
            + "};\nstatic void registerExternal(JNIEnv* env) {\n"
            + "    env->RegisterNatives(env->FindClass(\"com/termux/examples/vulkansnake/GameNative\"), externalMethods, 1);\n}\n";
        String cDraft = cText + "\nint /*🐍*/ registeredNativeStep(void *env, void *owner, int value) { return value + 1; }\n";
        int javaMethod = javaDraft.indexOf("externalStep("), definition = cDraft.indexOf("registeredNativeStep(");
        int pointer = cppDraft.lastIndexOf("registeredNativeStep") + 2;
        assertTrue(javaMethod > 0 && definition > 0 && pointer > 2);
        IdeToolchain tools = new IdeToolchain(app);
        assertTrue(new File(tools.prefix, "bin/clangd").canExecute());
        JSONArray commands = new JSONArray();
        for (File source : new File[] {c, cpp}) {
            boolean cxx = source.equals(cpp);
            String driver = new File(tools.prefix, cxx ? "bin/clang++" : "bin/clang").getPath();
            String command = IdeToolchain.quote(driver) + (cxx ? " -std=c++17 -DVK_USE_PLATFORM_ANDROID_KHR -Ivendor" : " -std=c11")
                + " -c " + IdeToolchain.quote(source.getPath());
            commands.put(new JSONObject().put("directory", source.getParentFile().getPath())
                .put("file", source.getPath()).put("command", command));
        }
        Files.write(database.toPath(), commands.toString().getBytes(StandardCharsets.UTF_8),
            StandardOpenOption.CREATE_NEW);
        IdeProjectStartup startup = IdeProjectStartup.load(app);
        boolean enabled = IdePreference.isEnabled(app);
        try {
            IdePreference.setEnabled(app, true);
            IdeProjectStartup.save(app, false, startup.confirm);
            try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app, IdeActivity.class))) {
                openProject(scenario, project);
                openFolders(scenario, "app", "src", "main", "cpp");
                open(scenario, cpp, cppText);
                scenario.onActivity(a -> workspaceEditor(a).getText().replace(0, cppText.length(), cppDraft));
                open(scenario, c, cText);
                scenario.onActivity(a -> workspaceEditor(a).getText().replace(0, cText.length(), cDraft));
                openFolders(scenario, "java", "com", "termux", "examples", "vulkansnake");
                open(scenario, java, javaText);
                scenario.onActivity(a -> {
                    workspaceEditor(a).getText().replace(0, javaText.length(), javaDraft);
                    workspaceEditor(a).setSelection(javaMethod + 2);
                });
                menu(scenario, app, R.string.ide_jni_navigation);
                waitForCodePosition(scenario, cDraft, definition);
                menu(scenario, app, R.string.ide_jni_navigation);
                waitForCodePosition(scenario, javaDraft, javaMethod);
                menu(scenario, app, R.string.ide_navigation_back);
                waitForCodePosition(scenario, cDraft, definition);
                menu(scenario, app, R.string.ide_navigation_back);
                waitForCodePosition(scenario, javaDraft, javaMethod + 2);
                open(scenario, cpp, cppDraft);
                scenario.onActivity(a -> workspaceEditor(a).setSelection(pointer));
                menu(scenario, app, R.string.ide_jni_navigation);
                waitForCodePosition(scenario, javaDraft, javaMethod);
            }
        } finally {
            Files.deleteIfExists(database.toPath());
            IdeProjectStartup.save(app, startup.autoOpen, startup.confirm);
            IdePreference.setEnabled(app, enabled);
        }
        assertEquals(javaText, read(java));
        assertEquals(cppText, read(cpp));
        assertEquals(cText, read(c));
        record("jni-cross-file", new JSONObject().put("cross_translation_unit_both_directions", true)
            .put("same_name_cpp_function_excluded", true).put("table_pointer_and_history", true)
            .put("dirty_java_c_cpp_and_utf16_cursor", true).put("files_unchanged", true));
    }

    @Test(timeout = 110000)
    public void jniResolvesSeparateCallerTableAndImplementation() throws Exception {
        verifyJniSeparateCaller("jni-split-table");
    }

    @Test(timeout = 110000)
    public void jniResolvesMacroWrappedRegistrationAcrossFiles() throws Exception {
        verifyJniSeparateCaller("jni-register-wrapper");
    }

    @Test(timeout = 110000)
    public void jniUsesActiveMacroDefinitionsFromProjectHeader() throws Exception {
        verifyJniSeparateCaller("jni-header-macros");
    }

    @Test(timeout = 110000)
    public void jniFollowsBranchesDynamicSlotsAndExternalFillers() throws Exception {
        verifyJniSeparateCaller("jni-runtime-flow");
    }

    private void verifyJniSeparateCaller(String evidence) throws Exception {
        requireOptIn();
        boolean headerMacros = evidence.equals("jni-header-macros");
        boolean flow = evidence.equals("jni-runtime-flow");
        boolean wrapper = headerMacros || evidence.equals("jni-register-wrapper");
        File project = verificationProject();
        File java = new File(project, APP_PATH + "java/com/termux/examples/vulkansnake/GameNative.java");
        File table = new File(project, APP_PATH + "cpp/vulkan_renderer.cpp");
        File nativeFile = new File(project, APP_PATH + "cpp/snake.c");
        File caller = new File(table.getParentFile(), "jni_navigation_fixture.cpp");
        File header = new File(table.getParentFile(), "jni_navigation_fixture.h");
        File database = new File(project, "compile_commands.json");
        String javaText = read(java), tableText = read(table), nativeText = read(nativeFile);
        int closing = javaText.lastIndexOf('}');
        String javaDraft = javaText.substring(0, closing) + "    public static native int splitStep(int value);\n"
            + javaText.substring(closing);
        String include = headerMacros ? "#include \"" + header.getName() + "\"\n" : "";
        String row = headerMacros ? "    FIXTURE_ROW(\"splitStep\", \"(I)I\", /*🐍*/ &splitNativeStep),\n"
            : "    {\"splitStep\", \"(I)I\", reinterpret_cast<void*>(/*🐍*/ &splitNativeStep)},\n";
        String tableDraft = tableText + "\n" + include + "extern \"C\" int splitNativeStep(void*, void*, int);\n"
            + (flow ? "extern \"C\" void splitFill(JNINativeMethod* out, int slot) {\n"
                + "    out[slot] = {\"splitStep\", \"(I)I\", (void*) /*🐍*/ &splitNativeStep};\n}\n"
                :
            "extern \"C\" const JNINativeMethod splitMethods[] = {\n"
            + row
            + "};\n");
        String nativeDraft = nativeText + "\nint /*🐍*/ splitNativeStep(void *env, void *owner, int value) { return value + 1; }\n";
        String callerText = "// JNI navigation fixture\n";
        String headerText = "#ifndef JNI_NAVIGATION_FIXTURE_H\n#define JNI_NAVIGATION_FIXTURE_H\n"
            + "#define FIXTURE_ROW(name, sig, ptr) {name, sig, reinterpret_cast<void*>(ptr)}\n"
            + "#define FIXTURE_COUNT(array) (sizeof(array) / sizeof((array)[0]))\n"
            + "#if defined(JNI_NAVIGATION_INACTIVE)\n"
            + "#define FIXTURE_REGISTER(env, path, methods, count) \\\n"
            + "    ((env)->RegisterNatives((env)->FindClass(\"invalid/Owner\"), (methods), (count)))\n"
            + "#else\n"
            + "#define FIXTURE_REGISTER(env, path, methods, count) \\\n"
            + "    ((env)->RegisterNatives((env)->FindClass(path), (methods), (count)))\n"
            + "#endif\n#endif\n";
        String definitions = wrapper && !headerMacros ? "#define ELEMENTS(array) (sizeof(array) / sizeof((array)[0]))\n"
            + "#define REGISTER(context, classPath, methods) \\\n"
            + "    ((context)->RegisterNatives((context)->FindClass(classPath), (methods), ELEMENTS(methods)))\n"
            : "";
        String className = "\"com/termux/examples/vulkansnake/GameNative\"";
        String invocation = headerMacros ? "FIXTURE_REGISTER(env, " + className + ", ::splitMethods, FIXTURE_COUNT(::splitMethods))"
            : wrapper ? "REGISTER(env, " + className + ", ::splitMethods)"
            : "env->RegisterNatives(env->FindClass(" + className + "), &::splitMethods[0], 1)";
        String callerDraft = callerText + "#include <jni.h>\n" + (flow
            ? "extern \"C\" void splitFill(JNINativeMethod*, int);\n"
                + "static int splitAlternative(JNIEnv*, jclass, jint value) { return value - 1; }\n"
                + "void install(JNIEnv* env, bool alternate) {\n"
                + "    JNINativeMethod methods[2]{};\n"
                + "    int next = 0;\n"
                + "    if (alternate) {\n"
                + "        methods[next++] = {\"splitStep\", \"(I)I\", (void*)splitAlternative};\n"
                + "    } else {\n"
                + "        splitFill(methods, next);\n"
                + "        ++next;\n"
                + "    }\n"
                + "    env->RegisterNatives(env->FindClass(" + className + "), methods, next);\n"
                + "}\n"
            :
            include + definitions
            + "extern \"C\" const JNINativeMethod splitMethods[1];\n"
            + "namespace decoy {\n"
            + "static int wrongStep(JNIEnv*, jclass, jint) { return -1; }\n"
            + "static const JNINativeMethod splitMethods[] = {{\"splitStep\", \"(I)I\", (void*)wrongStep}};\n"
            + "void install(JNIEnv* env) {\n"
            + "    " + invocation + ";\n"
            + "}\n}\n");
        int javaOffset = javaDraft.indexOf("splitStep("), definition = nativeDraft.indexOf("splitNativeStep(");
        int pointer = tableDraft.lastIndexOf("splitNativeStep") + 2;
        assertTrue(javaOffset > 0 && definition > 0 && pointer > 2);
        IdeToolchain tools = new IdeToolchain(app);
        assertTrue(new File(tools.prefix, "bin/clangd").canExecute());
        JSONArray commands = new JSONArray();
        for (File source : new File[] {nativeFile, table, caller}) {
            boolean cxx = !source.equals(nativeFile);
            String driver = new File(tools.prefix, cxx ? "bin/clang++" : "bin/clang").getPath();
            String command = IdeToolchain.quote(driver) + (cxx ? " -std=c++17 -DVK_USE_PLATFORM_ANDROID_KHR -Ivendor" : " -std=c11")
                + " -c " + IdeToolchain.quote(source.getPath());
            commands.put(new JSONObject().put("directory", source.getParentFile().getPath())
                .put("file", source.getPath()).put("command", command));
        }
        IdeProjectStartup startup = IdeProjectStartup.load(app);
        boolean enabled = IdePreference.isEnabled(app);
        boolean headerCreated = false;
        Files.write(caller.toPath(), callerText.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE_NEW);
        try {
            if (headerMacros) {
                Files.write(header.toPath(), headerText.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE_NEW);
                headerCreated = true;
            }
            Files.write(database.toPath(), commands.toString().getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE_NEW);
            try {
                IdePreference.setEnabled(app, true);
                IdeProjectStartup.save(app, false, startup.confirm);
                try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app, IdeActivity.class))) {
                    openProject(scenario, project);
                    openFolders(scenario, "app", "src", "main", "cpp");
                    open(scenario, caller, callerText);
                    scenario.onActivity(a -> workspaceEditor(a).getText().replace(0, callerText.length(), callerDraft));
                    open(scenario, table, tableText);
                    scenario.onActivity(a -> workspaceEditor(a).getText().replace(0, tableText.length(), tableDraft));
                    open(scenario, nativeFile, nativeText);
                    scenario.onActivity(a -> workspaceEditor(a).getText().replace(0, nativeText.length(), nativeDraft));
                    openFolders(scenario, "java", "com", "termux", "examples", "vulkansnake");
                    open(scenario, java, javaText);
                    scenario.onActivity(a -> {
                        workspaceEditor(a).getText().replace(0, javaText.length(), javaDraft);
                        workspaceEditor(a).setSelection(javaOffset + 2);
                    });
                    menu(scenario, app, R.string.ide_jni_navigation);
                    if (flow) selectLanguageResult(scenario, name -> name.endsWith("/snake.c:"
                        + (1 + nativeDraft.substring(0, definition).chars().filter(ch -> ch == '\n').count())), "external C implementation");
                    waitForCodePosition(scenario, nativeDraft, definition);
                    menu(scenario, app, R.string.ide_jni_navigation);
                    waitForCodePosition(scenario, javaDraft, javaOffset);
                    menu(scenario, app, R.string.ide_navigation_back);
                    waitForCodePosition(scenario, nativeDraft, definition);
                    menu(scenario, app, R.string.ide_navigation_back);
                    waitForCodePosition(scenario, javaDraft, javaOffset + 2);
                    open(scenario, table, tableDraft);
                    scenario.onActivity(a -> workspaceEditor(a).setSelection(pointer));
                    menu(scenario, app, R.string.ide_jni_navigation);
                    waitForCodePosition(scenario, javaDraft, javaOffset);
                    if (flow) {
                        int alternative = callerDraft.indexOf("splitAlternative(");
                        menu(scenario, app, R.string.ide_jni_navigation);
                        selectLanguageResult(scenario, name -> name.endsWith("/" + caller.getName() + ":"
                            + (1 + callerDraft.substring(0, alternative).chars().filter(ch -> ch == '\n').count())), "conditional alternative");
                        waitForCodePosition(scenario, callerDraft, alternative);
                        menu(scenario, app, R.string.ide_jni_navigation);
                        waitForCodePosition(scenario, javaDraft, javaOffset);
                    }
                }
                assertEquals(callerText, read(caller));
                if (headerMacros) assertEquals(headerText, read(header));
            } finally {
                Files.deleteIfExists(database.toPath());
            }
        } finally {
            if (headerCreated) Files.deleteIfExists(header.toPath());
            Files.deleteIfExists(caller.toPath());
            IdeProjectStartup.save(app, startup.autoOpen, startup.confirm);
            IdePreference.setEnabled(app, enabled);
        }
        assertEquals(javaText, read(java));
        assertEquals(tableText, read(table));
        assertEquals(nativeText, read(nativeFile));
        JSONObject result = new JSONObject().put("caller_table_implementation_separate", true)
            .put("both_directions_and_pointer", true)
            .put("dirty_drafts_and_history", true).put("files_unchanged", true);
        if (flow) result.put("conditional_candidates", true).put("dynamic_index_and_count", true)
            .put("external_filler_resolved", true);
        else result.put("same_name_table_excluded", true);
        if (wrapper) result.put("wrapper_resolves_class_and_count", true);
        if (headerMacros) result.put("header_row_count_and_wrapper", true).put("active_preprocessor_branch", true);
        record(evidence, result);
    }

    @Test(timeout = 125000)
    public void clangdUsesSelectedAgpVariantForNativeNavigation() throws Exception {
        requireOptIn();
        File project = verificationProject();
        File c = new File(project, APP_PATH + "cpp/snake.c");
        File cpp = new File(project, APP_PATH + "cpp/vulkan_renderer.cpp");
        String cText = read(c), cppText = read(cpp);
        String draft = cppText.replace("snake_reset(&game", "/*🐍*/ snake_reset(&game");
        assertNotEquals(cppText, draft);
        int origin = draft.indexOf("snake_reset(&game") + 2;
        int destination = cText.indexOf("snake_reset(");
        assertTrue(origin > 2 && destination > 0);
        IdeToolchain tools = new IdeToolchain(app);
        assertTrue(new File(tools.prefix, "bin/clangd").canExecute());
        JSONObject model = new IdeProjectModelStore(app.getFilesDir()).readForLanguage(project, tools.identity());
        IdeModuleContexts.Module module = new IdeModuleContexts(model).forFile(cpp);
        assertNotNull(module);
        assertEquals(":app", module.path);
        String abi = android.os.Build.SUPPORTED_ABIS[0];
        String inactiveVariant = module.variant.equals("debug") ? "release" : "debug";
        File database = new File(module.directory, ".cxx/tools/" + module.variant + "/" + abi + "/compile_commands.json");
        File inactiveDatabase = new File(module.directory, ".cxx/tools/" + inactiveVariant + "/" + abi + "/compile_commands.json");
        assertNull(IdeNativeCompilationDatabase.explicit(project.getCanonicalFile(), cpp.getCanonicalFile()));
        JSONArray commands = new JSONArray();
        for (File source : new File[] {c, cpp}) {
            boolean isCpp = source.equals(cpp);
            String driver = new File(tools.prefix, isCpp ? "bin/clang++" : "bin/clang").getPath();
            String command = IdeToolchain.quote(driver) + (isCpp ? " -std=c++17 -DVK_USE_PLATFORM_ANDROID_KHR -Ivendor" : " -std=c11")
                + " -c " + IdeToolchain.quote(source.getPath());
            commands.put(new JSONObject().put("file", source.getPath()).put("directory", source.getParent()).put("command", command));
        }
        IdeProjectStartup startup = IdeProjectStartup.load(app);
        boolean enabled = IdePreference.isEnabled(app);
        IdePreference.setEnabled(app, true);
        IdeProjectStartup.save(app, false, startup.confirm);
        List<File> generatedFiles = new ArrayList<>(), generatedDirectories = new ArrayList<>();
        try {
            for (File candidate : new File[] {database, inactiveDatabase}) {
                for (File parent = candidate.getParentFile(); !parent.exists(); parent = parent.getParentFile())
                    generatedDirectories.add(parent);
                Files.createDirectories(candidate.getParentFile().toPath());
                JSONArray config = candidate.equals(database) ? commands : new JSONArray().put(commands.getJSONObject(1));
                Files.write(candidate.toPath(), config.toString().getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE_NEW);
                generatedFiles.add(candidate);
            }
            assertEquals(database.getCanonicalFile(), IdeNativeCompilationDatabase.find(app, tools, project.getCanonicalFile(), cpp.getCanonicalFile()));
            try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app, IdeActivity.class))) {
                openProject(scenario, project);
                openFolders(scenario, "app", "src", "main", "cpp");
                open(scenario, cpp, cppText);
                scenario.onActivity(a -> {
                    IdeCodeEditor editor = workspaceEditor(a);
                    editor.getText().replace(0, editor.length(), draft);
                    editor.setSelection(origin);
                });
                menu(scenario, app, R.string.ide_native_definition);
                await(scenario, a -> workspaceEditor(a).getText().toString().equals(cText)
                    && workspaceEditor(a).getSelectionStart() == destination);
                menu(scenario, app, R.string.ide_native_references);
                int referenceLine = 1 + (int) draft.substring(0, origin).chars().filter(ch -> ch == '\n').count();
                selectLanguageResult(scenario, text -> text.endsWith("/vulkan_renderer.cpp:" + referenceLine), "C++ reference");
                try {
                    await(scenario, a -> workspaceEditor(a).getText().toString().equals(draft)
                        && workspaceEditor(a).getSelectionStart() == origin - 2);
                } catch (AssertionError mismatch) {
                    scenario.onActivity(a -> assertEquals("C++ reference cursor in draft="
                        + draft.equals(workspaceEditor(a).getText().toString()), origin - 2, workspaceEditor(a).getSelectionStart()));
                    throw mismatch;
                }
                menu(scenario, app, R.string.ide_navigation_back);
                await(scenario, a -> workspaceEditor(a).getText().toString().equals(cText)
                    && workspaceEditor(a).getSelectionStart() == destination);
                menu(scenario, app, R.string.ide_navigation_back);
                await(scenario, a -> workspaceEditor(a).getText().toString().equals(draft)
                    && workspaceEditor(a).getSelectionStart() == origin);
            }
        } finally {
            for (File file : generatedFiles) Files.deleteIfExists(file.toPath());
            generatedDirectories.sort(Comparator.comparingInt((File file) -> file.getPath().length()).reversed());
            for (File directory : generatedDirectories) {
                String[] children = directory.list();
                if (children != null && children.length == 0) Files.deleteIfExists(directory.toPath());
            }
            IdeProjectStartup.save(app, startup.autoOpen, startup.confirm);
            IdePreference.setEnabled(app, enabled);
        }
        assertEquals(cText, read(c));
        assertEquals(cppText, read(cpp));
        record("clangd", new JSONObject().put("cross_translation_unit_definition", true)
            .put("cross_translation_unit_references", true)
            .put("agp_published_variant", module.variant).put("agp_published_abi", abi)
            .put("uses_compilation_database_and_utf16_draft", true).put("navigation_back_and_files_unchanged", true));
    }

    @Test(timeout = 100000)
    public void symbolOutlineFollowsDraftAndJumpsAcrossJavaAndNativeTabs() throws Exception {
        requireOptIn();
        File project = verificationProject();
        File java = new File(project, JAVA_PATH + "MainActivity.java");
        File c = new File(project, APP_PATH + "cpp/snake.c");
        File cpp = new File(project, APP_PATH + "cpp/vulkan_renderer.cpp");
        File header = new File(project, APP_PATH + "cpp/snake.h");
        String javaText = read(java), cText = read(c), cppText = read(cpp), headerText = read(header);
        IdeProjectStartup startup = IdeProjectStartup.load(app);
        boolean enabled = IdePreference.isEnabled(app);
        IdePreference.setEnabled(app, true);
        IdeProjectStartup.save(app, false, startup.confirm);
        try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app, IdeActivity.class))) {
            openProject(scenario, project);
            openFolders(scenario, "app", "src", "main", "cpp");
            open(scenario, c, cText);
            open(scenario, cpp, cppText);
            open(scenario, header, headerText);
            openFolders(scenario, "java", "com", "example", NAME);
            open(scenario, java, javaText);
            onView(withId(R.id.ide_editor_overflow)).perform(click());
            onView(isAssignableFrom(ListView.class)).inRoot(isPlatformPopup()).check((view, error) -> {
                if (error != null) throw error;
                ListView actions = (ListView) view;
                for (int i = 0; i < actions.getCount(); i++) {
                    if (actions.getItemAtPosition(i) instanceof MenuItem)
                        assertFalse(app.getString(R.string.ide_symbol_outline)
                            .contentEquals(((MenuItem) actions.getItemAtPosition(i)).getTitle()));
                }
            });
            androidx.test.espresso.Espresso.pressBack();
            projectAction(scenario, R.string.ide_symbol_outline);
            jumpToOutline(scenario, "onCreate(", 1, javaText.indexOf("onCreate("));
            menu(scenario, app, R.string.ide_navigation_back);
            await(scenario, a -> workspaceEditor(a).getSelectionStart() == 0);

            String declaration = "    void unsavedOutlineProbe() {}";
            int closing = javaText.lastIndexOf('}');
            String draft = javaText.substring(0, closing) + "    // 🐍\r\n" + declaration + "\r\n" + javaText.substring(closing);
            scenario.onActivity(a -> workspaceEditor(a).getText().replace(0, javaText.length(), draft));
            jumpToOutline(scenario, "unsavedOutlineProbe(", 1, draft.indexOf("unsavedOutlineProbe("));

            switchOutlineTab(scenario, c);
            jumpToOutline(scenario, "snake_reset(", 0, cText.indexOf("snake_reset("));
            switchOutlineTab(scenario, cpp);
            jumpToOutline(scenario, "draw(", 1, cppText.indexOf("draw("));
            switchOutlineTab(scenario, header);
            jumpToOutline(scenario, "SNAKE_MAX", 0, headerText.indexOf("SNAKE_MAX"));
            switchOutlineTab(scenario, java);
            jumpToOutline(scenario, "unsavedOutlineProbe(", 1, draft.indexOf("unsavedOutlineProbe("));
        } finally {
            IdeProjectStartup.save(app, startup.autoOpen, startup.confirm);
            IdePreference.setEnabled(app, enabled);
        }
        assertEquals(javaText, read(java));
        assertEquals(cText, read(c));
        assertEquals(cppText, read(cpp));
        assertEquals(headerText, read(header));
        record("outline", new JSONObject().put("java_hierarchy", true).put("native_c_cpp_and_header", true)
            .put("unsaved_draft_utf16_offsets", true).put("tab_switch_and_navigation_back", true)
            .put("sidebar_entry_and_absent_from_editor_menu", true)
            .put("files_unchanged", true));
    }

    private static IdeCodeEditor workspaceEditor(IdeActivity activity) {
        return activity.findViewById(R.id.ide_workspace_editor);
    }

    private static void switchOutlineTab(ActivityScenario<IdeActivity> scenario, File file) {
        await(scenario, a -> clickVisible(a.findViewById(android.R.id.content), file.getAbsolutePath()));
    }

    private static void jumpToOutline(ActivityScenario<IdeActivity> scenario, String prefix, int depth, int offset) {
        assertTrue("Missing source position for " + prefix, offset >= 0);
        await(scenario, a -> {
            ListView list = a.findViewById(R.id.ide_symbol_outline_list);
            if (list == null || !list.isShown()) return false;
            for (int i = 0; i < list.getCount(); i++) {
                IdeSymbolOutline.Row symbol = (IdeSymbolOutline.Row) list.getItemAtPosition(i);
                if (!symbol.label.startsWith(prefix) || symbol.depth != depth) continue;
                View row = list.getChildAt(i - list.getFirstVisiblePosition());
                if (row != null) return list.performItemClick(row, i, list.getItemIdAtPosition(i));
                list.setSelection(i);
                return false;
            }
            return false;
        });
        await(scenario, a -> workspaceEditor(a).getSelectionStart() == offset);
    }

    @Test(timeout = 125000)
    public void launchAndExerciseInstalledAppFromIde() throws Exception {
        requireOptIn();
        File project = verificationProject();
        UiAutomation automation = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        IdeProjectStartup startup = IdeProjectStartup.load(app);
        boolean enabled = IdePreference.isEnabled(app);
        IdePreference.setEnabled(app, true);
        IdeProjectStartup.save(app, false, startup.confirm);
        try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app, IdeActivity.class))) {
            openProject(scenario, project);
            projectAction(scenario, R.string.ide_launch_installed_app);
            onData(containsString(PACKAGE)).inRoot(isDialog()).perform(click());
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            tapRuntime(automation, "Run Java check");
            awaitRuntime(automation, text -> text.equals("Java verification passed"), false);
            tapRuntime(automation, "Vulkan Snake");
            Pattern rendered = Pattern.compile("^Vulkan · (.+) · ([1-9][0-9]+) 帧$");
            Matcher frames = rendered.matcher(awaitRuntime(automation, text -> rendered.matcher(text).matches(), false));
            assertTrue(frames.matches());
            Pattern score = Pattern.compile(".*长度 ([0-9]+).*");
            Matcher length = score.matcher(awaitRuntime(automation, text -> score.matcher(text).matches(), false));
            assertTrue(length.matches());
            Bitmap screenshot = automation.takeScreenshot();
            assertNotNull(screenshot);
            try (FileOutputStream output = new FileOutputStream(new File(app.getCacheDir(), "ide-verfication-vulkan.png"))) {
                assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG, 100, output));
            } finally {
                screenshot.recycle();
            }
            awaitRuntime(automation, text -> text.equals("开始") || text.equals("继续"), true);
            awaitRuntime(automation, text -> text.contains("游戏中"), false);
            SystemClock.sleep(750);
            tapRuntime(automation, "暂停");
            awaitRuntime(automation, text -> text.contains("已暂停"), false);
            tapRuntime(automation, "存档");
            tapRuntime(automation, "设置");
            awaitRuntime(automation, text -> text.equals("游戏设置"), false);
            tapRuntime(automation, "取消");
            record("runtime", new JSONObject().put("launch_from_ide", true).put("java_button", true)
                .put("vulkan_device", frames.group(1)).put("vulkan_frames", Integer.parseInt(frames.group(2)))
                .put("snake_segments", Integer.parseInt(length.group(1))).put("played_and_paused", true)
                .put("save_button_and_settings_dialog", true));
        } finally {
            IdeProjectStartup.save(app, startup.autoOpen, startup.confirm);
            IdePreference.setEnabled(app, enabled);
        }
    }

    private static void tapRuntime(UiAutomation automation, String label) {
        try {
            awaitRuntime(automation, label::equalsIgnoreCase, true);
        } catch (AssertionError missing) {
            throw new AssertionError("Could not click installed app control: " + label, missing);
        }
    }

    private static String awaitRuntime(UiAutomation automation, Predicate<String> matches, boolean click) {
        long deadline = SystemClock.elapsedRealtime() + 20000;
        while (SystemClock.elapsedRealtime() < deadline) {
            AccessibilityNodeInfo root = automation.getRootInActiveWindow();
            if (root != null && PACKAGE.contentEquals(root.getPackageName())) {
                String result = visitRuntime(root, matches, click);
                if (result != null) return result;
            }
            SystemClock.sleep(80);
        }
        throw new AssertionError("Installed verification app did not show the expected UI");
    }

    private static String visitRuntime(AccessibilityNodeInfo node, Predicate<String> matches, boolean click) {
        if (node == null) return null;
        CharSequence label = node.getText();
        if (label != null && matches.test(label.toString()) && node.isVisibleToUser()
                && (!click || node.performAction(AccessibilityNodeInfo.ACTION_CLICK))) return label.toString();
        for (int index = 0; index < node.getChildCount(); index++) {
            String result = visitRuntime(node.getChild(index), matches, click);
            if (result != null) return result;
        }
        return null;
    }

    private static void requireOptIn() {
        assumeTrue("true".equals(InstrumentationRegistry.getArguments().getString("runVerificationProject")));
    }

    private IdeWorkspace workspace() throws Exception {
        return new IdeWorkspace(new File(app.getFilesDir(), "home/projects"));
    }

    private File verificationProject() throws Exception {
        IdeWorkspace workspace = workspace();
        File project = workspace.project(NAME);
        assertEquals(List.of(project), workspace.projects());
        return project;
    }

    private static void field(int id, String text) {
        onView(withId(id)).inRoot(isDialog()).perform(scrollTo(), replaceText(text),
            androidx.test.espresso.action.ViewActions.closeSoftKeyboard());
    }

    private static boolean hasControl(IdeActivity a, int label) {
        ArrayList<View> views = new ArrayList<>();
        a.findViewById(android.R.id.content).findViewsWithText(views, a.getString(label), View.FIND_VIEWS_WITH_TEXT);
        return views.stream().anyMatch(View::isShown);
    }

    private static void clickControl(ActivityScenario<IdeActivity> scenario, int label) {
        await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), a.getString(label), false));
    }

    private void projectAction(ActivityScenario<IdeActivity> scenario, int label) {
        final boolean[] menu = {false};
        await(scenario, a -> {
            View root = a.findViewById(android.R.id.content);
            if (clickVisible(root, a.getString(label))) return true;
            menu[0] = clickVisible(root, a.getString(R.string.ide_more));
            return menu[0];
        });
        if (menu[0]) clickPopup(app.getString(label));
    }

    private void projectMenu(ActivityScenario<IdeActivity> scenario, int label) {
        await(scenario, a -> clickVisible(a.findViewById(android.R.id.content), a.getString(R.string.ide_more)));
        clickPopup(app.getString(label));
    }

    private static boolean clickVisible(View view, String label) {
        if (!view.isShown()) return false;
        if (view.isClickable() && (label.equals(view.getContentDescription())
                || (view instanceof TextView && label.contentEquals(((TextView) view).getText())))) {
            return view.performClick();
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++)
                if (clickVisible(group.getChildAt(i), label)) return true;
        }
        return false;
    }

    private static void clickPopup(String title) {
        onData(new TypeSafeMatcher<Object>() {
            @Override public boolean matchesSafely(Object item) {
                return item instanceof MenuItem && title.contentEquals(((MenuItem) item).getTitle());
            }
            @Override public void describeTo(Description description) { description.appendText(title); }
        }).inRoot(isPlatformPopup()).onChildView(withText(title)).perform(click());
    }

    private static void openFolders(ActivityScenario<IdeActivity> scenario, String... names) {
        for (String name : names) {
            await(scenario, activity -> {
                ScrollView tree = activity.findViewById(R.id.ide_file_tree);
                if (tree == null || !tree.isShown() || tree.getChildCount() == 0) return false;
                ViewGroup rows = (ViewGroup) tree.getChildAt(0);
                // Row zero is the project root, which shares the final package segment's name.
                for (int index = rows.getChildCount() - 1; index > 0; index--) {
                    View row = rows.getChildAt(index);
                    if (name.equals(row.getContentDescription()) && row instanceof TextView) {
                        String label = ((TextView) row).getText().toString();
                        return label.startsWith("▾ ") || (label.startsWith("▸ ") && row.performClick());
                    }
                }
                return false;
            });
        }
    }

    private static boolean designerHasText(String text) {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
            View canvas = window.findViewById(R.id.ide_designer_canvas);
            if (canvas != null) {
                ArrayList<View> matches = new ArrayList<>();
                canvas.findViewsWithText(matches, text, View.FIND_VIEWS_WITH_TEXT);
                if (!matches.isEmpty()) return true;
            }
        }
        return false;
    }

    private static void selectLanguageResult(ActivityScenario<IdeActivity> scenario,
            Predicate<String> matches, String description) {
        long deadline = SystemClock.elapsedRealtime() + 65000;
        while (SystemClock.elapsedRealtime() < deadline) {
            final boolean[] selected = {false};
            scenario.onActivity(activity -> {
                for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
                    if (clickMatchingResult(window, matches)) {
                        selected[0] = true;
                        return;
                    }
                }
            });
            if (selected[0]) return;
            SystemClock.sleep(100);
        }
        throw new AssertionError("Missing candidate: " + description);
    }

    private static boolean clickMatchingResult(View view, Predicate<String> matches) {
        if (!view.isShown()) return false;
        if (view instanceof ListView) {
            ListView list = (ListView) view;
            for (int index = 0; index < list.getCount(); index++) {
                if (!matches.test(String.valueOf(list.getItemAtPosition(index)))) continue;
                View row = list.getChildAt(index - list.getFirstVisiblePosition());
                if (row != null) return list.performItemClick(row, index, list.getItemIdAtPosition(index));
                list.setSelection(index);
                return false;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++)
                if (clickMatchingResult(group.getChildAt(index), matches)) return true;
        }
        return false;
    }

    private Properties awaitJob(IdeJobStore jobs, String previous, String operation, long timeout) throws Exception {
        return awaitJob(jobs, previous, operation, NAME, timeout);
    }

    private Properties awaitJob(IdeJobStore jobs, String previous, String operation, String project, long timeout) throws Exception {
        long end = SystemClock.elapsedRealtime() + timeout;
        while (SystemClock.elapsedRealtime() < end) {
            Properties current = jobs.read();
            if (!Objects.equals(previous, current.getProperty("id")) && project.equals(current.getProperty("project"))
                    && operation.equals(current.getProperty("operation")) && !IdeJobStore.active(current)) {
                assertEquals(current.getProperty("message", "") + "\n" + jobs.log(current), "succeeded", current.getProperty("state"));
                return current;
            }
            SystemClock.sleep(300);
        }
        throw new AssertionError("IDE " + operation + " timed out: " + jobs.read() + "\n" + jobs.log(jobs.read()));
    }

    private static String read(File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static String sha256(File file) throws Exception {
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        try (FileInputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) hash.update(buffer, 0, count);
        }
        return IdeModelFingerprint.hex(hash.digest());
    }

    private void record(String stage, JSONObject result) throws Exception {
        Files.write(new File(app.getCacheDir(), "ide-verfication-" + stage + ".json").toPath(),
            result.put("status", "passed").toString(2).getBytes(StandardCharsets.UTF_8));
    }
}
