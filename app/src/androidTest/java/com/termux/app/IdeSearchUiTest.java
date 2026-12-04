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
import com.termux.ui.ide.IdeCodeEditor;
import com.termux.ui.ide.IdeWorkspace;
import com.termux.ui.platform.IdePreference;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.atomic.*;
import org.hamcrest.Description;
import org.hamcrest.TypeSafeMatcher;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasToString;
import static org.hamcrest.Matchers.containsString;

@RunWith(AndroidJUnit4.class)
public class IdeSearchUiTest {
    @androidx.test.filters.SdkSuppress(minSdkVersion = 26)
    @Test(timeout = 180000) public void captureReplacementKeepsDraftUndoAndOptionsAcrossRecreationAndRejectsBadReferences() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project = workspace.project("ui-capture-" + UUID.randomUUID()); assertTrue(project.mkdir());
        File source = new File(project, "text.txt");
        String disk = "disk contents\n", draft = "😀foo12 foo3", pattern = "(?<word>foo)([0-9]+)", replacement = "${word}-$2";
        workspace.write(source, disk);
        try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
            await(scenario, a -> {
                java.util.ArrayList<View> loading = new java.util.ArrayList<>();
                a.findViewById(android.R.id.content).findViewsWithText(loading,
                    a.getString(R.string.ide_loading_projects), View.FIND_VIEWS_WITH_TEXT);
                return loading.isEmpty() && clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_open_project));
            }, 20000);
            onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
            await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), source.getName()), 20000);
            await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null
                && editor(a.findViewById(android.R.id.content)).isEditable(), 20000);
            scenario.onActivity(a -> { IdeCodeEditor e = editor(a.findViewById(android.R.id.content)); e.getText().replace(0, e.length(), draft); });
            menu(scenario, R.string.ide_find_replace);
            onView(withId(R.id.ide_search_regex)).perform(scrollTo(), click());
            onView(withId(R.id.ide_search_groups)).perform(scrollTo(), click());
            onView(withId(R.id.ide_search_query)).perform(replaceText(pattern));
            onView(withId(R.id.ide_search_replacement)).perform(replaceText(replacement)); closeSoftKeyboard();
            await(scenario, a -> a.findViewById(R.id.ide_search_replace_all).isEnabled(), 20000);
            scenario.recreate();
            await(scenario, a -> {
                CheckBox groups = a.findViewById(R.id.ide_search_groups);
                return groups != null && groups.isChecked() && groups.isEnabled()
                    && ((CheckBox) a.findViewById(R.id.ide_search_regex)).isChecked()
                    && ((EditText) a.findViewById(R.id.ide_search_replacement)).getText().toString().equals(replacement)
                    && a.findViewById(R.id.ide_search_replace_all).isEnabled();
            }, 20000);
            onView(withId(R.id.ide_search_replacement)).perform(replaceText("$9")); closeSoftKeyboard();
            onView(withId(R.id.ide_search_replace_all)).perform(click());
            await(scenario, a -> ((TextView) a.findViewById(R.id.ide_search_count)).getText().toString()
                .equals(a.getString(R.string.ide_search_invalid_replacement)), 20000);
            scenario.onActivity(a -> assertEquals(draft, editor(a.findViewById(android.R.id.content)).getText().toString()));
            onView(withId(R.id.ide_search_replacement)).perform(replaceText(replacement)); closeSoftKeyboard();
            onView(withId(R.id.ide_search_next)).perform(click()); onView(withId(R.id.ide_search_replace)).perform(click());
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals("😀foo-12 foo3")
                && editor(a.findViewById(android.R.id.content)).getSelectionStart() == 8, 20000);
            onView(withId(R.id.ide_search_close)).perform(click()); menu(scenario, R.string.ide_undo);
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft), 20000);
            menu(scenario, R.string.ide_find_replace);
            await(scenario, a -> a.findViewById(R.id.ide_search_replace_all).isEnabled(), 20000);
            scenario.onActivity(a -> {
                a.findViewById(R.id.ide_search_replace_all).performClick();
                editor(a.findViewById(android.R.id.content)).getText().insert(0, 0, "changed ");
            });
            await(scenario, a -> a.findViewById(R.id.ide_search_replace_all).isEnabled(), 20000);
            scenario.onActivity(a -> assertEquals("changed " + draft, editor(a.findViewById(android.R.id.content)).getText().toString()));
            onView(withId(R.id.ide_search_close)).perform(click()); menu(scenario, R.string.ide_undo);
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft), 20000);
            menu(scenario, R.string.ide_find_replace);
            await(scenario, a -> a.findViewById(R.id.ide_search_replace_all).isEnabled(), 20000);
            onView(withId(R.id.ide_search_replace_all)).perform(click());
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals("😀foo-12 foo-3"), 20000);
            scenario.recreate();
            await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null
                && editor(a.findViewById(android.R.id.content)).getText().toString().equals("😀foo-12 foo-3")
                && ((CheckBox) a.findViewById(R.id.ide_search_groups)).isChecked(), 20000);
            closeSoftKeyboard(); onView(withId(R.id.ide_search_close)).perform(click()); menu(scenario, R.string.ide_undo);
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft), 20000);
            assertEquals(disk, new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8));
        } finally { IdePreference.setEnabled(context, enabled); workspace.deleteProject(project); }
    }
    @Test(timeout = 180000) public void projectRegexSearchUsesDraftPositionsAndRejectsChangedDiskTargets() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project = workspace.project("ui-project-regex-" + UUID.randomUUID()); assertTrue(project.mkdir());
        File source = new File(project, "text.txt"), other = new File(project, "Other.txt"), third = new File(project, "Third.txt");
        String disk = "disk contents\n", draft = "first\r\n😀 NeedLE42\rneedle\nend", otherText = "NeedLE7\nneedle";
        workspace.write(source, disk); workspace.write(other, otherText); workspace.write(third, "NeedLE99");
        try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
            await(scenario, a -> {
                java.util.ArrayList<View> loading = new java.util.ArrayList<>();
                a.findViewById(android.R.id.content).findViewsWithText(loading,
                    a.getString(R.string.ide_loading_projects), View.FIND_VIEWS_WITH_TEXT);
                return loading.isEmpty() && clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_open_project));
            }, 20000);
            onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
            await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), source.getName()), 20000);
            await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null
                && editor(a.findViewById(android.R.id.content)).isEditable(), 20000);
            scenario.onActivity(a -> { IdeCodeEditor e = editor(a.findViewById(android.R.id.content)); e.getText().replace(0, e.length(), draft); });
            menu(scenario, R.string.ide_project_search);
            scenario.onActivity(a -> ((android.widget.CheckBox) a.findViewById(R.id.ide_project_search_regex)).setChecked(true));
            onView(withId(R.id.ide_project_search_query)).perform(replaceText("(?<=😀 )n.edle[0-9]+|^needle$")); closeSoftKeyboard();
            awaitProjectSearchRows(3);
            onView(withId(R.id.ide_project_search_case)).perform(click()); awaitProjectSearchRows(2);
            onView(withId(R.id.ide_project_search_case)).perform(click()); awaitProjectSearchRows(3);
            onView(withId(R.id.ide_project_search_query)).perform(replaceText("[")); closeSoftKeyboard();
            long deadline = SystemClock.uptimeMillis() + 20000; AtomicBoolean invalid = new AtomicBoolean();
            while (SystemClock.uptimeMillis() < deadline && !invalid.get()) {
                onView(withId(R.id.ide_project_search_status)).check((view, error) -> {
                    if (error != null) throw error;
                    invalid.set(((TextView) view).getText().toString().startsWith(context.getString(R.string.ide_search_invalid_regex, "")));
                });
                if (!invalid.get()) SystemClock.sleep(100);
            }
            assertTrue("Malformed project regex must show an error", invalid.get()); awaitProjectSearchRows(0);
            onView(withId(R.id.ide_project_search_query)).perform(replaceText("^|$")); closeSoftKeyboard();
            awaitProjectSearchSummary(0);
            onView(withId(R.id.ide_project_search_query)).perform(replaceText("(?<=😀 )n.edle[0-9]+")); closeSoftKeyboard();
            awaitProjectSearchRows(1);
            onData(hasToString(containsString("text.txt:2:4"))).inAdapterView(withId(R.id.ide_project_search_results)).perform(click());
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getSelectionStart() == draft.indexOf("NeedLE42"), 20000);
            menu(scenario, R.string.ide_project_search);
            scenario.onActivity(a -> ((android.widget.CheckBox) a.findViewById(R.id.ide_project_search_regex)).setChecked(true));
            onView(withId(R.id.ide_project_search_query)).perform(replaceText("^NeedLE7$")); closeSoftKeyboard(); awaitProjectSearchRows(1);
            onData(hasToString(containsString("Other.txt:1:1"))).inAdapterView(withId(R.id.ide_project_search_results)).perform(click());
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(otherText), 20000);
            menu(scenario, R.string.ide_navigation_back);
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft)
                && editor(a.findViewById(android.R.id.content)).getSelectionStart() == draft.indexOf("NeedLE42"), 20000);
            menu(scenario, R.string.ide_project_search);
            scenario.onActivity(a -> ((android.widget.CheckBox) a.findViewById(R.id.ide_project_search_regex)).setChecked(true));
            onView(withId(R.id.ide_project_search_query)).perform(replaceText("^NeedLE99$")); closeSoftKeyboard(); awaitProjectSearchRows(1);
            workspace.write(third, "changed after regex search");
            onData(hasToString(containsString("Third.txt:1:1"))).inAdapterView(withId(R.id.ide_project_search_results)).perform(click());
            menu(scenario, R.string.ide_find_replace);
            scenario.onActivity(a -> assertEquals(draft, editor(a.findViewById(android.R.id.content)).getText().toString()));
            assertEquals(disk, new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8));
            assertEquals(otherText, new String(Files.readAllBytes(other.toPath()), StandardCharsets.UTF_8));
        } finally { IdePreference.setEnabled(context, enabled); workspace.deleteProject(project); }
    }
    private static void awaitProjectSearchSummary(int matches) {
        long deadline = SystemClock.uptimeMillis() + 20000; AtomicBoolean ready = new AtomicBoolean();
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String expected = context.getString(R.string.ide_project_search_summary, matches, 3, 0);
        while (SystemClock.uptimeMillis() < deadline) {
            onView(withId(R.id.ide_project_search_status)).check((view, error) -> {
                if (error != null) throw error; ready.set(expected.equals(((TextView) view).getText().toString()));
            });
            if (ready.get()) return; SystemClock.sleep(100);
        }
        fail("Project regex did not finish with the expected summary");
    }
    @Test(timeout = 180000) public void regexSearchReportsInvalidPatternAndRetainsLiteralReplacementAndUndo() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project = workspace.project("ui-regex-" + UUID.randomUUID()); assertTrue(project.mkdir());
        File source = new File(project, "text.txt");
        String disk = "disk contents\n", draft = "foo12\nFOO3\nfood\n😀foo4";
        String pattern = "^f.o[0-9]+$", replacement = "$1\\😀";
        workspace.write(source, disk);
        try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
            await(scenario, a -> {
                java.util.ArrayList<View> loading = new java.util.ArrayList<>();
                a.findViewById(android.R.id.content).findViewsWithText(loading,
                    a.getString(R.string.ide_loading_projects), View.FIND_VIEWS_WITH_TEXT);
                return loading.isEmpty() && clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_open_project));
            }, 20000);
            onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
            await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), source.getName()), 20000);
            await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null
                && editor(a.findViewById(android.R.id.content)).isEditable(), 20000);
            scenario.onActivity(a -> { IdeCodeEditor e = editor(a.findViewById(android.R.id.content)); e.getText().replace(0, e.length(), draft); });
            menu(scenario, R.string.ide_find_replace);
            onView(withId(R.id.ide_search_word)).perform(click());
            onView(withId(R.id.ide_search_regex)).perform(click());
            onView(withId(R.id.ide_search_query)).perform(replaceText(pattern));
            onView(withId(R.id.ide_search_replacement)).perform(replaceText(replacement));
            closeSoftKeyboard();
            await(scenario, a -> ((TextView) a.findViewById(R.id.ide_search_count)).getText().toString().equals("0 / 2"), 20000);
            onView(withId(R.id.ide_search_case)).perform(click());
            await(scenario, a -> ((TextView) a.findViewById(R.id.ide_search_count)).getText().toString().equals("0 / 1"), 20000);
            scenario.recreate();
            await(scenario, a -> {
                CheckBox regex = a.findViewById(R.id.ide_search_regex), word = a.findViewById(R.id.ide_search_word);
                return regex != null && regex.isShown() && regex.isChecked() && word.isChecked() && !word.isEnabled()
                    && ((CheckBox) a.findViewById(R.id.ide_search_case)).isChecked()
                    && ((EditText) a.findViewById(R.id.ide_search_query)).getText().toString().equals(pattern)
                    && ((EditText) a.findViewById(R.id.ide_search_replacement)).getText().toString().equals(replacement);
            }, 20000);
            onView(withId(R.id.ide_search_query)).perform(replaceText("[")); closeSoftKeyboard();
            await(scenario, a -> ((TextView) a.findViewById(R.id.ide_search_count)).getText().toString()
                .startsWith(a.getString(R.string.ide_search_invalid_regex, "")) && !a.findViewById(R.id.ide_search_replace_all).isEnabled(), 20000);
            scenario.onActivity(a -> assertEquals(draft, editor(a.findViewById(android.R.id.content)).getText().toString()));
            onView(withId(R.id.ide_search_query)).perform(replaceText("^|$")); closeSoftKeyboard();
            await(scenario, a -> ((TextView) a.findViewById(R.id.ide_search_count)).getText().toString().equals("0 / 0"), 20000);
            onView(withId(R.id.ide_search_query)).perform(replaceText(pattern)); closeSoftKeyboard();
            await(scenario, a -> a.findViewById(R.id.ide_search_replace_all).isEnabled(), 20000);
            onView(withId(R.id.ide_search_replace_all)).perform(click());
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals("$1\\😀\nFOO3\nfood\n😀foo4"), 20000);
            onView(withId(R.id.ide_search_close)).perform(click()); menu(scenario, R.string.ide_undo);
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft), 20000);
            assertEquals(disk, new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8));
        } finally { IdePreference.setEnabled(context, enabled); workspace.deleteProject(project); }
    }
    @Test(timeout = 180000) public void searchReplacesUnsavedDraftAndSurvivesRecreationWithUndo() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project = workspace.project("ui-search-" + UUID.randomUUID()); assertTrue(project.mkdir());
        File source = new File(project, "text.txt"), other = new File(project, "Other.txt");
        File third = new File(project, "Third.txt");
        String disk = "disk contents\n", draft = "foo Food FOO\n😀foo", replacement = "$1\\😀";
        String expected = "$1\\😀 $1\\😀d $1\\😀\n😀$1\\😀";
        workspace.write(source, disk); workspace.write(other, "other contents\n");
        workspace.write(third, "needleThird\n");
        try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
            await(scenario, a -> {
                java.util.ArrayList<View> loading = new java.util.ArrayList<>();
                a.findViewById(android.R.id.content).findViewsWithText(loading,
                    a.getString(R.string.ide_loading_projects), View.FIND_VIEWS_WITH_TEXT);
                return loading.isEmpty() && clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_open_project));
            }, 20000);
            onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
            await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), source.getName()), 20000);
            await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null
                && editor(a.findViewById(android.R.id.content)).isEditable(), 20000);
            scenario.onActivity(a -> { IdeCodeEditor e = editor(a.findViewById(android.R.id.content)); e.getText().replace(0, e.length(), draft); });
            menu(scenario, R.string.ide_find_replace);
            onView(withId(R.id.ide_search_query)).perform(replaceText("foo"));
            onView(withId(R.id.ide_search_replacement)).perform(replaceText(replacement));
            closeSoftKeyboard();
            await(scenario, a -> ((TextView) a.findViewById(R.id.ide_search_count)).getText().toString().equals("0 / 4"), 20000);
            onView(withId(R.id.ide_search_replace_all)).perform(click());
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(expected), 20000);
            scenario.recreate();
            await(scenario, a -> {
                EditText query = a.findViewById(R.id.ide_search_query);
                return query != null && query.isShown() && query.getText().toString().equals("foo")
                    && ((EditText) a.findViewById(R.id.ide_search_replacement)).getText().toString().equals(replacement);
            }, 20000);
            closeSoftKeyboard();
            onView(withId(R.id.ide_search_close)).perform(click());
            menu(scenario, R.string.ide_undo);
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft), 20000);
            await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), other.getName()), 20000);
            await(scenario, a -> {
                EditText query = a.findViewById(R.id.ide_search_query);
                return query != null && !query.isShown() && query.getText().toString().isEmpty();
            }, 20000);
            await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), source.getName()), 20000);
            menu(scenario, R.string.ide_find_replace);
            await(scenario, a -> ((EditText) a.findViewById(R.id.ide_search_query)).getText().toString().equals("foo"), 20000);
            scenario.onActivity(a -> assertEquals(draft, editor(a.findViewById(android.R.id.content)).getText().toString()));
            menu(scenario, R.string.ide_project_search);
            onView(withId(R.id.ide_project_search_query)).perform(replaceText("foo"));
            closeSoftKeyboard();
            awaitProjectSearchRows(4);
            scenario.onActivity(a -> a.getOnBackPressedDispatcher().onBackPressed());
            menu(scenario, R.string.ide_project_search);
            onView(withId(R.id.ide_project_search_query)).perform(replaceText("other contents"));
            closeSoftKeyboard();
            awaitProjectSearchRows(1);
            onData(hasToString(containsString("Other.txt:1:1"))).inAdapterView(withId(R.id.ide_project_search_results)).perform(click());
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals("other contents\n"), 20000);
            menu(scenario, R.string.ide_navigation_back);
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft), 20000);
            menu(scenario, R.string.ide_project_search);
            onView(withId(R.id.ide_project_search_query)).perform(replaceText("needleThird"));
            closeSoftKeyboard();
            awaitProjectSearchRows(1);
            workspace.write(third, "changed after search\n");
            onData(hasToString(containsString("Third.txt:1:1"))).inAdapterView(withId(R.id.ide_project_search_results)).perform(click());
            // Opening another menu requires the asynchronous open/guard to have completed.
            menu(scenario, R.string.ide_find_replace);
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft), 20000);
            assertEquals(disk, new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8));
            assertEquals("other contents\n", new String(Files.readAllBytes(other.toPath()), StandardCharsets.UTF_8));
        } finally { IdePreference.setEnabled(context, enabled); workspace.deleteProject(project); }
    }
    private static void awaitProjectSearchRows(int expected) {
        long deadline = SystemClock.uptimeMillis() + 20000;
        while (SystemClock.uptimeMillis() < deadline) {
            java.util.concurrent.atomic.AtomicInteger count = new java.util.concurrent.atomic.AtomicInteger(-1);
            onView(withId(R.id.ide_project_search_results)).check((view, error) -> {
                if (error != null) throw error;
                count.set(((ListView) view).getAdapter().getCount());
            });
            if (count.get() == expected) return;
            SystemClock.sleep(100);
        }
        fail("Project search did not return " + expected + " matches");
    }
    private static void menu(ActivityScenario<IdeActivity> scenario, int label) {
        closeSoftKeyboard();
        if (label == R.string.ide_project_search) {
            onView(withContentDescription(R.string.ide_project_search)).perform(click());
            return;
        }
        AtomicReference<String> title = new AtomicReference<>();
        scenario.onActivity(a -> {
            title.set(a.getString(label));
            assertTrue(clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_editor_actions)));
        });
        onData(new TypeSafeMatcher<Object>() {
            @Override public boolean matchesSafely(Object value) {
                return value instanceof MenuItem && title.get().contentEquals(((MenuItem) value).getTitle());
            }
            @Override public void describeTo(Description description) { description.appendText(title.get()); }
        }).inRoot(isPlatformPopup()).onChildView(withText(title.get())).perform(click());
    }
    private interface Condition { boolean matches(IdeActivity activity); }
    private static void await(ActivityScenario<IdeActivity> scenario, Condition condition, long timeout) {
        long deadline = SystemClock.uptimeMillis() + timeout;
        while (SystemClock.uptimeMillis() < deadline) {
            AtomicBoolean result = new AtomicBoolean(); scenario.onActivity(a -> result.set(condition.matches(a)));
            if (result.get()) return;
            SystemClock.sleep(150);
        }
        fail("IDE did not reach the expected UI state");
    }
    private static boolean clickLabel(View view, String label) {
        if (view instanceof TextView && (label.contentEquals(((TextView) view).getText()) ||
            (view.getContentDescription() != null && label.contentEquals(view.getContentDescription())))) {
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
    private static IdeCodeEditor editor(View view) {
        if (view instanceof IdeCodeEditor) return (IdeCodeEditor) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) { IdeCodeEditor found = editor(group.getChildAt(i)); if (found != null) return found; }
        }
        return null;
    }
}
