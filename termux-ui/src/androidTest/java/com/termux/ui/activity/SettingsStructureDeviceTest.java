package com.termux.ui.activity;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.lifecycle.ViewModelProvider;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.diagnostics.DiagnosticExportModel;
import com.termux.ui.diagnostics.DiagnosticLevel;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.io.FileOutputStream;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.matcher.ViewMatchers.withText;

/** Runs only in the isolated library test app; never installs over the user's Termux. */
@RunWith(AndroidJUnit4.class)
public class SettingsStructureDeviceTest {
    private ActivityScenario<LocalGamesActivity> launch(int orientation) {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        ActivityScenario<LocalGamesActivity> scenario = ActivityScenario.launch(new Intent(context, LocalGamesActivity.class)
            .putExtra(UiNavigation.EXTRA_DESTINATION, R.id.local_games_navigation_settings));
        scenario.onActivity(activity -> activity.setRequestedOrientation(orientation));
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        return scenario;
    }
    private static View find(View view, CharSequence label) {
        if (view instanceof TextView && label.toString().contentEquals(((TextView)view).getText())) return view;
        if (view instanceof ViewGroup) for (int i=0;i<((ViewGroup)view).getChildCount();i++) {
            View found=find(((ViewGroup)view).getChildAt(i), label); if (found!=null) return found;
        }
        return null;
    }
    private static void click(View root, CharSequence label) {
        View view=find(root,label); assertNotNull(label.toString(),view);
        while (!view.isClickable() && view.getParent() instanceof View) view=(View)view.getParent();
        assertTrue(view.performClick());
    }
    private static View menu(LocalGamesActivity activity) { return activity.findViewById(R.id.local_games_settings_menu); }
    private static Object field(Object target,String name) {
        try { java.lang.reflect.Field f=target.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(target); }
        catch(Exception e) { throw new AssertionError(e); }
    }
    private static void screenshot(String name) throws Exception {
        InstrumentationRegistry.getInstrumentation().waitForIdleSync();
        // Window enter animations run beyond the main queue becoming idle.
        android.os.SystemClock.sleep(500);
        Bitmap image=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
        assertNotNull(image);
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File folder=new File(context.getExternalFilesDir(null),"settings-structure"); folder.mkdirs();
        try(FileOutputStream out=new FileOutputStream(new File(folder,name))) { image.compress(Bitmap.CompressFormat.PNG,100,out); }
        image.recycle();
    }
    @Test public void portraitUsesApprovedOrderAndNestedKeyboard() throws Exception {
        try(ActivityScenario<LocalGamesActivity> scenario=launch(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)) {
            scenario.onActivity(activity -> {
                assertNull(find(menu(activity),activity.getString(R.string.local_games_app_mode_title)));
                assertNull(find(menu(activity),activity.getString(com.termux.floatingime.R.string.fime_keyboard_short)));
                click(menu(activity),activity.getString(R.string.settings_advanced));
                ViewGroup rows=(ViewGroup)menu(activity);
                int previous=-1;
                for(int id:new int[]{R.string.local_games_app_mode_title,R.string.settings_tabs,R.string.local_games_settings_theme,R.string.local_games_settings_orientation}) {
                    View label=find(rows,activity.getString(id)); assertNotNull(label);
                    View row=label;while(row.getParent()!=rows) row=(View)row.getParent();
                    int index=rows.indexOfChild(row);assertTrue(index>previous);previous=index;
                }
                click(rows,activity.getString(R.string.settings_tabs));
                assertEquals(4,((ViewGroup)menu(activity)).getChildCount()-1);
                activity.getOnBackPressedDispatcher().onBackPressed();
                assertNotNull(find(menu(activity),activity.getString(R.string.local_games_app_mode_title)));
                activity.getOnBackPressedDispatcher().onBackPressed();
                click(menu(activity),activity.getString(R.string.settings_input_output));
                assertNotNull(find(menu(activity),activity.getString(R.string.local_games_settings_x_server)));
                click(menu(activity),activity.getString(com.termux.floatingime.R.string.fime_keyboard_short));
                click(menu(activity),activity.getString(com.termux.floatingime.R.string.fime_builtin_settings));
                activity.getOnBackPressedDispatcher().onBackPressed();
                activity.getOnBackPressedDispatcher().onBackPressed();
                assertNotNull(find(menu(activity),activity.getString(R.string.local_games_settings_x_server)));
            });
            screenshot("input-output-portrait.png");
        }
    }
    @Test public void landscapeKeepsAncestorSelectionAndSingleChoiceLevel() throws Exception {
        try(ActivityScenario<LocalGamesActivity> scenario=launch(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE)) {
            scenario.onActivity(activity -> {
                ViewGroup categories=activity.findViewById(R.id.local_games_settings_categories);
                click(categories,activity.getString(R.string.settings_input_output));
                click(menu(activity),activity.getString(com.termux.floatingime.R.string.fime_keyboard_short));
                click(menu(activity),activity.getString(com.termux.floatingime.R.string.fime_builtin_settings));
                View selected=find(categories,activity.getString(R.string.settings_input_output));
                while(selected.getParent()!=categories) selected=(View)selected.getParent();
                assertTrue(selected.isSelected());
                click(categories,activity.getString(R.string.settings_logs));
                DiagnosticLevel.DEBUG.save(activity);
                // Reopen to read the persisted current level.
                click(categories,activity.getString(R.string.settings_logs));
                click(menu(activity),activity.getString(R.string.diagnostics_level));
            });
            screenshot("log-level-landscape.png");
            onView(withText("Error")).perform(androidx.test.espresso.action.ViewActions.click());
            scenario.recreate();
            scenario.onActivity(activity -> {
                assertEquals(DiagnosticLevel.ERROR, DiagnosticLevel.load(activity));
                assertNotNull(find(menu(activity), "Error"));
            });
        }
    }
    @Test public void progressWindowSurvivesRecreationAndBlocksBackUntilFinished() throws Exception {
        try(ActivityScenario<LocalGamesActivity> scenario=launch(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT)) {
            scenario.onActivity(activity -> {
                click(menu(activity),activity.getString(R.string.settings_logs));
                DiagnosticExportModel model=new ViewModelProvider(activity).get(DiagnosticExportModel.class);
                model.phase.setValue(DiagnosticExportModel.Phase.PREPARING);
                AlertDialog progress=(AlertDialog)field(activity,"diagnosticProgress");
                assertTrue(progress.isShowing());
                activity.getOnBackPressedDispatcher().onBackPressed();
                assertNotNull(find(menu(activity),activity.getString(R.string.diagnostics_export)));
            });
            scenario.recreate();
            screenshot("export-progress-portrait.png");
            scenario.onActivity(activity -> {
                assertTrue(((AlertDialog)field(activity,"diagnosticProgress")).isShowing());
                new ViewModelProvider(activity).get(DiagnosticExportModel.class).phase.setValue(DiagnosticExportModel.Phase.DONE);
                assertNull(field(activity,"diagnosticProgress"));
                activity.getOnBackPressedDispatcher().onBackPressed();
                assertNotNull(find(menu(activity),activity.getString(R.string.settings_advanced)));
            });
        }
    }
}
