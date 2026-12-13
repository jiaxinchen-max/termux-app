package com.termux.app;

import android.content.*;
import android.content.res.Configuration;
import android.os.SystemClock;
import android.view.*;
import android.widget.TextView;
import androidx.core.content.ContextCompat;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.LocalGamesActivity;
import com.termux.ui.activity.UiNavigation;
import com.termux.ui.platform.*;
import com.termux.view.TerminalView;
import java.io.*;
import java.util.concurrent.atomic.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.action.ViewActions.click;

@RunWith(AndroidJUnit4.class)
public class UiPaletteDeviceTest {
    @Test(timeout=120000) public void settingsSwitchesAllPalettesAndRetainsSameNightChoices()throws Exception {
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();SharedPreferences prefs=app.getSharedPreferences("local_games_settings",0);
        String previous=prefs.getString("ui_theme",null);UiThemePreference.LIGHT.save(app);
        try(ActivityScenario<LocalGamesActivity> scenario=ActivityScenario.launch(new Intent(app,LocalGamesActivity.class).putExtra(UiNavigation.EXTRA_DESTINATION,R.id.local_games_navigation_settings))){
            await(scenario,0xfff3ece3,false);
            choose(scenario,app,UiThemePreference.CREAM);await(scenario,0xfffffaf2,false);shot(app,"ivory");
            scenario.recreate();await(scenario,0xfffffaf2,false);assertEquals(UiThemePreference.CREAM,UiThemePreference.load(app));
            choose(scenario,app,UiThemePreference.GLOSSY_BLACK);await(scenario,0xff000000,true);shot(app,"glossy-black");
            choose(scenario,app,UiThemePreference.DARK);await(scenario,0xff17110d,true);
            choose(scenario,app,UiThemePreference.LIGHT);await(scenario,0xfff3ece3,false);
        }finally{SharedPreferences.Editor edit=prefs.edit();if(previous==null)edit.remove("ui_theme");else edit.putString("ui_theme",previous);edit.commit();}
    }
    private static void choose(ActivityScenario<LocalGamesActivity> scenario,Context app,UiThemePreference choice){
        scenario.onActivity(a->{View text=find(a.findViewById(android.R.id.content),a.getString(R.string.local_games_settings_theme));assertNotNull(text);
            while(!text.isClickable()&&text.getParent() instanceof View)text=(View)text.getParent();assertTrue(text.performClick());});
        SystemClock.sleep(400);onView(withText(app.getString(choice.getLabelRes()))).inRoot(isDialog()).perform(click());
    }
    private static void await(ActivityScenario<LocalGamesActivity> scenario,int expected,boolean dark){
        AtomicBoolean ready=new AtomicBoolean();long deadline=SystemClock.uptimeMillis()+12000;
        while(!ready.get()&&SystemClock.uptimeMillis()<deadline){scenario.onActivity(a->{
            int color=ContextCompat.getColor(a,R.color.local_games_background);
            if(color!=expected||find(a.findViewById(android.R.id.content),a.getString(R.string.local_games_settings_theme))==null)return;
            assertEquals(dark,(a.getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES);
            assertEquals(expected,a.getWindow().getStatusBarColor());
            TerminalView terminal=new TerminalView(a,null);UiTerminalTheme.apply(terminal);assertEquals(expected,terminal.getTerminalBackgroundColor());
            View navigation=a.findViewById(R.id.local_games_navigation_settings);assertNotNull(navigation);assertEquals(expected,ContextCompat.getColor(navigation.getContext(),R.color.local_games_background));
            ready.set(true);
        });SystemClock.sleep(100);}assertTrue("Palette was not applied: "+Integer.toHexString(expected),ready.get());
    }
    private static View find(View view,String label){if(view instanceof TextView&&label.contentEquals(((TextView)view).getText()))return view;if(view instanceof ViewGroup){ViewGroup g=(ViewGroup)view;for(int i=0;i<g.getChildCount();i++){View found=find(g.getChildAt(i),label);if(found!=null)return found;}}return null;}
    private static void shot(Context context,String name)throws Exception {InstrumentationRegistry.getInstrumentation().waitForIdleSync();SystemClock.sleep(400);android.graphics.Bitmap bitmap=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();try(OutputStream output=new FileOutputStream(new File(context.getExternalFilesDir(null),"ui-theme-"+name+".png"))){bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,output);}finally{bitmap.recycle();}}
}
