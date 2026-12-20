package com.termux.app;

import android.content.*;
import android.graphics.Bitmap;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.appcompat.app.AlertDialog;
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
