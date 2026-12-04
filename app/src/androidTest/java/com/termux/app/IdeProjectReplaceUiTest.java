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
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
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
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static org.hamcrest.Matchers.equalTo;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 26)
public class IdeProjectReplaceUiTest {
    @Test(timeout = 180000)
    public void undoLastBatchAfterRecreationPreservesDiskAndRedoForUnopenedDrafts() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context);
        IdePreference.setEnabled(context, true);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project = workspace.project("ui-batch-undo-" + UUID.randomUUID());
        assertTrue(project.mkdir());
        java.util.List<File> files = new java.util.ArrayList<>();
        for (int i = 0; i < 15; i++) {
            File file = new File(project, String.format(java.util.Locale.ROOT, "File%02d.txt", i));
            workspace.write(file, "needle " + i);
            files.add(file);
        }
        File first = files.get(0), unopened = files.get(14);
        try (ActivityScenario<IdeActivity> scenario = launch(context, project, first)) {
            preview(scenario, "needle", "draft", false);
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            await(scenario, activity -> !busy(activity) && textIs(activity, "draft 0"));
            save(scenario);
            scenario.recreate();
            await(scenario, activity -> textIs(activity, "draft 0"));
            menu(scenario, R.string.ide_project_replace_undo);
            await(scenario, activity -> textIs(activity, "needle 0"));
            for (int i = 0; i < files.size(); i++) assertEquals("draft " + i, text(files.get(i)));

            onView(withId(R.id.ide_project_replace_review)).perform(click());
            onData(equalTo(unopened.getName() + " •")).inRoot(isDialog()).perform(click());
            await(scenario, activity -> textIs(activity, "needle 14"));
            menu(scenario, R.string.ide_redo);
            await(scenario, activity -> textIs(activity, "draft 14"));
            menu(scenario, R.string.ide_undo);
            await(scenario, activity -> textIs(activity, "needle 14"));
            save(scenario);
            for (int i = 0; i < files.size(); i++) assertEquals("needle " + i, text(files.get(i)));
        } finally {
            IdePreference.setEnabled(context, enabled);
            assertTrue(context.getSharedPreferences("termux_ide_recent_projects", 0)
                .edit().remove(project.getPath()).commit());
            workspace.deleteProject(project);
        }
    }

    @Test(timeout = 180000)
    public void largerBatchReviewsUnopenedFilesAndRejectsAnExternalChangeBeforeSave() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context);
        IdePreference.setEnabled(context, true);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project = workspace.project("ui-bulk-replace-" + UUID.randomUUID());
        assertTrue(project.mkdir());
        java.util.List<File> files = new java.util.ArrayList<>();
        for (int i = 0; i < 16; i++) {
            File file = new File(project, String.format(java.util.Locale.ROOT, "File%02d.txt", i));
            workspace.write(file, "needle " + i);
            files.add(file);
        }
        File first = files.get(0), last = files.get(15);
        try (ActivityScenario<IdeActivity> scenario = launch(context, project, first)) {
            preview(scenario, "needle", "draft", false);
            onView(withId(R.id.ide_project_replace_files)).inRoot(isDialog()).check((view, error) -> {
                if (error != null) throw error;
                assertEquals(files.size(), ((ListView)view).getAdapter().getCount());
            });
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            await(scenario, activity -> !busy(activity) && textIs(activity, "draft 0"));
            for (int i = 0; i < files.size(); i++) assertEquals("needle " + i, text(files.get(i)));
            scenario.recreate();
            await(scenario, activity -> textIs(activity, "draft 0"));
            onView(withId(R.id.ide_project_replace_review)).perform(click());
            onData(equalTo(last.getName() + " •")).inRoot(isDialog()).perform(click());
            await(scenario, activity -> textIs(activity, "draft 15"));
            menu(scenario, R.string.ide_undo);
            await(scenario, activity -> textIs(activity, "needle 15"));
            assertEquals("needle 15", text(last));
            menu(scenario, R.string.ide_redo);
            await(scenario, activity -> textIs(activity, "draft 15"));

            workspace.write(last, "external change");
            save(scenario);
            assertEquals("needle 0", text(first));
            assertEquals("external change", text(last));
            await(scenario, activity -> textIs(activity, "draft 15"));
            workspace.write(last, "needle 15");
            save(scenario);
            for (int i = 0; i < files.size(); i++) assertEquals("draft " + i, text(files.get(i)));
        } finally {
            IdePreference.setEnabled(context, enabled);
            assertTrue(context.getSharedPreferences("termux_ide_recent_projects", 0).edit().remove(project.getPath()).commit());
            workspace.deleteProject(project);
        }
    }

    private static void save(ActivityScenario<IdeActivity> scenario) {
        menu(scenario, R.string.ide_save);
        await(scenario, activity -> !busy(activity));
    }

    @Test(timeout = 240000) public void previewCancelThenApplyRetainsPerFileUndoAndRecreationAndSaveWritesReviewedDrafts() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project = workspace.project("ui-project-replace-" + UUID.randomUUID()); assertTrue(project.mkdir());
        File a = new File(project, "A.txt"), b = new File(project, "B.txt");
        String disk = "needle disk", draft = "😀needle needle", other = "needle B";
        workspace.write(a, disk); workspace.write(b, other);
        try (ActivityScenario<IdeActivity> scenario = launch(context, project, a)) {
            scenario.onActivity(activity -> { IdeCodeEditor editor = editor(activity.findViewById(android.R.id.content)); editor.getText().replace(0, editor.length(), draft); });
            preview(scenario, "needle", "$1", false);
            onView(withId(R.id.ide_project_replace_files)).inRoot(isDialog()).check((view, error) -> {
                if (error != null) throw error; assertEquals(2, ((ListView) view).getAdapter().getCount());
            });
            onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
            assertEquals(disk, text(a)); assertEquals(other, text(b));
            scenario.onActivity(activity -> assertEquals(draft, editor(activity.findViewById(android.R.id.content)).getText().toString()));
            onView(withId(R.id.ide_project_replace_preview)).perform(click());
            awaitPreview();
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            await(scenario, activity -> !busy(activity) && textIs(activity, "😀$1 $1"));
            assertEquals(disk, text(a)); assertEquals(other, text(b));
            scenario.recreate(); await(scenario, activity -> textIs(activity, "😀$1 $1"));
            onView(withContentDescription(b.getPath())).perform(click()); await(scenario, activity -> textIs(activity, "$1 B"));
            menu(scenario, R.string.ide_undo); await(scenario, activity -> textIs(activity, other));
            onView(withContentDescription(a.getPath())).perform(click()); menu(scenario, R.string.ide_undo);
            await(scenario, activity -> textIs(activity, draft)); assertEquals(disk, text(a)); assertEquals(other, text(b));
            preview(scenario, "(?<word>needle)", "${word}!", true);
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            await(scenario, activity -> !busy(activity) && textIs(activity, "😀needle! needle!"));
            assertEquals(disk, text(a)); assertEquals(other, text(b));
            menu(scenario, R.string.ide_save);
            await(scenario, activity -> !busy(activity));
            assertEquals("😀needle! needle!", text(a)); assertEquals("needle! B", text(b));
        } finally { IdePreference.setEnabled(context, enabled); workspace.deleteProject(project); }
    }
    @Test(timeout = 180000) public void diskConflictAndRecreationWhileConfirmingCannotApplyAnyDraft() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project = workspace.project("ui-project-conflict-" + UUID.randomUUID()); assertTrue(project.mkdir());
        File a = new File(project, "A.txt"), b = new File(project, "B.txt"); workspace.write(a, "needle"); workspace.write(b, "needle");
        try (ActivityScenario<IdeActivity> scenario = launch(context, project, a)) {
            preview(scenario, "needle", "X", false); workspace.write(b, "external edit");
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            await(scenario, activity -> !busy(activity) && textIs(activity, "needle"));
            onView(withContentDescription(b.getPath())).check(doesNotExist());
            assertEquals("needle", text(a)); assertEquals("external edit", text(b));
            workspace.write(b, "needle"); preview(scenario, "needle", "X", false);
            scenario.recreate(); await(scenario, activity -> textIs(activity, "needle"));
            onView(withId(R.id.ide_project_replace_files)).check(doesNotExist());
            onView(withContentDescription(b.getPath())).check(doesNotExist());
            assertEquals("needle", text(a)); assertEquals("needle", text(b));
        } finally { IdePreference.setEnabled(context, enabled); workspace.deleteProject(project); }
    }
    private static String text(File file) throws IOException { return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8); }
    private static ActivityScenario<IdeActivity> launch(Context context, File project, File source) {
        ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class));
        await(scenario, activity -> {
            java.util.ArrayList<View> loading = new java.util.ArrayList<>();
            activity.findViewById(android.R.id.content).findViewsWithText(loading, activity.getString(R.string.ide_loading_projects), View.FIND_VIEWS_WITH_TEXT);
            return loading.isEmpty() && clickLabel(activity.findViewById(android.R.id.content), activity.getString(R.string.ide_open_project));
        });
        onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
        await(scenario, activity -> clickLabel(activity.findViewById(android.R.id.content), source.getName()));
        await(scenario, activity -> textIs(activity, read(source))); return scenario;
    }
    private static String read(File file) { try { return text(file); } catch (IOException error) { throw new AssertionError(error); } }
    private static void preview(ActivityScenario<IdeActivity> scenario, String query, String replacement, boolean groups) {
        menu(scenario, R.string.ide_project_search);
        if (groups) {
            onView(withId(R.id.ide_project_search_regex)).perform(click());
            onView(withId(R.id.ide_project_replace_groups)).perform(click());
        }
        onView(withId(R.id.ide_project_search_query)).perform(replaceText(query));
        onView(withId(R.id.ide_project_replace_text)).perform(replaceText(replacement)); closeSoftKeyboard();
        long deadline = SystemClock.uptimeMillis() + 20000; AtomicBoolean enabled = new AtomicBoolean();
        while (SystemClock.uptimeMillis() < deadline) {
            onView(withId(R.id.ide_project_replace_preview)).check((view, error) -> {
                if (error != null) throw error; enabled.set(view.isEnabled());
            });
            if (enabled.get()) break; SystemClock.sleep(100);
        }
        assertTrue("Project replacement preview must become available", enabled.get());
        onView(withId(R.id.ide_project_replace_preview)).perform(click());
        awaitPreview();
    }
    private static void awaitPreview() {
        // Wait for the asynchronous preview worker to publish the confirmation window.
        long end = SystemClock.uptimeMillis() + 20000;
        while (SystemClock.uptimeMillis() < end) {
            try { onView(withId(R.id.ide_project_replace_files)).inRoot(isDialog()).check((view, error) -> { if (error != null) throw error; }); return; }
            catch (androidx.test.espresso.NoMatchingViewException absent) { SystemClock.sleep(100); }
        }
        fail("Project replacement confirmation did not appear");
    }
    private static boolean busy(IdeActivity activity) {
        // Wait for the Activity IO callback before checking that a rejected batch changed nothing.
        try { java.lang.reflect.Field field = IdeActivity.class.getDeclaredField("busy"); field.setAccessible(true); return field.getBoolean(activity); }
        catch (ReflectiveOperationException error) { throw new AssertionError(error); }
    }
    private interface Condition { boolean matches(IdeActivity activity); }
    private static void await(ActivityScenario<IdeActivity> scenario, Condition condition) {
        long end = SystemClock.uptimeMillis() + 20000;
        while (SystemClock.uptimeMillis() < end) {
            AtomicBoolean result = new AtomicBoolean(); scenario.onActivity(activity -> result.set(condition.matches(activity)));
            if (result.get()) return; SystemClock.sleep(100);
        }
        fail("Project replacement UI did not reach expected state");
    }
    private static void menu(ActivityScenario<IdeActivity> scenario, int label) {
        closeSoftKeyboard(); Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        if (label == R.string.ide_project_search) {
            await(scenario, activity -> !busy(activity) && clickLabel(activity.findViewById(android.R.id.content), context.getString(label)));
            return;
        }
        int anchor = label == R.string.ide_project_replace_undo ? R.string.ide_more : R.string.ide_editor_actions;
        await(scenario, activity -> !busy(activity) && clickLabel(activity.findViewById(android.R.id.content), activity.getString(anchor)));
        String title = context.getString(label);
        onData(new TypeSafeMatcher<Object>() {
            @Override public boolean matchesSafely(Object value) { return value instanceof MenuItem && title.contentEquals(((MenuItem) value).getTitle()); }
            @Override public void describeTo(Description description) { description.appendText(title); }
        }).inRoot(isPlatformPopup()).onChildView(withText(title)).perform(click());
    }
    private static boolean textIs(IdeActivity activity, String text) {
        IdeCodeEditor editor = editor(activity.findViewById(android.R.id.content));
        return editor != null && editor.isEditable() && editor.getText().toString().equals(text);
    }
    private static IdeCodeEditor editor(View view) {
        if (view instanceof IdeCodeEditor) return (IdeCodeEditor) view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            IdeCodeEditor found = editor(((ViewGroup) view).getChildAt(i)); if (found != null) return found;
        }
        return null;
    }
    private static boolean clickLabel(View view, String label) {
        if (view.isShown() && view instanceof TextView && (label.contentEquals(((TextView) view).getText())
            || view.getContentDescription() != null && label.contentEquals(view.getContentDescription()))) {
            View target = view; while (!target.isClickable() && target.getParent() instanceof View) target = (View) target.getParent();
            return target.performClick();
        }
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++)
            if (clickLabel(((ViewGroup) view).getChildAt(i), label)) return true;
        return false;
    }
}
