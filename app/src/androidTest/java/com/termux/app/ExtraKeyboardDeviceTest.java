package com.termux.app;

import android.content.*;
import android.graphics.Bitmap;
import android.view.View;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.appcompat.app.AlertDialog;
import com.google.android.material.button.MaterialButton;
import com.termux.shared.termux.extrakeys.ExtraKeyButton;
import com.termux.shared.termux.extrakeys.ExtraKeysInfo;
import com.termux.shared.termux.extrakeys.ExtraKeysView;
import com.termux.ui.R;
import com.termux.ui.activity.*;
import com.termux.ui.keyboard.*;
import com.termux.ui.platform.IdePreference;
import org.junit.*;
import org.junit.runner.RunWith;
import java.io.*;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static androidx.test.espresso.action.ViewActions.*;

/** Global keyboard settings must be reachable without enabling the IDE. No terminal commands or model requests. */
@RunWith(AndroidJUnit4.class)
public class ExtraKeyboardDeviceTest {
    @Rule public final IdeAgentUiStateRule state=new IdeAgentUiStateRule();
    @Test public void denseKeyLabelsStayOnOneLineAndKeepTheirActions() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        java.util.List<ExtraKeyboardLayouts.Page> coding = ExtraKeyboardLayouts.pages(ExtraKeyboardLayouts.codingLayout(app));
        ExtraKeyButton lettersShift = coding.get(1).keys.getMatrix()[2][0];
        assertEquals("SHIFT", lettersShift.getKey());
        assertEquals("SHFT", lettersShift.getDisplay());
        ExtraKeysInfo custom = ExtraKeyboardLayouts.parse(
            "[[{key:'SELECT_ALL',display:'Select all text in this editor'},"
                + "{key:'COPY',display:'Copy selection'},'b','c','d','e','f','g','h','i']]");
        try (ActivityScenario<LocalGamesActivity> scenario =
                 ActivityScenario.launch(new Intent(app, LocalGamesActivity.class))) {
            scenario.onActivity(activity -> {
                ExtraKeysView keys = new ExtraKeysView(activity, null);
                java.util.List<String> presses = new java.util.ArrayList<>();
                keys.setExtraKeysViewClient(new ExtraKeysView.IExtraKeysView() {
                    @Override public void onExtraKeyButtonClick(View view, ExtraKeyButton key, MaterialButton button) {
                        presses.add(key.getKey());
                    }
                    @Override public boolean performExtraKeyButtonHapticFeedback(View view, ExtraKeyButton key, MaterialButton button) {
                        return true;
                    }
                });
                int width = Math.round(320 * activity.getResources().getDisplayMetrics().density);
                measureKeys(keys, width, ExtraKeyboardLayouts.layoutKeys(keys, coding.get(0).keys));
                assertEquals("END", keys.getChildAt(3).getContentDescription());
                assertEquals("UP", keys.getChildAt(4).getContentDescription());
                for (int i = 0; i < keys.getChildCount(); i++) {
                    MaterialButton button = (MaterialButton) keys.getChildAt(i);
                    if (button.getIcon() != null) continue;
                    assertEquals(button.getText().toString(), 1, button.getLineCount());
                    assertEquals(button.getText().toString(), 0, button.getLayout().getEllipsisCount(0));
                }
                MaterialButton shift = (MaterialButton) keys.getChildAt(10);
                assertEquals("SHFT", shift.getText().toString());
                assertEquals("SHIFT", shift.getContentDescription());
                assertEquals("ESC", ((MaterialButton) keys.getChildAt(0)).getText().toString());
                assertEquals("CTRL", ((MaterialButton) keys.getChildAt(11)).getText().toString());
                assertEquals("ALT", ((MaterialButton) keys.getChildAt(12)).getText().toString());
                int[] actionLabels = {android.R.string.copy, android.R.string.cut, android.R.string.paste,
                    com.termux.shared.R.string.action_save, android.R.string.selectAll};
                for (int i = 0; i < actionLabels.length; i++) {
                    MaterialButton key = (MaterialButton) keys.getChildAt(22 + i);
                    assertNotNull(key.getIcon());
                    assertEquals(0, key.getText().length());
                    assertEquals(activity.getText(actionLabels[i]), key.getContentDescription());
                    assertTrue(key.performClick());
                }
                int[] symbolPositions = {9, 18, 19, 27, 28, 29};
                String[] symbols = {"!", "^", "&", "*", "%", "$"};
                for (int i = 0; i < symbols.length; i++) {
                    MaterialButton key = (MaterialButton) keys.getChildAt(symbolPositions[i]);
                    assertEquals(symbols[i], key.getText().toString());
                    assertTrue(key.performClick());
                }

                measureKeys(keys, width, ExtraKeyboardLayouts.layoutKeys(keys, custom));
                MaterialButton longLabel = (MaterialButton) keys.getChildAt(0);
                assertEquals(1, longLabel.getLineCount());
                assertTrue(longLabel.getLayout().getEllipsisCount(0) > 0);
                assertEquals("SELECT_ALL", longLabel.getContentDescription());
                assertTrue(longLabel.performClick());
                MaterialButton customCopy = (MaterialButton) keys.getChildAt(1);
                assertNull(customCopy.getIcon());
                assertEquals("Copy selection", customCopy.getText().toString());
                assertEquals(java.util.Arrays.asList("COPY", "CUT", "PASTE", "SAVE", "SELECT_ALL",
                    "!", "^", "&", "*", "%", "$", "SELECT_ALL"), presses);
            });
        }
    }

    private static void measureKeys(ExtraKeysView keys, int width, int height) {
        keys.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        keys.layout(0, 0, width, height);
    }

    @Test(timeout=60000) public void terminalUsesSharedSettingsImmediatelyThenRestoresPagesAndTextDraft()throws Exception{
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        ExtraKeyboardPreferences.preferences(app).edit().clear().commit();
        ExtraKeyboardPreferences.preferences(app).edit().putString("extraKeysLayout","[[['a']],[['b']]]").putBoolean("extraKeys",true).putBoolean("applied",false).commit();
        ExtraKeyboardPreferences.savePage(app,ExtraKeyboardPreferences.TERMINAL,"standard",1);
        ExtraKeyboardPreferences.load(app);
        try(ActivityScenario<TermuxUiTerminalActivity> scenario=ActivityScenario.launch(new Intent(app,TermuxUiTerminalActivity.class))){
            try{
            awaitTerminal(scenario,a->a.getTerminalToolbarViewPager()!=null&&a.getTerminalToolbarViewPager().getAdapter()!=null);
            awaitTerminal(scenario,a->a.getTerminalToolbarViewPager().getAdapter().getCount()==3&&a.getTerminalToolbarViewPager().getCurrentItem()==1);
            scenario.onActivity(a->{
                assertTrue(a.getTerminalToolbarViewPager().isShown());
                assertNotNull(a.getExtraKeysView());
                a.getTerminalToolbarViewPager().setCurrentItem(2,false);
            });
            awaitTerminal(scenario,a->a.findViewById(com.termux.R.id.terminal_toolbar_text_input)!=null);
            scenario.onActivity(a->{
                assertTrue(a.isTerminalToolbarTextInputViewSelected());
                ((EditText)a.findViewById(com.termux.R.id.terminal_toolbar_text_input)).setText("UNSENT_KEYBOARD_FIXTURE");
                ExtraKeyboardPreferences.load(a).save(a,new ExtraKeyboardSchemes("[[['x']],[['y']],[['z']]]",null),true);
            });
            awaitTerminal(scenario,a->a.getTerminalToolbarViewPager().getAdapter().getCount()==4&&a.getTerminalToolbarViewPager().getCurrentItem()==3);
            scenario.onActivity(a->{
                assertEquals("UNSENT_KEYBOARD_FIXTURE",((EditText)a.findViewById(com.termux.R.id.terminal_toolbar_text_input)).getText().toString());
                a.getTerminalToolbarViewPager().setCurrentItem(0,false);
            });
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a->a.getTerminalToolbarViewPager().setCurrentItem(3,false));
            InstrumentationRegistry.getInstrumentation().waitForIdleSync();
            scenario.onActivity(a->{
                assertEquals("UNSENT_KEYBOARD_FIXTURE",((EditText)a.findViewById(com.termux.R.id.terminal_toolbar_text_input)).getText().toString());
                a.getTerminalToolbarViewPager().setCurrentItem(1,false);
            });
            // Termux consumes its launch intent after binding the service. ActivityScenario's
            // lifecycle matcher requires a non-null intent during recreation and cleanup.
            scenario.onActivity(a->a.setIntent(new Intent(app,TermuxUiTerminalActivity.class).putExtra(TermuxActivity.EXTRA_SESSION_ONLY,true)));
            scenario.recreate();
            awaitTerminal(scenario,a->a.getTerminalToolbarViewPager().getAdapter()!=null&&a.getTerminalToolbarViewPager().getCurrentItem()==1);
            scenario.onActivity(a->ExtraKeyboardPreferences.setVisible(a,false));
            awaitTerminal(scenario,a->a.getTerminalToolbarViewPager().getVisibility()==android.view.View.GONE);
            scenario.onActivity(a->ExtraKeyboardPreferences.setVisible(a,true));
            awaitTerminal(scenario,a->a.getTerminalToolbarViewPager().isShown());
            }finally{scenario.onActivity(a->a.setIntent(new Intent(app,TermuxUiTerminalActivity.class).putExtra(TermuxActivity.EXTRA_SESSION_ONLY,true)));}
        }
    }
    private interface TerminalCheck{boolean test(TermuxUiTerminalActivity activity);}
    private static void awaitTerminal(ActivityScenario<TermuxUiTerminalActivity> scenario,TerminalCheck check){
        java.util.concurrent.atomic.AtomicBoolean done=new java.util.concurrent.atomic.AtomicBoolean();
        long deadline=android.os.SystemClock.uptimeMillis()+10000;
        while(!done.get()&&android.os.SystemClock.uptimeMillis()<deadline){scenario.onActivity(a->done.set(check.test(a)));if(!done.get())android.os.SystemClock.sleep(80);}
        assertTrue("Terminal shared keyboard condition timed out",done.get());
    }
    @Test(timeout=45000) public void globalSettingsRemainAvailableWithIdeDisabledAndSaveSharedState()throws Exception{
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        IdePreference.setEnabled(app,false);
        Intent intent=new Intent(app,LocalGamesActivity.class).putExtra(UiNavigation.EXTRA_DESTINATION,R.id.local_games_navigation_settings);
        try(ActivityScenario<LocalGamesActivity> scenario=ActivityScenario.launch(intent)){
            onView(withText(app.getString(com.termux.floatingime.R.string.fime_keyboard_short))).perform(scrollTo(),click());
            onView(withText(app.getString(R.string.extra_keyboard_title))).perform(scrollTo(),click());
            onView(withText(app.getString(android.R.string.cancel))).perform(click());
            scenario.onActivity(activity->{
                assertFalse(IdePreference.isEnabled(activity));
                // Use the same dialog entry to verify cancellation then explicit application.
                AlertDialog dialog=ExtraKeyboardDialog.show(activity,()->{});
                EditText input=dialog.findViewById(R.id.ide_keys_layout);input.setText("[[['a','TAB']],[['b','ENTER']]]");
            });
            // Dialog.show posts onShow; click after the UI queue installs its save listener.
            onView(androidx.test.espresso.matcher.ViewMatchers.withId(android.R.id.button1)).perform(click());
            scenario.onActivity(activity->{
                ExtraKeyboardPreferences settings=ExtraKeyboardPreferences.load(activity);
                assertEquals("[[['a','TAB']],[['b','ENTER']]]",settings.keySchemes().layout(activity));
                ExtraKeyboardDialog.show(activity,()->{});
            });
            Bitmap screenshot=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
            try(OutputStream out=new FileOutputStream(new File(app.getExternalFilesDir(null),"extra-keyboard-settings.png"))){screenshot.compress(Bitmap.CompressFormat.PNG,100,out);}finally{screenshot.recycle();}
            onView(withText(app.getString(android.R.string.cancel))).perform(click());
        }
    }
    @Test(timeout=60000) public void terminalPresetCanBeSelectedAndDisplaysOriginalRows() throws Exception {
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        ExtraKeyboardPreferences.preferences(app).edit().clear().commit();
        ExtraKeyboardPreferences.load(app);
        String original=ExtraKeyboardPreferences.load(app).keySchemes().activeId();
        Intent intent=new Intent(app,LocalGamesActivity.class).putExtra(UiNavigation.EXTRA_DESTINATION,R.id.local_games_navigation_settings);
        try(ActivityScenario<LocalGamesActivity> scenario=ActivityScenario.launch(intent)) {
            for(boolean confirm:new boolean[]{false,true}) {
                scenario.onActivity(a->ExtraKeyboardDialog.show(a,()->{}));
                onView(androidx.test.espresso.matcher.ViewMatchers.withId(R.id.ide_keys_scheme)).inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog()).perform(click());
                onView(withText(app.getString(R.string.extra_keyboard_terminal))).inRoot(androidx.test.espresso.matcher.RootMatchers.isPlatformPopup()).perform(click());
                scenario.onActivity(a->{
                    assertEquals(original,ExtraKeyboardPreferences.load(a).keySchemes().activeId());
                });
                onView(androidx.test.espresso.matcher.ViewMatchers.withId(R.id.ide_keys_layout)).inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog()).check(
                    androidx.test.espresso.assertion.ViewAssertions.matches(withText(
                        com.termux.shared.termux.settings.properties.TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS)));
                onView(androidx.test.espresso.matcher.ViewMatchers.withId(confirm?android.R.id.button1:android.R.id.button2)).inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog()).perform(click());
                assertEquals(confirm?ExtraKeyboardSchemes.TERMINAL:original,ExtraKeyboardPreferences.load(app).keySchemes().activeId());
            }
        }
        try(ActivityScenario<TermuxUiTerminalActivity> scenario=ActivityScenario.launch(new Intent(app,TermuxUiTerminalActivity.class))) {
            try {
                awaitTerminal(scenario,a->a.getExtraKeysView()!=null&&a.getExtraKeysView().getRowCount()==2);
                scenario.onActivity(a->{
                    assertEquals(2,a.getTerminalToolbarViewPager().getAdapter().getCount());
                    assertTrue(a.getExtraKeysView().isShown());
                    assertEquals(ExtraKeyboardSchemes.TERMINAL,ExtraKeyboardPreferences.load(a).keySchemes().activeId());
                });
            } finally {
                scenario.onActivity(a->a.setIntent(new Intent(app,TermuxUiTerminalActivity.class).putExtra(TermuxActivity.EXTRA_SESSION_ONLY,true)));
            }
        }
    }
}
