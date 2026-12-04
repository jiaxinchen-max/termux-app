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
import static androidx.test.espresso.assertion.ViewAssertions.*;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 26)
public class IdeCloseFilesUiTest {
    @Test(timeout = 180000) public void closeOthersSavesOnlyTargetsAndAllCanCancelOrDiscardAcrossRecreation() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project = workspace.project("ui-close-" + UUID.randomUUID()); assertTrue(project.mkdir());
        File first = new File(project, "First.txt"), keep = new File(project, "Keep.txt"), last = new File(project, "Last.txt");
        workspace.write(first, "first disk\n"); workspace.write(keep, "keep disk\n"); workspace.write(last, "last disk\n");
        try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
            openProject(scenario, project);
            open(scenario, first, "first disk\n"); edit(scenario, "first draft😀\n");
            open(scenario, keep, "keep disk\n"); edit(scenario, "keep draft😀\n");
            open(scenario, last, "last disk\n"); edit(scenario, "last draft😀\n");
            await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), keep.getPath(), true));
            choosePopup(context.getString(R.string.ide_close_other_files));
            String prompt = context.getString(R.string.ide_close_unsaved, 2, first.getPath() + "\n" + last.getPath());
            onView(withText(prompt)).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
            assertTabs(first, keep, last); assertEquals("first disk\n", read(first));
            menu(scenario, context, R.string.ide_close_other_files);
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null
                && editor(a.findViewById(android.R.id.content)).getText().toString().equals("keep draft😀\n")
                && "first draft😀\n".equals(readUnchecked(first)) && "last draft😀\n".equals(readUnchecked(last)));
            onView(withContentDescription(first.getPath())).check(doesNotExist());
            onView(withContentDescription(last.getPath())).check(doesNotExist());
            assertTabs(keep); assertEquals("keep disk\n", read(keep));
            menu(scenario, context, R.string.ide_undo);
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals("keep disk\n"));
            menu(scenario, context, R.string.ide_redo);
            scenario.recreate();
            await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null
                && editor(a.findViewById(android.R.id.content)).getText().toString().equals("keep draft😀\n"));
            menu(scenario, context, R.string.ide_close_all_files);
            scenario.recreate(); // Unconfirmed close must never apply on the new Activity.
            await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null
                && editor(a.findViewById(android.R.id.content)).getText().toString().equals("keep draft😀\n"));
            assertTabs(keep);
            menu(scenario, context, R.string.ide_close_all_files);
            onView(withId(android.R.id.button3)).inRoot(isDialog()).perform(click());
            await(scenario, a -> editor(a.findViewById(android.R.id.content)) == null);
            onView(withContentDescription(keep.getPath())).check(doesNotExist()); assertEquals("keep disk\n", read(keep));
            scenario.recreate();
            await(scenario, a -> editor(a.findViewById(android.R.id.content)) == null
                && clickLabel(a.findViewById(android.R.id.content), "First.txt", false));
            await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null
                && editor(a.findViewById(android.R.id.content)).getText().toString().equals("first draft😀\n"));
            menu(scenario, context, R.string.ide_close_all_files); // Clean close needs no dialog.
            await(scenario, a -> editor(a.findViewById(android.R.id.content)) == null);
        } finally { IdePreference.setEnabled(context, enabled); workspace.deleteProject(project); }
    }

    @Test(timeout = 180000) public void failedSaveKeepsEveryTabAndDraftUntilExplicitDiscard() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project = workspace.project("ui-close-error-" + UUID.randomUUID()); assertTrue(project.mkdir());
        File first = new File(project, "First.txt"), folder = new File(project, "folder"), blocked = new File(folder, "Blocked.txt");
        workspace.write(first, "first\n"); workspace.write(blocked, "blocked\n");
        try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
            openProject(scenario, project);
            open(scenario, first, "first\n"); edit(scenario, "first changed\n");
            await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), "folder", false));
            open(scenario, blocked, "blocked\n"); edit(scenario, "blocked changed\n");
            assertTrue(blocked.delete()); assertTrue(folder.delete()); workspace.write(folder, "blocked parent\n");
            menu(scenario, context, R.string.ide_close_all_files);
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            // The menu only opens when background save has finished, including its failure path.
            menu(scenario, context, R.string.ide_close_all_files);
            onView(withText(context.getString(R.string.ide_close_unsaved, 2, first.getPath() + "\n" + blocked.getPath())))
                .inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
            assertTabs(first, blocked); assertEquals("first changed\n", read(first)); assertEquals("blocked parent\n", read(folder));
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals("blocked changed\n"));
            assertTrue(folder.delete()); workspace.write(blocked, "blocked\n");
            menu(scenario, context, R.string.ide_close_all_files);
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            await(scenario, a -> editor(a.findViewById(android.R.id.content)) == null);
            assertEquals("first changed\n", read(first)); assertEquals("blocked changed\n", read(blocked));
        } finally { IdePreference.setEnabled(context, enabled); workspace.deleteProject(project); }
    }
    private static String read(File file) throws IOException { return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8); }
    private static String readUnchecked(File file) { try { return read(file); } catch (IOException e) { return null; } }
    private static void assertTabs(File... files) { for (File file : files) onView(withContentDescription(file.getPath())).check(matches(isDisplayed())); }
    private static void edit(ActivityScenario<IdeActivity> scenario, String text) {
        scenario.onActivity(a -> { IdeCodeEditor e = editor(a.findViewById(android.R.id.content)); e.getText().replace(0, e.length(), text); });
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
