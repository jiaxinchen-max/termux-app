package com.termux.ui.ide;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.view.View;

import androidx.test.core.app.ActivityScenario;
import androidx.test.espresso.ViewInteraction;
import androidx.test.espresso.action.GeneralClickAction;
import androidx.test.espresso.action.Press;
import androidx.test.espresso.action.Tap;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;

import com.termux.ui.R;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.platform.IdePreference;

import io.github.rosemoe.sora.text.CharPosition;
import io.github.rosemoe.sora.widget.component.EditorTextActionWindow;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Properties;
import java.util.UUID;

import org.junit.Test;
import org.junit.runner.RunWith;

import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.anything;
import static org.hamcrest.Matchers.allOf;
import static org.junit.Assert.*;
import static com.termux.ui.ide.IdeOriginalModelUiTest.await;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 29)
public class IdeSelectionActionsUiTest {
    @Test(timeout = 130000) public void selectionOpensLargeSdkClassAndMethodAsReadonlySource() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String projectName = InstrumentationRegistry.getArguments().getString("selectionActionsProject", "verfication");
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project = workspace.project(projectName);
        IdeToolchain tools = new IdeToolchain(context);
        new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project, tools.identity());
        File sdkSource = new File(tools.sdk, "sources/android-34/android/app/Activity.java");
        String sdkText = new String(Files.readAllBytes(sdkSource.toPath()), StandardCharsets.UTF_8);
        assertTrue(sdkText.length() > IdeEditorBuffer.MAX_LENGTH);
        int classStart = sdkText.indexOf("@UiContext\npublic class Activity");
        int className = sdkText.indexOf("public class Activity extends ContextThemeWrapper");
        int methodStart = sdkText.indexOf("public void finish() {");
        assertTrue(classStart >= 0 && className > classStart && methodStart > className);

        String name = "SdkNavigation" + UUID.randomUUID().toString().replace("-", "");
        File file = new File(project, "app/src/main/java/" + name + ".java");
        String code = "class " + name + " {\n    void close(android.app.Activity activity) {\n"
            + "        activity.finish();\n    }\n}\n";
        SharedPreferences preferences = context.getSharedPreferences("local_games_settings", Context.MODE_PRIVATE);
        boolean hadIde = preferences.contains("ide_enabled"), ideEnabled = IdePreference.isEnabled(context);
        IdeProjectStartup startup = IdeProjectStartup.load(context);
        try {
            workspace.write(file, code);
            IdePreference.setEnabled(context, true);
            IdeProjectStartup.save(context, false, startup.confirm);
            try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
                IdeOriginalModelUiTest.openProject(scenario, project);
                for (String part : new String[]{"app", "src", "main", "java"})
                    await(scenario, activity -> IdeOriginalModelUiTest.clickLabel(activity.findViewById(android.R.id.content), part, false));
                IdeOriginalModelUiTest.open(scenario, file, code);
                selectWord(scenario, code.indexOf("Activity"));
                selectionButton(R.id.ide_selection_definition).perform(click());
                await(scenario, activity -> sdkEditorAt(activity, sdkText, classStart, className));
                IdeOriginalModelUiTest.menu(scenario, context, R.string.ide_navigation_back);
                await(scenario, activity -> editor(activity) != null && code.contentEquals(editor(activity).getText()));
                selectWord(scenario, code.indexOf("finish"));
                selectionButton(R.id.ide_selection_definition).perform(click());
                await(scenario, activity -> sdkEditorAt(activity, sdkText, methodStart, methodStart));
                scenario.recreate();
                await(scenario, activity -> sdkEditorAt(activity, sdkText, methodStart, methodStart));
            }
            assertEquals(code, new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
        } finally {
            if (hadIde) IdePreference.setEnabled(context, ideEnabled);
            else preferences.edit().remove("ide_enabled").apply();
            IdeProjectStartup.save(context, startup.autoOpen, startup.confirm);
            Files.deleteIfExists(file.toPath());
        }
    }

    @Test(timeout = 130000) public void selectionOffersDirectNavigationAndJavaGeneration() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String projectName = InstrumentationRegistry.getArguments().getString("selectionActionsProject", "verfication");
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project = workspace.project(projectName);
        File source = new File(project, "app/src/main/java");
        String name = "SelectionActions" + UUID.randomUUID().toString().replace("-", "");
        File java = new File(source, name + ".java"), c = new File(source, name + ".c");
        String javaText = "class " + name + " {\n    private int counter;\n"
            + "    int compute() { return counter; }\n    int run() { return compute(); }\n}\n";
        String cText = "static int compute(void) { return 1; }\nint run(void) { return compute(); }\n";
        SharedPreferences preferences = context.getSharedPreferences("local_games_settings", Context.MODE_PRIVATE);
        boolean hadIde = preferences.contains("ide_enabled"), ideEnabled = IdePreference.isEnabled(context);
        IdeProjectStartup startup = IdeProjectStartup.load(context);
        IdeJobStore jobs = new IdeJobStore(context);
        Properties priorJob = jobs.read();
        assertFalse(IdeJobStore.active(priorJob));
        new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project, new IdeToolchain(context).identity());
        try {
            workspace.write(java, javaText);
            workspace.write(c, cText);
            IdePreference.setEnabled(context, true);
            IdeProjectStartup.save(context, false, startup.confirm);
            try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
                IdeOriginalModelUiTest.openProject(scenario, project);
                for (String part : new String[]{"app", "src", "main", "java"})
                    await(scenario, activity -> IdeOriginalModelUiTest.clickLabel(activity.findViewById(android.R.id.content), part, false));
                IdeOriginalModelUiTest.open(scenario, java, javaText);
                selectWord(scenario, javaText.lastIndexOf("compute"));
                selectionButton(R.id.ide_selection_references).check(matches(isDisplayed()));
                selectionButton(io.github.rosemoe.sora.R.id.panel_btn_copy).check(matches(isDisplayed()));
                selectionButton(R.id.ide_selection_definition).perform(click());
                await(scenario, activity -> at(activity, javaText.indexOf("int compute")));

                selectWord(scenario, javaText.lastIndexOf("counter"));
                selectionButton(R.id.ide_selection_definition).perform(click());
                await(scenario, activity -> at(activity, javaText.indexOf("private int counter")));

                selectWord(scenario, javaText.indexOf("counter"));
                selectionButton(R.id.ide_selection_generate).perform(click());
                onView(withText(R.string.ide_java_generate_accessors)).inRoot(isPlatformPopup()).perform(click());
                await(scenario, activity -> windowHasText(activity.getString(R.string.ide_java_select_accessor_fields)));
                onData(anything()).inRoot(isDialog()).atPosition(0).perform(click());
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                await(scenario, activity -> windowHasView(R.id.ide_import_action_after));
                onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                await(scenario, activity -> editor(activity).getText().toString().contains("int getCounter()"));
                scenario.onActivity(activity -> editor(activity).undo());
                await(scenario, activity -> javaText.contentEquals(editor(activity).getText()));

                IdeOriginalModelUiTest.open(scenario, c, cText);
                selectWord(scenario, cText.lastIndexOf("compute"));
                scenario.onActivity(activity -> {
                    EditorTextActionWindow menu = editor(activity).getComponent(EditorTextActionWindow.class);
                    assertFalse(menu.getView().findViewById(R.id.ide_selection_generate).isShown());
                    assertEquals(activity.getString(R.string.ide_native_definition),
                        menu.getView().findViewById(R.id.ide_selection_definition).getContentDescription());
                });
                selectionButton(R.id.ide_selection_definition).perform(click());
                await(scenario, activity -> at(activity, cText.indexOf("compute")));
            }
            assertEquals(javaText, new String(Files.readAllBytes(java.toPath()), StandardCharsets.UTF_8));
            assertEquals(cText, new String(Files.readAllBytes(c.toPath()), StandardCharsets.UTF_8));
            assertEquals(priorJob, jobs.read());
        } finally {
            if (hadIde) IdePreference.setEnabled(context, ideEnabled);
            else preferences.edit().remove("ide_enabled").apply();
            IdeProjectStartup.save(context, startup.autoOpen, startup.confirm);
            Files.deleteIfExists(java.toPath());
            Files.deleteIfExists(c.toPath());
        }
    }

    private static ViewInteraction selectionButton(int id) {
        return onView(withId(id)).inRoot(allOf(isPlatformPopup(),
            withDecorView(hasDescendant(withId(R.id.ide_selection_definition)))));
    }

    private static void selectWord(ActivityScenario<IdeActivity> scenario, int offset) {
        await(scenario, activity -> editor(activity) != null && editor(activity).isEditable());
        scenario.onActivity(activity -> editor(activity).setSelection(offset + 2));
        closeSoftKeyboard();
        onView(isAssignableFrom(IdeCodeEditor.class)).perform(new GeneralClickAction(Tap.LONG, view -> {
            IdeCodeEditor editor = (IdeCodeEditor) view;
            CharPosition position = editor.getText().getIndexer().getCharPosition(offset + 2);
            int[] location = new int[2];
            editor.getLocationOnScreen(location);
            return new float[] {location[0] + editor.getCharOffsetX(position.line, position.column) + 1,
                location[1] + editor.getCharOffsetY(position.line, position.column) - editor.getRowHeight() / 2f};
        }, Press.FINGER));
        await(scenario, activity -> editor(activity).getSelectionStart() == offset
            && editor(activity).getCursor().isSelected()
            && editor(activity).getComponent(EditorTextActionWindow.class).isShowing());
    }

    private static boolean at(IdeActivity activity, int offset) {
        IdeCodeEditor editor = editor(activity);
        return editor != null && !editor.getCursor().isSelected() && editor.getSelectionStart() == offset;
    }

    private static boolean sdkEditorAt(IdeActivity activity, String text, int start, int end) {
        IdeCodeEditor editor = editor(activity);
        return editor != null && !editor.isEditable() && !editor.getCursor().isSelected()
            && editor.getSelectionStart() >= start && editor.getSelectionStart() <= end
            && text.contentEquals(editor.getText());
    }

    private static IdeCodeEditor editor(IdeActivity activity) {
        return activity.findViewById(R.id.ide_workspace_editor);
    }

    private static boolean windowHasText(String text) {
        for (View root : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
            java.util.ArrayList<View> matches = new java.util.ArrayList<>();
            root.findViewsWithText(matches, text, View.FIND_VIEWS_WITH_TEXT);
            if (!matches.isEmpty()) return true;
        }
        return false;
    }

    private static boolean windowHasView(int id) {
        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews())
            if (window.findViewById(id) != null) return true;
        return false;
    }
}
