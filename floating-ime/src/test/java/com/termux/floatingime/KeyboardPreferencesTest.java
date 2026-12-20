package com.termux.floatingime;

import android.content.Context;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class KeyboardPreferencesTest {
    private Context context;
    @Before public void setup(){context=RuntimeEnvironment.getApplication();context.getSharedPreferences("keyboard_layout",0).edit().clear().commit();}
    @Test public void orientationSpecificGeometryAndSharedOpacitySurviveReload(){
        KeyboardPreferences p=new KeyboardPreferences(context,false);p.x=.17f;p.y=.81f;p.width=.8f;p.height=.6f;p.opacity=.7f;p.floating=false;p.collapsed=true;p.chinese=false;p.save();
        KeyboardPreferences landscape=new KeyboardPreferences(context,true);assertEquals(.5f,landscape.x,0);assertEquals(.7f,landscape.opacity,0);assertFalse(landscape.floating);assertTrue(landscape.collapsed);assertFalse(landscape.chinese);
        landscape.x=.9f;landscape.save();KeyboardPreferences again=new KeyboardPreferences(context,false);assertEquals(.17f,again.x,0);assertEquals(.8f,again.width,0);assertEquals(.6f,again.height,0);
    }
    @Test public void corruptPreferencesUseSafeDefaults(){context.getSharedPreferences("keyboard_layout",0).edit().putFloat("portrait.x",Float.NaN).putString("opacity","bad").putString("floating","bad").putFloat("portrait.height",8).commit();KeyboardPreferences p=new KeyboardPreferences(context,false);assertEquals(.5f,p.x,0);assertEquals(.92f,p.opacity,0);assertTrue(p.floating);assertEquals(.95f,p.height,0);}
    @Test public void persistedFileContainsOnlyLayoutPreferences(){KeyboardPreferences p=new KeyboardPreferences(context,false);p.save();for(String key:context.getSharedPreferences("keyboard_layout",0).getAll().keySet())assertTrue(key.matches("floating|collapsed|chinese|nineKey|opacity|(portrait|landscape)\\.(x|y|width|height|customHeight)"));}
    @Test public void portraitDefaultsBecomeAutomaticButManualAndLandscapeHeightsSurvive(){
        assertEquals(0,new KeyboardPreferences(context,false).height,0);
        context.getSharedPreferences("keyboard_layout",0).edit().putFloat("portrait.height",.48f).commit();
        assertEquals(0,new KeyboardPreferences(context,false).height,0);
        context.getSharedPreferences("keyboard_layout",0).edit().putFloat("portrait.height",.62f).commit();
        assertEquals(.62f,new KeyboardPreferences(context,false).height,0);
        assertEquals(.76f,new KeyboardPreferences(context,true).height,0);
        KeyboardSettings.height(context,.48f);assertEquals(.48f,new KeyboardPreferences(context,false).height,0);
        KeyboardSettings.height(context,0);KeyboardSettings.floating(context,false);
        assertEquals(0,new KeyboardPreferences(context,false).height,0);assertFalse(KeyboardSettings.floating(context));
    }
    @Test public void nineKeyIsOptInAndSharedAcrossOrientations(){
        KeyboardPreferences p=new KeyboardPreferences(context,false);assertFalse(p.nineKey);
        p.nineKey=true;p.save();assertTrue(new KeyboardPreferences(context,true).nineKey);
        context.getSharedPreferences("keyboard_layout",0).edit().putString("nineKey","corrupt").commit();
        assertFalse(new KeyboardPreferences(context,false).nineKey);
    }
}
