package com.termux.ui.ide;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckedTextView;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.espresso.DataInteraction;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.termux.ui.R;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.platform.IdePreference;
import com.termux.ui.platform.UiThemePreference;
import com.termux.terminal.TerminalSession;
import com.termux.view.TerminalView;

import org.hamcrest.Description;
import org.hamcrest.TypeSafeMatcher;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static androidx.test.espresso.Espresso.onData;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.swipeUp;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.RootMatchers.isPlatformPopup;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom;
import static androidx.test.espresso.matcher.ViewMatchers.isSelected;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static androidx.test.espresso.matcher.ViewMatchers.withId;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static com.termux.ui.ide.IdeOriginalModelUiTest.await;
import static com.termux.ui.ide.IdeOriginalModelUiTest.editor;
import static com.termux.ui.ide.IdeOriginalModelUiTest.open;
import static com.termux.ui.ide.IdeOriginalModelUiTest.openProject;
import static com.termux.ui.ide.IdeOriginalModelUiTest.restore;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.not;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeWorkspaceSidebarUiTest {
    @Test public void projectTerminalSharesBottomPaneAndRetainsShell() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(app);
        UiThemePreference theme = UiThemePreference.load(app);
        SharedPreferences preferences = app.getSharedPreferences("termux_ide", 0);
        Map<String, ?> previous = new HashMap<>(preferences.getAll());
        IdeWorkspace workspace = new IdeWorkspace(new File(app.getFilesDir(), "home/projects"));
        File project = workspace.project("Terminal-" + UUID.randomUUID());
        assertTrue(project.mkdir());
        File file = new File(project, "Source.txt");
        workspace.write(file, "Terminal fixture\n");
        assertTrue(new File(project, "prompt parent/CurrentDir").mkdirs());
        AtomicReference<TerminalSession> shell = new AtomicReference<>();
        try {
            IdePreference.setEnabled(app, true);
            UiThemePreference.LIGHT.save(app);
            IdeProjectStartup.save(app, false, false);
            assertTrue(preferences.edit().putString("workspace_shortcuts", "FILES,BUILD,BUILD_LOG,PROJECT_SEARCH")
                .putBoolean("workspace_sidebar_pinned", true).commit());
            try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app, IdeActivity.class))) {
                openProject(scenario, project);
                open(scenario, file, "Terminal fixture\n");
                scenario.onActivity(activity -> assertShortcuts(activity,
                    R.string.ide_files, R.string.ide_project_search, R.string.ide_build, R.string.ide_task));
                File dockProof = new File(project, "shell-proof.txt");
                File promptProof = new File(project, "shell-prompt.txt");
                AtomicInteger height = new AtomicInteger();
                AtomicReference<View> editor = new AtomicReference<>(), dock = new AtomicReference<>();
                onView(withId(R.id.ide_toggle_bottom_panel)).perform(click());
                await(scenario, activity -> {
                    TerminalView terminal = activity.findViewById(R.id.ide_project_terminal);
                    return terminal != null && terminal.isShown() && terminal.getCurrentSession().getPid() > 0;
                });
                scenario.onActivity(activity -> {
                    TerminalView terminal = activity.findViewById(R.id.ide_project_terminal);
                    shell.set(terminal.getCurrentSession());
                    editor.set(activity.findViewById(R.id.ide_workspace_editor));
                    dock.set(activity.findViewById(R.id.ide_log_dock));
                    height.set(dock.get().getHeight());
                    assertSame(dock.get(), terminal.getParent().getParent().getParent());
                    assertEquals(1, ((ViewGroup) activity.findViewById(R.id.ide_terminal_tabs)).getChildCount());
                    assertEquals(Configuration.UI_MODE_NIGHT_NO,
                        activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK);
                    assertEquals(activity.getColor(R.color.local_games_terminal_background), terminal.getTerminalBackgroundColor());
                    assertTrue(editor.get().isShown());
                    assertTrue(activity.findViewById(R.id.ide_file_tree).isShown());
                    assertTrue(terminal.requestFocus());
                    byte[] command = ("{ printf '%s\\n' \"${PS1@P}\"; cd 'prompt parent/CurrentDir';"
                        + " printf '%s\\n' \"${PS1@P}\"; cd ../..; } > shell-prompt.txt;"
                        + " terminal_probe=ready; printf '%s\\n' \"$terminal_probe\" > shell-proof.txt\r")
                        .getBytes(StandardCharsets.UTF_8);
                    shell.get().write(command, 0, command.length);
                });
                await(scenario, activity -> dockProof.length() > 0);
                assertEquals("ready\n", new String(Files.readAllBytes(dockProof.toPath()), StandardCharsets.UTF_8));
                String prompt = new String(Files.readAllBytes(promptProof.toPath()), StandardCharsets.UTF_8);
                assertTrue(prompt.contains(project.getName()));
                assertTrue(prompt.contains("CurrentDir"));
                assertFalse(prompt.contains("/" + project.getName()));
                assertFalse(prompt.contains("/CurrentDir"));
                assertFalse(prompt.contains("prompt parent"));
                onView(withId(R.id.ide_log_filter_toggle)).check(matches(not(isDisplayed())));
                onView(withContentDescription(R.string.ide_task)).perform(click());
                onView(withId(R.id.ide_build_log_panel)).check(matches(isDisplayed()));
                onView(withId(R.id.ide_log_filter_toggle)).check(matches(isDisplayed()));
                onView(withId(R.id.ide_toggle_bottom_panel)).perform(click());
                onView(withId(R.id.ide_log_dock)).check(matches(not(isDisplayed())));
                onView(withId(R.id.ide_toggle_bottom_panel)).perform(click());
                onView(withId(R.id.ide_build_log_panel)).check(matches(isDisplayed()));
                scenario.onActivity(activity -> {
                    assertSame(editor.get(), activity.findViewById(R.id.ide_workspace_editor));
                    assertSame(dock.get(), activity.findViewById(R.id.ide_log_dock));
                    assertEquals(height.get(), dock.get().getHeight());
                    assertFalse(activity.findViewById(R.id.ide_project_terminal).hasFocus());
                });
                onView(withId(R.id.ide_workspace_overflow)).perform(click());
                chooseOverflow(app, R.string.ide_terminal);
                scenario.onActivity(activity -> {
                    TerminalView terminal = activity.findViewById(R.id.ide_project_terminal);
                    assertTrue(terminal.isShown());
                    assertSame(shell.get(), terminal.getCurrentSession());
                    byte[] command = "printf '%s\\n' \"$terminal_probe\" >> shell-proof.txt\r".getBytes(StandardCharsets.UTF_8);
                    shell.get().write(command, 0, command.length);
                });
                await(scenario, activity -> dockProof.length() == 12);
                assertEquals("ready\nready\n", new String(Files.readAllBytes(dockProof.toPath()), StandardCharsets.UTF_8));
                scenario.recreate();
                await(scenario, activity -> {
                    TerminalView terminal = activity.findViewById(R.id.ide_project_terminal);
                    return terminal != null && terminal.isShown() && terminal.getCurrentSession() == shell.get();
                });
                onView(withId(R.id.ide_reveal_sidebar)).perform(click());
                onView(withId(R.id.ide_file_tree)).check(matches(not(isDisplayed())));
                onView(withId(R.id.ide_log_dock)).check(matches(isDisplayed()));
                onView(withId(R.id.ide_reveal_sidebar)).perform(click());
                onView(withId(R.id.ide_file_tree)).check(matches(isDisplayed()));

                for (int count = 2; count <= 4; count++) {
                    onView(withId(R.id.ide_terminal_add)).perform(click());
                    int expectedCount = count;
                    await(scenario, activity -> {
                        TerminalView terminal = activity.findViewById(R.id.ide_project_terminal);
                        ViewGroup tabs = activity.findViewById(R.id.ide_terminal_tabs);
                        return tabs.getChildCount() == expectedCount && terminal.getCurrentSession().getPid() > 0;
                    });
                }
                AtomicReference<TerminalSession> fourth = new AtomicReference<>();
                File independent = new File(project, "shell-independent.txt");
                scenario.onActivity(activity -> {
                    TerminalView terminal = activity.findViewById(R.id.ide_project_terminal);
                    fourth.set(terminal.getCurrentSession());
                    assertNotSame(shell.get(), fourth.get());
                    byte[] command = "printf '%s\\n' \"${terminal_probe-unset}\" > shell-independent.txt\r".getBytes(StandardCharsets.UTF_8);
                    fourth.get().write(command, 0, command.length);
                });
                await(scenario, activity -> independent.length() == 6);
                assertEquals("unset\n", new String(Files.readAllBytes(independent.toPath()), StandardCharsets.UTF_8));
                screenshot(app, "ide-terminal-bottom.png");
                onView(withId(R.id.ide_terminal_add)).check(matches(withContentDescription(R.string.ide_terminal_limit))).perform(click());
                scenario.onActivity(activity -> {
                    ViewGroup tabs = activity.findViewById(R.id.ide_terminal_tabs);
                    assertEquals(4, tabs.getChildCount());
                    ((ViewGroup) tabs.getChildAt(0)).getChildAt(0).performClick();
                    TerminalView terminal = activity.findViewById(R.id.ide_project_terminal);
                    assertSame(shell.get(), terminal.getCurrentSession());
                    ((ViewGroup) tabs.getChildAt(3)).getChildAt(1).performClick();
                    assertEquals(3, tabs.getChildCount());
                });
                await(scenario, activity -> !fourth.get().isRunning());
                onView(withId(R.id.ide_terminal_add)).perform(click());
                onView(withText(app.getString(R.string.ide_terminal_tab, 5))).check(matches(isDisplayed()));
                onView(withId(R.id.ide_toggle_bottom_panel)).perform(click());
                onView(withId(R.id.ide_workspace_overflow)).perform(click());
                chooseOverflow(app, R.string.ide_preferences);
                onView(withText(R.string.ide_preferences_appearance)).check(matches(isDisplayed()));
                onView(withId(R.id.ide_reveal_sidebar)).perform(click());
                onView(withId(R.id.ide_log_dock)).check(matches(not(isDisplayed())));
                UiThemePreference.DARK.save(app);
                scenario.recreate();
                onView(withId(R.id.ide_workspace_toolbar)).check(matches(not(isDisplayed())));
                onView(withId(R.id.ide_reveal_sidebar)).perform(click());
                onView(withText(R.string.ide_preferences_appearance)).check(matches(isDisplayed()));
                onView(withId(R.id.ide_toggle_bottom_panel)).perform(click());
                scenario.onActivity(activity -> {
                    ViewGroup tabs = activity.findViewById(R.id.ide_terminal_tabs);
                    assertEquals(4, tabs.getChildCount());
                    ((ViewGroup) tabs.getChildAt(0)).getChildAt(0).performClick();
                    TerminalView terminal = activity.findViewById(R.id.ide_project_terminal);
                    assertSame(shell.get(), terminal.getCurrentSession());
                    assertEquals(Configuration.UI_MODE_NIGHT_YES,
                        activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK);
                    assertEquals(activity.getColor(R.color.local_games_terminal_background), terminal.getTerminalBackgroundColor());
                });
                scenario.onActivity(activity -> {
                    ViewGroup tabs = activity.findViewById(R.id.ide_terminal_tabs);
                    while (tabs.getChildCount() > 0) ((ViewGroup) tabs.getChildAt(0)).getChildAt(1).performClick();
                });
                onView(withText(R.string.ide_terminal_empty)).check(matches(isDisplayed()));
                onView(withId(R.id.ide_toggle_bottom_panel)).perform(click());
                onView(withId(R.id.ide_toggle_bottom_panel)).perform(click());
                onView(withText(R.string.ide_terminal_empty)).check(matches(isDisplayed()));
                onView(withId(R.id.ide_terminal_add)).perform(click());
                onView(withText(app.getString(R.string.ide_terminal_tab, 6))).check(matches(isDisplayed()));
            }
        } finally {
            theme.save(app);
            restore(preferences, previous);
            app.getSharedPreferences("termux_ide_recent_projects", 0).edit().remove(project.getAbsolutePath()).commit();
            IdePreference.setEnabled(app, enabled);
            workspace.deleteProject(project);
        }
    }

    @Test public void iconShortcutsCanBePinnedLimitedScrolledAndRestored() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(app);
        SharedPreferences preferences = app.getSharedPreferences("termux_ide", 0);
        SharedPreferences recent = app.getSharedPreferences("termux_ide_recent_projects", 0);
        Map<String, ?> previous = new HashMap<>(preferences.getAll());
        IdeWorkspace workspace = new IdeWorkspace(new File(app.getFilesDir(), "home/projects"));
        File project = workspace.project("Sidebar-" + UUID.randomUUID());
        assertTrue(project.mkdir());
        File file = new File(project, "Source.txt");
        workspace.write(file, "Sidebar\n");
        try {
            IdePreference.setEnabled(app, true);
            IdeProjectStartup.save(app, false, false);
            assertTrue(preferences.edit().remove("workspace_shortcuts").putBoolean("workspace_sidebar_pinned", true).commit());
            try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app, IdeActivity.class))) {
                openProject(scenario, project);
                open(scenario, file, "Sidebar\n");
                await(scenario, activity -> editor(activity.findViewById(android.R.id.content)).isEditable());
                scenario.onActivity(activity -> assertDefaultShortcuts(activity, false));
                onView(withId(R.id.ide_editor_sync)).check(matches(allOf(isDisplayed(),
                    withContentDescription(R.string.ide_sync_project))));
                onView(allOf(withText(project.getName()), isDisplayed())).check(doesNotExist());
                onView(withId(R.id.ide_editor_find)).check(matches(not(isDisplayed())));
                AtomicInteger tabWidth = new AtomicInteger();
                scenario.onActivity(activity -> {
                    View sync = activity.findViewById(R.id.ide_editor_sync);
                    ViewGroup header = (ViewGroup) sync.getParent();
                    assertSame(activity.findViewById(R.id.ide_editor_overflow),
                        header.getChildAt(header.indexOfChild(sync) + 1));
                    tabWidth.set(activity.findViewById(R.id.ide_editor_tabs).getWidth());
                    assertTrue(tabWidth.get() > 0);
                    assertTrue(activity.findViewById(R.id.ide_workspace_tool_host).getWidth()
                        <= Math.round(184 * activity.getResources().getDisplayMetrics().density));
                });
                onView(withId(R.id.ide_editor_overflow)).perform(click());
                chooseOverflow(app, R.string.ide_show_editor_shortcuts);
                onView(withId(R.id.ide_editor_find)).check(matches(isDisplayed()));
                scenario.onActivity(activity -> assertEquals(tabWidth.get(), activity.findViewById(R.id.ide_editor_tabs).getWidth()));
                onView(withId(R.id.ide_editor_overflow)).perform(click());
                chooseOverflow(app, R.string.ide_hide_editor_shortcuts);
                onView(withId(R.id.ide_editor_find)).check(matches(not(isDisplayed())));
                screenshot(app, "ide-sidebar-workspace.png");
                scenario.onActivity(activity -> {
                    IdeCodeEditor input = editor(activity.findViewById(android.R.id.content));
                    input.getText().insert(0, 0, "Saved ");
                });
                onView(withId(R.id.ide_editor_overflow)).perform(click());
                chooseOverflow(app, R.string.ide_save);
                await(scenario, activity -> {
                    try {
                        IdeCodeEditor input = editor(activity.findViewById(android.R.id.content));
                        return input != null && input.isEditable()
                            && "Saved Sidebar\n".equals(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
                    } catch (IOException error) {
                        throw new AssertionError(error);
                    }
                });

                onView(withId(R.id.ide_workspace_overflow)).perform(click());
                assertMenu(app, R.string.ide_customize_sidebar, R.string.ide_symbol_outline, R.string.ide_pin_sidebar, R.string.ide_new_entry);
                assertMenu(app, R.string.ide_project_index, R.string.ide_sync_project);
                chooseOverflow(app, R.string.ide_customize_sidebar);
                candidate(app, R.string.ide_task, true, false);
                candidate(app, R.string.ide_preferences, false, true);
                candidate(app, R.string.ide_preferences, false, false);
                candidate(app, R.string.ide_task, true, true);
                candidate(app, R.string.ide_preferences, false, true);
                candidate(app, R.string.ide_preferences, true, false);
                screenshot(app, "ide-sidebar-picker.png");
                onView(withContentDescription(R.string.ide_files)).perform(click());

                scenario.onActivity(activity -> assertDefaultShortcuts(activity, true));
                onView(withId(R.id.ide_workspace_overflow)).perform(click());
                chooseOverflow(app, R.string.ide_task);
                onView(withId(R.id.ide_build_log_panel)).check(matches(isDisplayed()));
                onView(withText(R.string.ide_hide_log)).check(doesNotExist());
                onView(withText(R.string.ide_export_apk)).check(doesNotExist());
                onView(withText(R.string.ide_export_build_log)).check(doesNotExist());
                onView(withId(R.id.ide_workspace_overflow)).perform(click());
                assertMenu(app, R.string.ide_export_apk, R.string.ide_find_replace);
                chooseOverflow(app, R.string.ide_task);
                onView(withId(R.id.ide_build_log_panel)).check(matches(not(isDisplayed())));

                onView(withId(R.id.ide_editor_overflow)).perform(click());
                assertMenu(app, R.string.ide_find_replace, R.string.ide_project_index, R.string.ide_symbol_outline);
                chooseOverflow(app, R.string.ide_find_file);
                onView(withId(R.id.ide_editor_search_overlay)).check(matches(isDisplayed()));
                onView(withId(R.id.ide_search_replacement)).check(matches(not(isDisplayed())));
                onView(withId(R.id.ide_search_toggle_replacement)).perform(click());
                onView(withId(R.id.ide_search_replacement)).check(matches(isDisplayed()));
                onView(withId(R.id.ide_search_close)).perform(click());
                onView(withId(R.id.ide_editor_search_overlay)).check(matches(not(isDisplayed())));

                scenario.onActivity(activity -> {
                    IdeCodeEditor input = editor(activity.findViewById(android.R.id.content));
                    input.getText().insert(0, 0, "Draft ");
                    input.setSelection(4);
                });
                onView(withId(R.id.ide_editor_overflow)).perform(click());
                chooseOverflow(app, R.string.ide_editor_fullscreen);
                onView(withId(R.id.ide_workspace_toolbar)).check(matches(not(isDisplayed())));
                scenario.recreate();
                await(scenario, activity -> {
                    View exit = activity.findViewById(R.id.ide_editor_exit_fullscreen);
                    return exit != null && exit.isShown();
                });
                scenario.onActivity(activity -> {
                    IdeCodeEditor input = editor(activity.findViewById(android.R.id.content));
                    assertEquals("Draft Saved Sidebar\n", input.getText().toString());
                    assertEquals(4, input.getSelectionStart());
                    assertEquals(View.GONE, activity.findViewById(R.id.local_games_top_tabs).getVisibility());
                    activity.getOnBackPressedDispatcher().onBackPressed();
                });
                onView(withId(R.id.ide_workspace_toolbar)).check(matches(isDisplayed()));

                onView(withId(R.id.ide_workspace_sidebar_pin)).check(matches(isSelected())).perform(click());
                onView(withId(R.id.ide_workspace_sidebar_pin)).check(matches(not(isSelected())));
                assertFalse(preferences.getBoolean("workspace_sidebar_pinned", true));
                await(scenario, activity -> !activity.findViewById(R.id.ide_workspace_toolbar).isShown());
                onView(withId(R.id.ide_editor_sync)).check(matches(isDisplayed()));
                onView(withId(R.id.ide_reveal_sidebar)).perform(click());
                onView(withId(R.id.ide_workspace_sidebar_pin)).check(matches(not(isSelected()))).perform(click());
                onView(withId(R.id.ide_workspace_sidebar_pin)).check(matches(isSelected()));
                assertTrue(preferences.getBoolean("workspace_sidebar_pinned", false));
                onView(withId(R.id.ide_workspace_toolbar)).check(matches(isDisplayed()));

                scenario.recreate();
                await(scenario, activity -> activity.findViewById(R.id.ide_workspace_toolbar) != null);
                onView(withId(R.id.ide_workspace_sidebar_pin)).check(matches(isSelected()));
                scenario.onActivity(activity -> {
                    assertDefaultShortcuts(activity, true);
                    View rail = activity.findViewById(R.id.ide_workspace_toolbar);
                    ViewGroup.LayoutParams params = rail.getLayoutParams();
                    params.height = Math.round(150 * activity.getResources().getDisplayMetrics().density);
                    rail.setLayoutParams(params);
                });
                await(scenario, activity -> ((ScrollView) activity.findViewById(R.id.ide_workspace_shortcuts)).canScrollVertically(1));
                onView(withId(R.id.ide_workspace_shortcuts)).perform(swipeUp());
                await(scenario, activity -> activity.findViewById(R.id.ide_workspace_shortcuts).getScrollY() > 0);
                onView(withId(R.id.ide_workspace_overflow)).check(matches(isDisplayed()));
                scenario.onActivity(activity -> {
                    ViewGroup row = shortcutRow(activity);
                    assertTrue(row.getChildAt(row.getChildCount() - 1).performClick());
                });
                onView(allOf(withText(R.string.ide_preferences), isDisplayed())).check(matches(isDisplayed()));
                onView(withText(R.string.ide_preferences_appearance)).perform(click());
                onView(withText(R.string.ide_ui_font_size)).check(matches(isDisplayed()));
                onView(withText(R.string.ide_editor_settings)).check(matches(isDisplayed()));
                screenshot(app, "ide-preferences.png");
                scenario.onActivity(activity -> activity.getOnBackPressedDispatcher().onBackPressed());
                onView(withText(R.string.ide_preferences_gradle)).check(matches(isDisplayed()));
            }
        } finally {
            restore(preferences, previous);
            recent.edit().remove(project.getAbsolutePath()).commit();
            IdePreference.setEnabled(app, enabled);
            workspace.deleteProject(project);
        }
    }

    private static void screenshot(Context app, String name) throws IOException {
        Bitmap screenshot = InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
        try (FileOutputStream output = new FileOutputStream(new File(app.getCacheDir(), name))) {
            assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG, 100, output));
        } finally {
            screenshot.recycle();
        }
    }

    private static ViewGroup shortcutRow(IdeActivity activity) {
        ScrollView scroll = activity.findViewById(R.id.ide_workspace_shortcuts);
        return (ViewGroup) scroll.getChildAt(0);
    }

    private static void assertDefaultShortcuts(IdeActivity activity, boolean preferencesPinned) {
        assertShortcuts(activity, R.string.ide_files, R.string.ide_project_search, R.string.ide_symbol_outline,
            R.string.ide_build, R.string.ide_gradle_tasks, R.string.ide_terminal,
            preferencesPinned ? R.string.ide_run_logs : R.string.ide_task,
            preferencesPinned ? R.string.ide_preferences : R.string.ide_run_logs);
    }

    private static void assertShortcuts(IdeActivity activity, int... expected) {
        ViewGroup row = shortcutRow(activity);
        assertEquals(expected.length, row.getChildCount());
        for (int i = 0; i < expected.length; i++) {
            TextView shortcut = (TextView) row.getChildAt(i);
            assertEquals(activity.getString(expected[i]), shortcut.getContentDescription());
            assertEquals(0, shortcut.getText().length());
            assertNotNull(shortcut.getCompoundDrawablesRelative()[0]);
        }
    }

    private static void candidate(Context app, int title, boolean checked, boolean toggle) {
        DataInteraction item = onData(new TypeSafeMatcher<Object>() {
            @Override protected boolean matchesSafely(Object value) {
                if (!(value instanceof Enum<?>)) return false;
                String expected = title == R.string.ide_task ? "BUILD_LOG" : "TOOLS";
                return expected.equals(((Enum<?>) value).name());
            }
            @Override public void describeTo(Description description) { description.appendText(app.getString(title)); }
        }).inAdapterView(withId(R.id.ide_workspace_shortcut_picker));
        item.check((view, error) -> {
            if (error != null) throw error;
            CheckedTextView candidate = (CheckedTextView) view;
            assertEquals(app.getString(title), candidate.getText().toString());
            assertNotNull(candidate.getCompoundDrawablesRelative()[0]);
            assertEquals(checked, candidate.isChecked());
        });
        if (toggle) item.perform(click());
    }

    private static void chooseOverflow(Context app, int title) {
        onData(new TypeSafeMatcher<Object>() {
            @Override protected boolean matchesSafely(Object value) {
                return value instanceof MenuItem && app.getString(title).contentEquals(((MenuItem) value).getTitle());
            }
            @Override public void describeTo(Description description) { description.appendText(app.getString(title)); }
        }).inRoot(isPlatformPopup()).check((view, error) -> {
            if (error != null) throw error;
            assertNotNull(view.findViewById(androidx.appcompat.R.id.icon));
        }).perform(click());
    }

    private static void assertMenu(Context app, int present, int... absent) {
        onView(isAssignableFrom(ListView.class)).inRoot(isPlatformPopup()).check((view, error) -> {
            if (error != null) throw error;
            ListView list = (ListView) view;
            Set<String> titles = new HashSet<>();
            for (int i = 0; i < list.getAdapter().getCount(); i++) {
                Object item = list.getAdapter().getItem(i);
                if (item instanceof MenuItem) titles.add(((MenuItem) item).getTitle().toString());
            }
            assertTrue(titles.contains(app.getString(present)));
            for (int title : absent) assertFalse(titles.contains(app.getString(title)));
        });
    }
}
