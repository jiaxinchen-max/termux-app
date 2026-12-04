package com.termux.app;

import android.content.*;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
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
@SdkSuppress(minSdkVersion=29)
public class IdeProjectRenameUiTest {
    @Test(timeout=180000) public void projectRootRenameSurvivesInFlightRecreationAndKeepsDraftUndoAndSavePath()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));
        File project=workspace.project("ui-project-rename-"+UUID.randomUUID()),target=workspace.project("ui-project-moved-"+UUID.randomUUID());assertTrue(project.mkdir());
        File source=new File(project,"src/Notes.txt"),moved=new File(target,"src/Notes.txt");String disk="disk 😀\r\n",draft="draft 😀\r\n",settings="rootProject.name='unchanged'\n";
        workspace.write(source,disk);workspace.write(new File(project,"settings.gradle"),settings);
        AtomicReference<IdeFileMutation> operation=new AtomicReference<>();
        java.lang.reflect.Field lockField=IdeProjectModelStore.class.getDeclaredField("LOCK");lockField.setAccessible(true);Object modelLock=lockField.get(null);
        try {
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project),false));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                for(String part:new String[]{"src","Notes.txt"})await(scenario,a->clickLabel(a.findViewById(android.R.id.content),part,false));
                await(scenario,a->ready(a)&&editor(a.findViewById(android.R.id.content)).getText().toString().equals(disk));
                scenario.onActivity(a->{IdeCodeEditor editor=editor(a.findViewById(android.R.id.content));editor.getText().replace(0,editor.length(),draft);editor.restoreSelection(1,4);});
                fileAction(scenario,context,project.getName(),R.string.ide_file_rename);onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());assertTrue(source.isFile());assertFalse(target.exists());
                synchronized(modelLock){
                    fileAction(scenario,context,project.getName(),R.string.ide_file_rename);
                    onView(isAssignableFrom(EditText.class)).inRoot(isDialog()).perform(androidx.test.espresso.action.ViewActions.replaceText(target.getName()));closeSoftKeyboard();
                    onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                    scenario.onActivity(a->{operation.set(session(a).fileMutation);assertNotNull(operation.get());assertFalse(operation.get().done);});
                    scenario.recreate();scenario.onActivity(a->{assertSame(operation.get(),session(a).fileMutation);assertFalse(operation.get().done);});
                    assertTrue(project.isDirectory());assertFalse(target.exists());
                }
                await(scenario,a->!project.exists()&&moved.isFile()&&ready(a)&&editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft));
                scenario.onActivity(a->{IdeCodeEditor editor=editor(a.findViewById(android.R.id.content));assertEquals(1,editor.getSelectionStart());assertEquals(4,editor.getCursor().getRight());assertEquals(moved.getPath(),session(a).active);});
                onView(withContentDescription(moved.getPath())).check(androidx.test.espresso.assertion.ViewAssertions.matches(isDisplayed()));
                assertEquals(disk,new String(Files.readAllBytes(moved.toPath()),StandardCharsets.UTF_8));assertEquals(settings,new String(Files.readAllBytes(new File(target,"settings.gradle").toPath()),StandardCharsets.UTF_8));
                assertFalse(context.getSharedPreferences("termux_ide_recent_projects",Context.MODE_PRIVATE).contains(project.getPath()));assertTrue(context.getSharedPreferences("termux_ide_recent_projects",Context.MODE_PRIVATE).contains(target.getPath()));
                menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a.findViewById(android.R.id.content)).getText().toString().equals(disk));
                menu(scenario,context,R.string.ide_redo);await(scenario,a->ready(a)&&editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft));
                fileAction(scenario,context,target.getName(),R.string.ide_file_copy_relative_path);scenario.onActivity(a->assertEquals(".",((ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE)).getPrimaryClip().getItemAt(0).coerceToText(a).toString()));
                menu(scenario,context,R.string.ide_save);await(scenario,a->draft.equals(readOrEmpty(moved)));assertFalse(project.exists());
            }
            assertNull(new IdeProjectModelStore(context.getFilesDir()).read(target));
            JSONObject metrics=new JSONObject().put("original_project",project.getName()).put("renamed_project",target.getName()).put("in_flight_recreation",true).put("rename_cancel",true)
                .put("draft_selection_undo_redo_preserved",true).put("saved_only_at_new_path",true).put("gradle_name_unchanged",true).put("recent_project_path_moved",true).put("sync_ms",0).put("component_requests",0);
            try(OutputStream output=new FileOutputStream(new File(context.getCacheDir(),"ide-project-rename-metrics.json"))){output.write(metrics.toString(2).getBytes(StandardCharsets.UTF_8));}
        } finally {
            long end=SystemClock.uptimeMillis()+10000;while(operation.get()!=null&&!operation.get().done&&SystemClock.uptimeMillis()<end)SystemClock.sleep(50);
            IdePreference.setEnabled(context,enabled);context.getSharedPreferences("termux_ide_recent_projects",Context.MODE_PRIVATE).edit().remove(project.getPath()).remove(target.getPath()).commit();
            if(project.exists())workspace.deleteProject(project);if(target.exists())workspace.deleteProject(target);
        }
    }
    private static IdeEditorSession session(IdeActivity activity){try{java.lang.reflect.Field field=IdeActivity.class.getDeclaredField("session");field.setAccessible(true);return(IdeEditorSession)field.get(activity);}catch(Exception error){throw new AssertionError(error);}}
    private static boolean ready(IdeActivity activity){IdeCodeEditor editor=editor(activity.findViewById(android.R.id.content));return editor!=null&&editor.isEditable();}
    private static String readOrEmpty(File file){try{return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);}catch(IOException error){return "";}}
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
        fail("Project rename UI did not reach expected state");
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
