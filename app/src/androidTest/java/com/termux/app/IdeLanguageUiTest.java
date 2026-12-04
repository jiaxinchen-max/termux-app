package com.termux.app;

import android.content.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.ide.IdeCodeEditor;
import com.termux.ui.ide.IdeWorkspace;
import com.termux.ui.ide.IdeTemplate;
import com.termux.ui.ide.IdeBuildService;
import com.termux.ui.ide.IdeJobStore;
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
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static org.hamcrest.Matchers.equalTo;

/** Real com.termux sandbox, real downloaded native services, actual editor/menu/rotation/undo. */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 26)
public class IdeLanguageUiTest {
    @SdkSuppress(minSdkVersion = 29)
    @Test(timeout = 900000) public void xmlCompletionUsesRealSynchronizedSdkAndRetainsUndoAfterRecreation() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project;
        try (InputStream wrapper = context.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");
             InputStream license = context.getAssets().open("ide/GRADLE-LICENSE.txt")) {
            project = IdeTemplate.create(workspace, "ui-xml-" + UUID.randomUUID(), "test.xml.complete", wrapper, license);
        }
        IdeJobStore jobs = new IdeJobStore(context);
        try {
            String before = jobs.read().getProperty("id");
            IdeBuildService.start(context, "sync", project.getName());
            long deadline = SystemClock.uptimeMillis() + 600000;
            boolean synced = false;
            while (SystemClock.uptimeMillis() < deadline) {
                java.util.Properties job = jobs.read();
                if (job.getProperty("id") != null && !job.getProperty("id").equals(before) && !IdeJobStore.active(job)) {
                    assertEquals(job + "\n" + jobs.log(job), "succeeded", job.getProperty("state")); synced = true; break;
                }
                SystemClock.sleep(200);
            }
            assertTrue("Gradle synchronization timed out", synced);
            File source = new File(project, "app/src/main/AndroidManifest.xml");
            String disk = new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8);
            String draft = "<!-- 😀 --><manifest xmlns:a=\"http://schemas.android.com/apk/res/android\"><application><activity a:exported=\"tr\"/></application></manifest>";
            String completed = draft.replace("\"tr\"", "\"true\"");
            try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
                await(scenario, a -> {
                    java.util.ArrayList<View> loading = new java.util.ArrayList<>();
                    a.findViewById(android.R.id.content).findViewsWithText(loading, a.getString(R.string.ide_loading_projects), View.FIND_VIEWS_WITH_TEXT);
                    return loading.isEmpty() && clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_open_project));
                }, 20000);
                onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                for (String entry : new String[] {"app", "src", "main", "AndroidManifest.xml"})
                    await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), entry), 20000);
                await(scenario, a -> { IdeCodeEditor e = editor(a.findViewById(android.R.id.content)); return e != null && e.isEditable(); }, 20000);
                scenario.onActivity(a -> {
                    IdeCodeEditor e = editor(a.findViewById(android.R.id.content));
                    e.getText().replace(0, e.length(), draft); e.setSelection(draft.indexOf("tr\"") + 2);
                });
                menu(scenario, R.string.ide_xml_complete);
                // Select the visible ListView row through its real item listener. This avoids
                // a second accessibility connection and Espresso's animation idle wait.
                await(scenario, a -> {
                    for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews())
                        if (clickDialogItem(window, "true\na:exported")) return true;
                    return false;
                }, 180000);
                await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(completed), 20000);
                scenario.recreate();
                await(scenario, a -> { IdeCodeEditor e = editor(a.findViewById(android.R.id.content)); return e != null && e.isEditable() && e.getText().toString().equals(completed); }, 20000);
                menu(scenario, R.string.ide_undo);
                await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft), 20000);
                assertEquals(disk, new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8));
            }
        } finally {
            if (IdeJobStore.active(jobs.read())) IdeBuildService.start(context, "cancel", null);
            IdePreference.setEnabled(context, enabled);
            if (!IdeJobStore.active(jobs.read())) workspace.deleteProject(project);
        }
    }
    @Test(timeout = 240000) public void xmlDraftFormatsRetainsMixedContentAndUndoesAfterRecreation() throws Exception {
        exercise("strings.xml", "<resources/>\n", "<resources><string name=\"hello\"> Hello <b>😀</b>  &amp; </string></resources>",
            R.string.ide_xml_format, text -> text.contains("\n    <string") && text.contains("> Hello <b>😀</b>  &amp; </string>"));
    }
    @Test(timeout = 240000) public void javaDraftFormatsUsingNativeComponentAndUndoesAfterRecreation() throws Exception {
        exercise("Demo.java", "class Demo {}\n", "class Demo{String value=\"😀\";int value(){return 3;}}",
            R.string.ide_java_format, text -> (text.contains("\n  String value = \"😀\";") || text.contains("\n    String value = \"😀\";")) && text.contains("return 3;"));
    }
    private static boolean clickDialogItem(View view, String label) {
        if (view instanceof android.widget.ListView) {
            android.widget.ListView list = (android.widget.ListView) view;
            for (int i = 0; i < list.getAdapter().getCount(); i++) {
                if (!label.equals(String.valueOf(list.getAdapter().getItem(i)))) continue;
                View row = list.getChildAt(i - list.getFirstVisiblePosition());
                return row != null && row.isShown() && list.performItemClick(row, i, list.getAdapter().getItemId(i));
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) if (clickDialogItem(group.getChildAt(i), label)) return true;
        }
        return false;
    }
    private interface TextCheck { boolean matches(String text); }
    private void exercise(String filename, String disk, String draft, int action, TextCheck check) throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertTrue(context.getApplicationContext() instanceof TermuxApplication);
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project = workspace.project("ui-language-" + UUID.randomUUID()); assertTrue(project.mkdir());
        File source = new File(project, filename); workspace.write(source, disk);
        try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
            AtomicReference<String> open = new AtomicReference<>();
            scenario.onActivity(a -> open.set(a.getString(R.string.ide_open_project)));
            await(scenario, a -> {
                java.util.ArrayList<View> loading = new java.util.ArrayList<>();
                a.findViewById(android.R.id.content).findViewsWithText(loading, a.getString(R.string.ide_loading_projects), View.FIND_VIEWS_WITH_TEXT);
                return loading.isEmpty() && clickLabel(a.findViewById(android.R.id.content), open.get());
            }, 20000);
            onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
            await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), filename), 20000);
            await(scenario, a -> { IdeCodeEditor editor = editor(a.findViewById(android.R.id.content)); return editor != null && editor.isEditable(); }, 20000);
            scenario.onActivity(a -> {
                IdeCodeEditor editor = editor(a.findViewById(android.R.id.content));
                editor.getText().replace(0, editor.length(), draft);
            });
            menu(scenario, action);
            AtomicReference<String> formatted = new AtomicReference<>();
            await(scenario, a -> {
                IdeCodeEditor editor = editor(a.findViewById(android.R.id.content));
                if (editor == null || !check.matches(editor.getText().toString())) return false;
                formatted.set(editor.getText().toString()); return true;
            }, 180000);
            assertEquals(disk, new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8));
            scenario.recreate();
            await(scenario, a -> {
                IdeCodeEditor editor = editor(a.findViewById(android.R.id.content));
                return editor != null && editor.isEditable() && editor.getText().toString().equals(formatted.get());
            }, 20000);
            menu(scenario, R.string.ide_undo);
            await(scenario, a -> {
                IdeCodeEditor editor = editor(a.findViewById(android.R.id.content));
                return editor != null && editor.getText().toString().equals(draft);
            }, 20000);
            assertEquals(disk, new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8));
        } finally { IdePreference.setEnabled(context, enabled); workspace.deleteProject(project); }
    }
    private static void menu(ActivityScenario<IdeActivity> scenario, int label) {
        closeSoftKeyboard();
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
        }).inRoot(isPlatformPopup()).perform(new androidx.test.espresso.ViewAction() {
            @Override public org.hamcrest.Matcher<View> getConstraints() { return androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom(View.class); }
            @Override public String getDescription() { return "center the menu row before the normal visibility-checked click"; }
            @Override public void perform(androidx.test.espresso.UiController controller, View view) {
                android.view.ViewParent parent = view.getParent();
                while (parent instanceof View && !(parent instanceof android.widget.ListView)) parent = parent.getParent();
                assertTrue("Menu row must belong to a ListView", parent instanceof android.widget.ListView);
                android.widget.ListView list = (android.widget.ListView)parent;
                list.setSelectionFromTop(list.getPositionForView(view), Math.max(0, (list.getHeight() - view.getHeight()) / 2));
                controller.loopMainThreadForAtLeast(250);
            }
        }, click());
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
