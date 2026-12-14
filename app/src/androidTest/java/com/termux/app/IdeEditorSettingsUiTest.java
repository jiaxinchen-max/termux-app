package com.termux.app;

import com.termux.ui.keyboard.*;
import android.content.*;
import android.os.SystemClock;
import android.text.InputType;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.hamcrest.Description;
import org.hamcrest.TypeSafeMatcher;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.assertion.ViewAssertions.*;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 26)
public class IdeEditorSettingsUiTest {
    @org.junit.Rule public final IdeAgentUiStateRule uiState=new IdeAgentUiStateRule();
    @Test public void programmingKeyboardAutoClosesOpeningBrackets() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences preferences = context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0);
        Map<String, ?> previous = new HashMap<>(preferences.getAll());
        boolean enabled = IdePreference.isEnabled(context);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project = workspace.project("ui-keyboard-" + UUID.randomUUID());
        assertTrue(project.mkdir());
        try {
            IdePreference.setEnabled(context, true);
            assertTrue(preferences.edit().clear().commit());
            IdeEditorSettings settings = IdeEditorSettings.load(context);
            ExtraKeyboardPreferences.load(context).save(context,new ExtraKeyboardSchemes(ExtraKeyboardLayouts.DEFAULT,null),true);
            settings.softKeyboard = false;
            settings.automaticJavaDiagnostics = false;
            settings.automaticJavaCompletion = false;
            settings.automaticJavaSignature = false;
            settings.save(context);
            File file = new File(project, "Demo.java");
            String original = "class Demo {}\n";
            workspace.write(file, original);
            try (IdeActivityScenario scenario = IdeActivityScenario.launch(new Intent(context, IdeActivity.class))) {
                openProject(scenario, project);
                open(scenario, file, original);
                scenario.onActivity(activity -> editor(activity.findViewById(android.R.id.content)).requestFocus());
                await(scenario, activity -> {
                    View overlay = activity.findViewById(R.id.ide_editor_extra_keys);
                    return overlay != null && overlay.isShown() && programmingKeyboard(activity).keys() != null;
                });
                scenario.onActivity(activity -> assertEquals(30, programmingKeyboard(activity).keys().getChildCount()));
                replaceKeyboardDraft(scenario, "");
                touchProgrammingKey(scenario, ")");
                assertKeyboardDraft(scenario, ")", 1);

                scenario.onActivity(activity -> programmingKeyboard(activity).setCurrentItem(2, false));
                await(scenario, activity -> programmingKeyboard(activity).getCurrentItem() == 2
                    && programmingKeyboard(activity).keys() != null);
                scenario.onActivity(activity -> {
                    com.termux.shared.termux.extrakeys.ExtraKeysView keys = programmingKeyboard(activity).keys();
                    assertEquals(30, keys.getChildCount());
                    assertEquals(";", keys.getChildAt(23).getContentDescription().toString());
                    assertEquals("\"", keys.getChildAt(24).getContentDescription().toString());
                });
                for (String pair : new String[]{"()", "[]", "{}"}) {
                    String opening = pair.substring(0, 1);
                    replaceKeyboardDraft(scenario, "");
                    touchProgrammingKey(scenario, opening);
                    assertKeyboardDraft(scenario, pair, 1);
                }
                replaceKeyboardDraft(scenario, "void f");
                touchProgrammingKey(scenario, "(");
                assertKeyboardDraft(scenario, "void f()", 7);
                scenario.onActivity(activity -> editor(activity.findViewById(android.R.id.content)).setSelection(8));
                touchProgrammingKey(scenario, "{");
                assertKeyboardDraft(scenario, "void f(){}", 9);
                replaceKeyboardDraft(scenario, "for(int i=0;i");
                for (String key : new String[]{"<", "1", "0", ";"}) touchProgrammingKey(scenario, key);
                scenario.onActivity(activity ->
                    editor(activity.findViewById(android.R.id.content)).commitText("i++)", true));
                String loop = "for(int i=0;i<10;i++)";
                assertKeyboardDraft(scenario, loop, loop.length());
            }
            assertEquals(original, new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        } finally {
            restore(preferences, previous);
            IdePreference.setEnabled(context, enabled);
            workspace.deleteProject(project);
        }
    }

    private static ExtraKeyboardView programmingKeyboard(IdeActivity activity) {
        ViewGroup overlay = activity.findViewById(R.id.ide_editor_extra_keys);
        return (ExtraKeyboardView) overlay.getChildAt(0);
    }

    private static void replaceKeyboardDraft(IdeActivityScenario scenario, String draft) {
        scenario.onActivity(activity -> {
            IdeCodeEditor input = editor(activity.findViewById(android.R.id.content));
            input.getText().replace(0, input.length(), draft);
            input.setSelection(draft.length());
        });
    }

    private static void assertKeyboardDraft(IdeActivityScenario scenario, String draft, int cursor) {
        scenario.onActivity(activity -> {
            IdeCodeEditor input = editor(activity.findViewById(android.R.id.content));
            assertEquals(draft, input.getText().toString());
            assertEquals(cursor, input.getSelectionStart());
        });
    }

    private static void touchProgrammingKey(IdeActivityScenario scenario, String name) {
        int[] center = new int[2];
        scenario.onActivity(activity -> {
            ViewGroup keys = programmingKeyboard(activity).keys();
            for (int i = 0; i < keys.getChildCount(); i++) {
                View key = keys.getChildAt(i);
                if (!name.contentEquals(key.getContentDescription())) continue;
                assertTrue(key.isShown());
                key.getLocationOnScreen(center);
                center[0] += key.getWidth() / 2;
                center[1] += key.getHeight() / 2;
                return;
            }
            fail("Missing key " + name);
        });
        android.app.Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        long down = SystemClock.uptimeMillis();
        for (int action : new int[]{MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP}) {
            MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, center[0], center[1], 0);
            event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            try {
                instrumentation.sendPointerSync(event);
            } finally {
                event.recycle();
            }
        }
        instrumentation.waitForIdleSync();
    }

    @Test public void chooseInstalledJdkAndReturnToAutomatic() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences settings = context.getSharedPreferences("termux_ide", 0);
        Map<String, ?> before = new HashMap<>(settings.getAll());
        boolean enabled = IdePreference.isEnabled(context);
        try {
            IdePreference.setEnabled(context, true);
            IdeProjectStartup.save(context, false, false);
            File installed = new IdeToolchain(context).installedJavaHomes().get(0);
            try (IdeActivityScenario scenario = IdeActivityScenario.launch(new Intent(context, IdeActivity.class))) {
                await(scenario, activity -> clickLabel(activity.findViewById(android.R.id.content),
                    activity.getString(R.string.ide_preferences), false));
                onView(withText(R.string.ide_preferences_toolchain)).perform(click());
                selectJdk(scenario, installed.getPath());
                assertEquals(installed, new IdeToolchain(context).javaHome);
                assertEquals("1", new IdeToolchain(context).environment(context).get("IDE_CUSTOM_JAVA"));
                selectJdk(scenario, context.getString(R.string.ide_jdk_automatic));
                assertEquals("0", new IdeToolchain(context).environment(context).get("IDE_CUSTOM_JAVA"));
                assertTrue(new File(new IdeToolchain(context).javaHome, "bin/java").canExecute());
            }
        } finally {
            restore(settings, before);
            IdePreference.setEnabled(context, enabled);
        }
    }

    private static void selectJdk(IdeActivityScenario scenario, String choice) {
        await(scenario, activity -> clickLabel(activity.findViewById(android.R.id.content),
            activity.getString(R.string.ide_tool_paths), false));
        onView(withText(R.string.ide_pick_installed_jdk)).inRoot(isDialog()).perform(click());
        onData(equalTo(choice)).inRoot(isDialog()).perform(click());
        onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
    }

    @Test(timeout = 180000) public void gradleAndProjectStartupSettingsWorkThroughPreferences() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean ideEnabled = IdePreference.isEnabled(context);
        SharedPreferences general = context.getSharedPreferences("termux_ide", 0);
        SharedPreferences gradle = context.getSharedPreferences("termux_ide_gradle", 0);
        SharedPreferences recent = context.getSharedPreferences("termux_ide_recent_projects", 0);
        Map<String, ?> initialGeneral = new HashMap<>(general.getAll());
        Map<String, ?> initialGradle = new HashMap<>(gradle.getAll());
        Map<String, ?> initialRecent = new HashMap<>(recent.getAll());
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project = workspace.project("ui-project-startup-" + UUID.randomUUID());
        assertTrue(project.mkdir());
        try {
            IdePreference.setEnabled(context, true);
            IdeProjectStartup.save(context, false, false);
            assertTrue(gradle.edit().putBoolean("OFFLINE", false).putString("installation", "").commit());
            assertTrue(recent.edit().putLong(project.getPath(), Long.MAX_VALUE).commit());
            try (IdeActivityScenario scenario = IdeActivityScenario.launch(new Intent(context, IdeActivity.class))) {
                await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_preferences), false));
                onView(withText(R.string.ide_preferences_gradle)).perform(click());
                await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_gradle_preferences), false));
                onView(withText("--offline")).inRoot(isDialog()).perform(scrollTo(), click());
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                assertTrue(IdeGradlePreferences.load(context).enabled(IdeGradlePreferences.Option.OFFLINE));

                scenario.recreate();
                onView(withText(R.string.ide_gradle_clear_cache)).check(matches(isDisplayed()));
                onView(withId(R.id.ide_preferences_up)).perform(click());
                onView(withText(R.string.ide_preferences_project)).perform(click());
                await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_project_startup_settings), false));
                onView(withText(R.string.ide_reopen_project)).inRoot(isDialog()).perform(click());
                onView(withText(R.string.ide_confirm_reopen_project)).inRoot(isDialog()).perform(click());
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                assertTrue(IdeProjectStartup.load(context).autoOpen);
                assertTrue(IdeProjectStartup.load(context).confirm);
            }
            try (IdeActivityScenario scenario = IdeActivityScenario.launch(new Intent(context, IdeActivity.class))) {
                onView(withText(R.string.ide_reopen_project_title)).inRoot(isDialog()).check(matches(isDisplayed()));
                onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
                onView(withText(R.string.ide_open_project)).check(matches(isDisplayed()));
            }
            try (IdeActivityScenario scenario = IdeActivityScenario.launch(new Intent(context, IdeActivity.class))) {
                onView(withText(R.string.ide_reopen_project_title)).inRoot(isDialog()).check(matches(isDisplayed()));
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                await(scenario, a -> {
                    View tree = a.findViewById(R.id.ide_file_tree);
                    if (tree == null) return false;
                    ArrayList<View> rows = new ArrayList<>();
                    tree.findViewsWithText(rows, project.getName(), View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
                    return !rows.isEmpty();
                });
                onView(allOf(withContentDescription(project.getName()), isDescendantOfA(withId(R.id.ide_file_tree))))
                    .check(matches(isDisplayed()));
            }
        } finally {
            restore(general, initialGeneral);
            restore(gradle, initialGradle);
            restore(recent, initialRecent);
            IdePreference.setEnabled(context, ideEnabled);
            workspace.deleteProject(project);
        }
    }

    @Test(timeout = 240000) public void settingsApplyPersistAndCancelWithoutLosingDraftSelectionOrUndo() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        SharedPreferences preferences = context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0);
        Map<String, ?> previous = preferences.getAll(); preferences.edit().clear().commit();
        SharedPreferences ui = context.getSharedPreferences("termux_ide", 0);
        Map<String, ?> previousUi = ui.getAll();
        assertTrue(ui.edit().putInt("ui_font_percent", 100).commit());
        IdeProjectStartup.save(context, false, false);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project = workspace.project("ui-settings-" + UUID.randomUUID()); assertTrue(project.mkdir());
        File first = new File(project, "First.txt"), second = new File(project, "Second.txt");
        StringBuilder longLine = new StringBuilder(); for (int i = 0; i < 60; i++) longLine.append("long text ");
        String original = "    original 😀\n" + longLine + "\n", draft = "    draft 😀\n" + longLine + "\n";
        workspace.write(first, original); workspace.write(second, "second\n");
        try (IdeActivityScenario scenario = IdeActivityScenario.launch(new Intent(context, IdeActivity.class))) {
            openProject(scenario, project); open(scenario, first, original);
            assertInputMode(scenario, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
            scenario.onActivity(a -> {
                IdeCodeEditor e = editor(a.findViewById(android.R.id.content)); e.getText().replace(0, e.length(), draft);
                e.restoreSelection(4, 9);
            });
            menu(scenario, context, R.string.ide_editor_settings);
            setFont(22); onView(withId(R.id.ide_editor_tab_width)).inRoot(isDialog()).perform(click());
            onData(equalTo("8")).inRoot(isPlatformPopup()).perform(click());
            toggle(context, R.string.ide_editor_wordwrap); toggle(context, R.string.ide_editor_soft_tabs);
            toggle(context, R.string.ide_editor_pin_lines); toggle(context, R.string.ide_editor_ws_leading);
            toggle(context, R.string.ide_editor_ws_newline);
            toggle(context, R.string.ide_editor_code_keyboard);
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            await(scenario, a -> ready(a) && editor(a.findViewById(android.R.id.content)).getLayout().getRowCount() > 3);
            assertSettings(scenario, 22, 8, true); assertSelection(scenario, 4, 9, draft);
            assertInputMode(scenario, InputType.TYPE_TEXT_VARIATION_NORMAL);
            assertEquals(17, IdeEditorSettings.load(context).whitespace);
            assertEquals(original, new String(Files.readAllBytes(first.toPath()), StandardCharsets.UTF_8));
            AtomicInteger originalTabSize = new AtomicInteger();
            onView(withContentDescription(first.getPath())).check((view, error) -> {
                if (error != null) throw error;
                originalTabSize.set(Math.round(((TextView) view).getTextSize()));
            });
            menu(scenario, context, R.string.ide_ui_font_size);
            setUiFont(150);
            onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
            assertEquals(100, ui.getInt("ui_font_percent", -1));
            menu(scenario, context, R.string.ide_ui_font_size);
            setUiFont(50);
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            float systemFont = context.getResources().getConfiguration().fontScale;
            await(scenario, a -> ready(a) && Math.abs(a.getResources().getConfiguration().fontScale - systemFont * 0.5f) < 0.01f);
            onView(withContentDescription(first.getPath())).check((view, error) -> {
                if (error != null) throw error;
                assertTrue(((TextView) view).getTextSize() < originalTabSize.get());
            });
            assertEquals(50, ui.getInt("ui_font_percent", -1));
            assertSettings(scenario, 22, 8, true);
            menu(scenario, context, R.string.ide_ui_font_size);
            setUiFont(150);
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            await(scenario, a -> ready(a) && Math.abs(a.getResources().getConfiguration().fontScale - systemFont * 1.5f) < 0.01f);
            assertEquals(150, ui.getInt("ui_font_percent", -1));
            onView(withContentDescription(first.getPath())).check((view, error) -> {
                if (error != null) throw error;
                assertTrue(((TextView) view).getTextSize() > originalTabSize.get());
            });
            assertSettings(scenario, 22, 8, true);
            assertSelection(scenario, 4, 9, draft);
            open(scenario, second, "second\n");
            await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), first.getPath(), false));
            await(scenario, IdeEditorSettingsUiTest::ready); assertSelection(scenario, 4, 9, draft);
            scenario.recreate(); await(scenario, IdeEditorSettingsUiTest::ready);
            assertSettings(scenario, 22, 8, true); assertSelection(scenario, 4, 9, draft);
            assertInputMode(scenario, InputType.TYPE_TEXT_VARIATION_NORMAL);
            menu(scenario, context, R.string.ide_editor_settings); setFont(30);
            toggle(context, R.string.ide_editor_wordwrap);
            toggle(context, R.string.ide_editor_code_keyboard);
            onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
            assertSettings(scenario, 22, 8, true); assertEquals(22, IdeEditorSettings.load(context).fontSize);
            assertInputMode(scenario, InputType.TYPE_TEXT_VARIATION_NORMAL);
            menu(scenario, context, R.string.ide_editor_settings); setFont(30);
            scenario.recreate(); await(scenario, IdeEditorSettingsUiTest::ready);
            assertSettings(scenario, 22, 8, true); assertSelection(scenario, 4, 9, draft);
            menu(scenario, context, R.string.ide_undo);
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(original));
            menu(scenario, context, R.string.ide_redo);
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft));
            scenario.onActivity(a -> {
                IdeCodeEditor e = editor(a.findViewById(android.R.id.content)); e.getText().replace(0, e.length(), "x");
                e.setSelection(0); e.indentOrCommitTab(); assertEquals("\tx", e.getText().toString());
            });
            menu(scenario, context, R.string.ide_editor_settings);
            onView(withId(android.R.id.button3)).inRoot(isDialog()).perform(click());
            await(scenario, IdeEditorSettingsUiTest::ready); assertSettings(scenario, 14, 4, false);
            assertInputMode(scenario, InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
            scenario.onActivity(a -> {
                IdeCodeEditor e = editor(a.findViewById(android.R.id.content));
                assertEquals("\tx", e.getText().toString()); assertTrue(e.canUndo());
                e.getText().replace(0, e.length(), "x"); e.setSelection(0); e.indentOrCommitTab();
                assertEquals("    x", e.getText().toString()); e.setSelection(4); e.deleteText(); assertEquals("x", e.getText().toString());
            });
            menu(scenario, context, R.string.ide_editor_settings);
            toggle(context, R.string.ide_editor_delete_tabs);
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            scenario.onActivity(a -> {
                IdeCodeEditor e = editor(a.findViewById(android.R.id.content));
                e.getText().replace(0, e.length(), "    x"); e.setSelection(4); e.deleteText();
                assertEquals("   x", e.getText().toString());
            });
            assertEquals(original, new String(Files.readAllBytes(first.toPath()), StandardCharsets.UTF_8));
        } finally {
            restore(preferences, previous);
            restore(ui, previousUi);
            IdePreference.setEnabled(context, enabled);
            assertTrue(context.getSharedPreferences("termux_ide_recent_projects", 0).edit()
                .remove(project.getAbsolutePath()).commit());
            workspace.deleteProject(project);
        }
    }
    private static void assertInputMode(IdeActivityScenario scenario, int mode) {
        scenario.onActivity(activity -> {
            IdeCodeEditor editor = editor(activity.findViewById(android.R.id.content));
            boolean suppressSoftKeyboard = editor.isDisableSoftKbdIfHardKbdAvailable();
            editor.setDisableSoftKbdIfHardKbdAvailable(false);
            try {
                android.view.inputmethod.EditorInfo info = new android.view.inputmethod.EditorInfo();
                assertNotNull(editor.onCreateInputConnection(info));
                assertEquals(mode, info.inputType & InputType.TYPE_MASK_VARIATION);
                assertTrue((info.inputType & InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0);
            } finally {
                editor.setDisableSoftKbdIfHardKbdAvailable(suppressSoftKeyboard);
            }
        });
    }

    @Test(timeout = 240000) public void customFontChangesCodeAndLineNumbersWithoutSavingDraftOrLosingUndo() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        SharedPreferences preferences = context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0);
        Map<String, ?> previous = preferences.getAll(); preferences.edit().clear().commit();
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project = workspace.project("ui-font-" + UUID.randomUUID()); assertTrue(project.mkdir());
        File first = new File(project, "First.txt"), second = new File(project, "Second.txt");
        String original = "original 😀\n", draft = "draft iiiiii WWWWWW 😀\n";
        workspace.write(first, original); workspace.write(second, "second\n");
        try {
        File systemFont = null;
        for (String name : new String[]{"NotoSerif-Regular.ttf", "Roboto-Regular.ttf", "RobotoStatic-Regular.ttf", "Roboto-VF.ttf"}) {
            File candidate = new File("/system/fonts", name); if (candidate.isFile()) { systemFont = candidate; break; }
        }
        assertNotNull("A real system font is required", systemFont);
        final File fixture = systemFont;
        android.graphics.Typeface expected = android.graphics.Typeface.createFromFile(fixture);
        assertTrue("Fixture must differ from monospace", Math.abs(fontWidth(expected) - fontWidth(android.graphics.Typeface.MONOSPACE)) > 1);
        java.util.concurrent.atomic.AtomicReference<io.github.rosemoe.sora.text.Content> buffer = new java.util.concurrent.atomic.AtomicReference<>();
        try (IdeActivityScenario scenario = IdeActivityScenario.launch(new Intent(context, IdeActivity.class));
             FontFixture font = new FontFixture(com.termux.shared.termux.TermuxConstants.TERMUX_FONT_FILE)) {
            openProject(scenario, project); open(scenario, first, original);
            scenario.onActivity(a -> {
                IdeCodeEditor e = editor(a.findViewById(android.R.id.content));
                e.getText().replace(0, e.length(), draft); e.restoreSelection(6, 12); buffer.set(e.getText());
            });
            menu(scenario, context, R.string.ide_editor_settings); toggle(context, R.string.ide_editor_custom_font);
            onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
            assertFalse(IdeEditorSettings.load(context).customFont);
            menu(scenario, context, R.string.ide_editor_settings); toggle(context, R.string.ide_editor_custom_font);
            scenario.recreate(); await(scenario, IdeEditorSettingsUiTest::ready);
            assertFalse(IdeEditorSettings.load(context).customFont);
            menu(scenario, context, R.string.ide_editor_settings); toggle(context, R.string.ide_editor_custom_font);
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            await(scenario, IdeEditorSettingsUiTest::ready); assertFont(scenario, android.graphics.Typeface.MONOSPACE, buffer.get());
            assertTrue(IdeEditorSettings.load(context).customFont); // Missing file falls back but keeps the user's choice.
            font.copy(fixture); applyFontSettings(scenario, context);
            assertFont(scenario, expected, buffer.get()); assertSelection(scenario, 6, 12, draft);
            File replacement = new File("/system/fonts/Roboto-Regular.ttf");
            if (!replacement.isFile()) replacement = new File("/system/fonts/Roboto-VF.ttf");
            assertTrue("A distinct replacement font is required", replacement.isFile());
            android.graphics.Typeface replacementTypeface = android.graphics.Typeface.createFromFile(replacement);
            assertTrue(Math.abs(fontWidth(expected) - fontWidth(replacementTypeface)) > 1);
            font.copy(replacement); applyFontSettings(scenario, context); assertFont(scenario, replacementTypeface, buffer.get());
            font.copy(fixture); applyFontSettings(scenario, context); assertFont(scenario, expected, buffer.get());
            open(scenario, second, "second\n");
            scenario.onActivity(a -> assertEquals(fontWidth(expected), fontWidth(editor(a.findViewById(android.R.id.content)).getTypefaceText()), 0.1f));
            await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), first.getPath(), false));
            await(scenario, IdeEditorSettingsUiTest::ready); scenario.recreate(); await(scenario, IdeEditorSettingsUiTest::ready);
            assertFont(scenario, expected, buffer.get()); assertSelection(scenario, 6, 12, draft);
            // Valid SFNT signature with a truncated table exercises the actual Android loader's failure path.
            try (java.io.DataOutputStream output = new java.io.DataOutputStream(new FileOutputStream(font.file))) {
                output.writeInt(0x00010000); output.writeLong(0);
            }
            applyFontSettings(scenario, context); assertFont(scenario, android.graphics.Typeface.MONOSPACE, buffer.get());
            try (RandomAccessFile output = new RandomAccessFile(font.file, "rw")) { output.setLength(8L * 1024 * 1024 + 1); }
            applyFontSettings(scenario, context); assertFont(scenario, android.graphics.Typeface.MONOSPACE, buffer.get());
            assertTrue(font.file.delete()); scenario.recreate(); await(scenario, IdeEditorSettingsUiTest::ready);
            assertFont(scenario, android.graphics.Typeface.MONOSPACE, buffer.get());
            font.copy(fixture); applyFontSettings(scenario, context); assertFont(scenario, expected, buffer.get());
            menu(scenario, context, R.string.ide_editor_settings);
            onView(withId(android.R.id.button3)).inRoot(isDialog()).perform(click());
            await(scenario, IdeEditorSettingsUiTest::ready); assertFalse(IdeEditorSettings.load(context).customFont);
            assertFont(scenario, android.graphics.Typeface.MONOSPACE, buffer.get()); assertSelection(scenario, 6, 12, draft);
            menu(scenario, context, R.string.ide_undo);
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(original));
            menu(scenario, context, R.string.ide_redo);
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft));
            assertEquals(original, new String(Files.readAllBytes(first.toPath()), StandardCharsets.UTF_8));
        }
        } finally { restore(preferences, previous); IdePreference.setEnabled(context, enabled); workspace.deleteProject(project); }
    }
    private static float fontWidth(android.graphics.Typeface font) {
        android.graphics.Paint paint = new android.graphics.Paint(); paint.setTypeface(font); paint.setTextSize(32);
        return paint.measureText("iiiiii");
    }
    private static void assertFont(IdeActivityScenario scenario, android.graphics.Typeface expected,
            io.github.rosemoe.sora.text.Content buffer) {
        scenario.onActivity(a -> {
            IdeCodeEditor e = editor(a.findViewById(android.R.id.content)); assertSame(buffer, e.getText());
            assertEquals(fontWidth(expected), fontWidth(e.getTypefaceText()), 0.1f);
            assertEquals(fontWidth(expected), fontWidth(e.getTypefaceLineNumber()), 0.1f);
            assertTrue(e.canUndo());
        });
    }
    private static void applyFontSettings(IdeActivityScenario scenario, Context context) {
        menu(scenario, context, R.string.ide_editor_settings);
        onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
        await(scenario, IdeEditorSettingsUiTest::ready);
    }
    private static final class FontFixture implements AutoCloseable {
        final File file, backup;
        final boolean hadFile, hadParent, wasLink;
        final byte[] original;
        final java.nio.file.Path link;
        FontFixture(File file) throws Exception {
            this.file = file; hadParent = file.getParentFile().exists();
            if (!hadParent) assertTrue(file.getParentFile().mkdirs());
            wasLink = Files.isSymbolicLink(file.toPath()); hadFile = file.exists() || wasLink;
            assertTrue(!hadFile || wasLink || file.isFile());
            link = wasLink ? Files.readSymbolicLink(file.toPath()) : null;
            original = hadFile && !wasLink ? Files.readAllBytes(file.toPath()) : null;
            backup = new File(file.getParentFile(), ".font.ttf.ide-test-" + UUID.randomUUID());
            if (hadFile) assertTrue(file.renameTo(backup));
        }
        void copy(File source) throws IOException { Files.copy(source.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING); }
        @Override public void close() throws Exception {
            Files.deleteIfExists(file.toPath());
            if (hadFile) {
                assertTrue(backup.renameTo(file)); assertEquals(wasLink, Files.isSymbolicLink(file.toPath()));
                if (wasLink) assertEquals(link, Files.readSymbolicLink(file.toPath())); else assertArrayEquals(original, Files.readAllBytes(file.toPath()));
            } else assertFalse(file.exists());
            if (!hadParent) assertTrue(file.getParentFile().delete());
        }
    }
    private static void restore(SharedPreferences preferences, Map<String, ?> values) {
        SharedPreferences.Editor edit = preferences.edit().clear();
        for (Map.Entry<String, ?> entry : values.entrySet()) {
            Object v = entry.getValue(); String k = entry.getKey();
            if (v instanceof Boolean) edit.putBoolean(k, (Boolean)v);
            else if (v instanceof Integer) edit.putInt(k, (Integer)v);
            else if (v instanceof Long) edit.putLong(k, (Long)v);
            else if (v instanceof Float) edit.putFloat(k, (Float)v);
            else if (v instanceof String) edit.putString(k, (String)v);
            else if (v instanceof Set) edit.putStringSet(k, new HashSet<>((Set<String>)v));
        }
        assertTrue(edit.commit());
    }
    private static boolean ready(IdeActivity a) {
        IdeCodeEditor e = editor(a.findViewById(android.R.id.content)); return e != null && e.isEditable();
    }
    private static void toggle(Context context, int label) {
        onView(withText(context.getString(label))).inRoot(isDialog()).perform(scrollTo(), click());
    }
    private static void setFont(int size) {
        onView(withId(R.id.ide_editor_font_size)).inRoot(isDialog()).perform(scrollTo(), setProgress(size - 6));
    }
    private static void setUiFont(int percent) {
        onView(withId(R.id.ide_ui_font_scale)).inRoot(isDialog()).perform(setProgress(percent - 50));
    }
    private static androidx.test.espresso.ViewAction setProgress(int progress) {
        return new androidx.test.espresso.ViewAction() {
            @Override public org.hamcrest.Matcher<View> getConstraints() { return isAssignableFrom(SeekBar.class); }
            @Override public String getDescription() { return "set text size slider"; }
            @Override public void perform(androidx.test.espresso.UiController controller, View view) { ((SeekBar) view).setProgress(progress); }
        };
    }
    private static void assertSettings(IdeActivityScenario scenario, int size, int tab, boolean wrap) {
        scenario.onActivity(a -> {
            IdeCodeEditor e = editor(a.findViewById(android.R.id.content)); assertEquals(tab, e.getTabWidth()); assertEquals(wrap, e.isWordwrap());
            assertEquals(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, size,
                a.getApplicationContext().getResources().getDisplayMetrics()), e.getTextSizePx(), 0.01);
        });
    }
    private static void assertSelection(IdeActivityScenario scenario, int start, int end, String text) {
        scenario.onActivity(a -> {
            IdeCodeEditor e = editor(a.findViewById(android.R.id.content)); assertEquals(text, e.getText().toString());
            assertEquals(start, e.getCursor().getLeft()); assertEquals(end, e.getCursor().getRight());
        });
    }
    private static void openProject(IdeActivityScenario scenario, File project) {
        await(scenario, a -> {
            java.util.ArrayList<View> loading = new java.util.ArrayList<>();
            a.findViewById(android.R.id.content).findViewsWithText(loading, a.getString(R.string.ide_loading_projects), View.FIND_VIEWS_WITH_TEXT);
            return loading.isEmpty() && clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_open_project), false);
        });
        onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
    }
    private static void open(IdeActivityScenario scenario, File file, String text) {
        await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), file.getName(), false));
        await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null
            && editor(a.findViewById(android.R.id.content)).getText().toString().equals(text));
    }
    private static void menu(IdeActivityScenario scenario, Context context, int action) {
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
    private static void await(IdeActivityScenario scenario, Condition condition) {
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
