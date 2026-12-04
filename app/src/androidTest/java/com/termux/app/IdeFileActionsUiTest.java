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
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 26)
public class IdeFileActionsUiTest {
    @Test(timeout = 180000) public void fileTreeCreatesActivityAndAndroidResourceInTheSelectedSourceSet() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context);
        IdePreference.setEnabled(context, true);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project = workspace.project("ui-create-files-" + UUID.randomUUID());
        File javaPackage = new File(project, "app/src/debug/java/demo");
        File res = new File(project, "app/src/debug/res");
        assertTrue(javaPackage.mkdirs());
        assertTrue(res.mkdir());
        SharedPreferences recent = context.getSharedPreferences("termux_ide_recent_projects", 0);
        assertTrue(recent.edit().putLong(project.getPath(), System.currentTimeMillis()).commit());
        try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
            await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), project.getName(), false));
            for (String path : new String[] {"app", "src", "debug", "java"})
                await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), path, false));
            fileAction(scenario, context, "demo", R.string.ide_new_entry);
            createType(context, R.string.ide_create_java_activity);
            onView(withText(R.string.ide_create_activity_layout)).inRoot(isDialog()).perform(click());
            confirmCreation("DemoActivity.java");
            File activity = new File(javaPackage, "DemoActivity.java");
            File layout = new File(res, "layout/activity_demo.xml");
            await(scenario, a -> activity.isFile() && layout.isFile()
                && editor(a.findViewById(android.R.id.content)) != null);
            String source = new String(Files.readAllBytes(activity.toPath()), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(source.startsWith("package demo;"));
            assertTrue(source.contains("class DemoActivity extends AppCompatActivity"));
            assertTemplate(context, layout, "layout");
            assertFalse(new File(project, "app/src/main").exists());

            fileAction(scenario, context, "res", R.string.ide_new_entry);
            createType(context, R.string.ide_create_menu);
            confirmCreation("actions");
            File menu = new File(res, "menu/actions.xml");
            await(scenario, a -> menu.isFile() && editor(a.findViewById(android.R.id.content)) != null
                && editor(a.findViewById(android.R.id.content)).getText().toString().contains("<menu"));
            assertTemplate(context, menu, "menu");

            fileAction(scenario, context, project.getName(), R.string.ide_new_entry);
            createType(context, R.string.ide_create_folder);
            confirmCreation("notes");
            File notes = new File(project, "notes");
            await(scenario, a -> notes.isDirectory());
            fileAction(scenario, context, notes.getName(), R.string.ide_new_entry);
            createType(context, R.string.ide_create_empty_file);
            confirmCreation("readme.txt");
            File readme = new File(notes, "readme.txt");
            await(scenario, a -> {
                IdeCodeEditor input = editor(a.findViewById(android.R.id.content));
                return readme.isFile() && input != null && input.getText().length() == 0;
            });
            onView(withContentDescription(readme.getAbsolutePath())).check(matches(isDisplayed()));
            assertEquals(0, readme.length());
        } finally {
            IdePreference.setEnabled(context, enabled);
            assertTrue(recent.edit().remove(project.getPath()).commit());
            workspace.deleteProject(project);
        }
    }

    private static void createType(Context context, int label) {
        onView(withContentDescription(R.string.ide_create_file_type)).inRoot(isDialog()).perform(click());
        onData(equalTo(context.getString(label))).inRoot(isPlatformPopup()).perform(click());
    }

    private static void confirmCreation(String name) {
        onView(isAssignableFrom(EditText.class)).inRoot(isDialog()).perform(replaceText(name),
            androidx.test.espresso.action.ViewActions.closeSoftKeyboard());
        onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
    }

    private static void assertTemplate(Context context, File output, String name) throws IOException {
        try (InputStream input = context.getAssets().open("templates/xml/" + name + ".xml");
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[1024];
            int read;
            while ((read = input.read(buffer)) != -1) bytes.write(buffer, 0, read);
            assertArrayEquals(bytes.toByteArray(), Files.readAllBytes(output.toPath()));
        }
    }

    @Test(timeout = 180000) public void folderRenameRetainsDraftAndUndoAcrossRecreationThenDeletionClosesOnlyItsTabs() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project = workspace.project("ui-files-" + UUID.randomUUID()); assertTrue(project.mkdir());
        File source = new File(project, "src/Demo.java"), keep = new File(project, "Keep.txt");
        String disk = "class Demo {}\n", draft = "class Demo { String value = \"😀\"; }\n";
        workspace.write(source, disk); workspace.write(keep, "keep\n");
        File renamed = new File(project, "renamed😀"), moved = new File(renamed, "Demo.java");
        try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
            await(scenario, a -> {
                java.util.ArrayList<View> loading = new java.util.ArrayList<>();
                a.findViewById(android.R.id.content).findViewsWithText(loading, a.getString(R.string.ide_loading_projects), View.FIND_VIEWS_WITH_TEXT);
                return loading.isEmpty() && clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_open_project), false);
            });
            onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
            await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), "src", false));
            await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), "Demo.java", false));
            await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null && editor(a.findViewById(android.R.id.content)).isEditable());
            scenario.onActivity(a -> { IdeCodeEditor e = editor(a.findViewById(android.R.id.content)); e.getText().replace(0, e.length(), draft); });
            fileAction(scenario, context, "src", R.string.ide_file_rename);
            onView(isAssignableFrom(EditText.class)).inRoot(isDialog()).perform(replaceText("renamed😀"), androidx.test.espresso.action.ViewActions.closeSoftKeyboard());
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            scenario.recreate();
            await(scenario, a -> moved.isFile() && editor(a.findViewById(android.R.id.content)) != null
                && editor(a.findViewById(android.R.id.content)).isEditable()
                && editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft));
            assertFalse(source.exists()); assertEquals(disk, new String(Files.readAllBytes(moved.toPath()), java.nio.charset.StandardCharsets.UTF_8));
            onView(withContentDescription(moved.getPath())).check(matches(isDisplayed()));
            onView(withContentDescription(source.getPath())).check(doesNotExist());
            menu(scenario, context, R.string.ide_undo);
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(disk));
            menu(scenario, context, R.string.ide_redo);
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft));
            fileAction(scenario, context, "Demo.java", R.string.ide_file_copy_relative_path);
            scenario.onActivity(a -> assertEquals("renamed😀/Demo.java", ((ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE))
                .getPrimaryClip().getItemAt(0).coerceToText(a).toString()));
            fileAction(scenario, context, "Demo.java", R.string.ide_file_copy_path);
            scenario.onActivity(a -> assertEquals(moved.getPath(), ((ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE))
                .getPrimaryClip().getItemAt(0).coerceToText(a).toString()));
            await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), "Keep.txt", false));
            await(scenario, a -> editor(a.findViewById(android.R.id.content)).getText().toString().equals("keep\n"));
            fileAction(scenario, context, renamed.getName(), R.string.ide_file_delete);
            onView(withText(context.getString(R.string.ide_file_delete_confirm, renamed.getPath(), 1))).inRoot(isDialog()).check(matches(isDisplayed()));
            onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click()); assertTrue(moved.isFile());
            fileAction(scenario, context, renamed.getName(), R.string.ide_file_delete);
            onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
            await(scenario, a -> !renamed.exists() && editor(a.findViewById(android.R.id.content)) != null
                && editor(a.findViewById(android.R.id.content)).isEditable()
                && editor(a.findViewById(android.R.id.content)).getText().toString().equals("keep\n"));
            assertEquals("keep\n", new String(Files.readAllBytes(keep.toPath()), java.nio.charset.StandardCharsets.UTF_8));
            onView(withContentDescription(moved.getPath())).check(doesNotExist());
            scenario.recreate();
            await(scenario, a -> editor(a.findViewById(android.R.id.content)) != null
                && editor(a.findViewById(android.R.id.content)).getText().toString().equals("keep\n"));
        } finally { IdePreference.setEnabled(context, enabled); workspace.deleteProject(project); }
    }
    private static void fileAction(ActivityScenario<IdeActivity> scenario, Context context, String entry, int action) {
        closeSoftKeyboard();
        scenario.onActivity(a -> {
            View tree = a.findViewById(R.id.ide_file_tree);
            if (tree != null && !tree.isShown()) assertTrue(clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_files), false));
        });
        await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), entry, true));
        choosePopup(context.getString(action));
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
        fail("File action UI did not reach expected state");
    }
    private static boolean clickLabel(View view, String label, boolean held) {
        if (view.isShown() && view instanceof TextView && (label.contentEquals(((TextView)view).getText()) || view.getContentDescription() != null && label.contentEquals(view.getContentDescription()))) {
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
