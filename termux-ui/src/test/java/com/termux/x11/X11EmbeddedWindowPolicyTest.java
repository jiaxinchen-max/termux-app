package com.termux.x11;

import android.app.Activity;
import android.content.Context;
import android.view.WindowManager;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import java.lang.reflect.Proxy;
import static org.junit.Assert.*;

@RunWith(org.robolectric.RobolectricTestRunner.class)
@Config(sdk=26,shadows=X11EmbeddedWindowPolicyTest.Surface.class)
public class X11EmbeddedWindowPolicyTest {
    @Implements(LorieView.class)
    public static class Surface extends org.robolectric.shadows.ShadowSurfaceView {
        @Implementation protected static void __staticInitializer__() { }
        @Implementation protected void __constructor__(Context context) { }
        @Implementation protected void regenerate() { }
    }

    @Test public void embeddedHostKeepsWindowPolicyWhileDefaultHostsStillApplyPreferences() {
        try(ActivityController<Activity> controller=Robolectric.buildActivity(Activity.class)) {
            Activity activity=controller.get();
            activity.setTheme(android.R.style.Theme_Material); controller.setup();
            Prefs prefs=new Prefs(activity,activity.getSharedPreferences("embedded-policy",0),activity.getSharedPreferences("embedded-secondary",0));
            prefs.fullscreen.put(true);prefs.Reseed.put(false);prefs.forceOrientation.put("landscape");
            LorieView surface=new LorieView(activity);
            LorieViewRuntimeApi.LorieHost host=(LorieViewRuntimeApi.LorieHost)Proxy.newProxyInstance(
                getClass().getClassLoader(),new Class<?>[]{LorieViewRuntimeApi.LorieHost.class},(proxy,method,args)->{
                    switch(method.getName()) {
                        case "getActivity":return activity;
                        case "getX11Prefs":return prefs;
                        case "getLorieView":return surface;
                        default:return method.getReturnType()==boolean.class?false:null;
                    }
                });
            X11WindowModeController policy=new X11WindowModeController(host);
            policy.setManageHostWindow(false);
            activity.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
            activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            int orientation=activity.getRequestedOrientation();
            policy.applyWindowPreferences(true);policy.applyWindowPreferences(false);policy.applyWindowPreferences(true);
            assertEquals(0,activity.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_FULLSCREEN);
            assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING,activity.getWindow().getAttributes().softInputMode);
            assertEquals(orientation,activity.getRequestedOrientation());
            assertTrue(prefs.fullscreen.get());assertEquals("landscape",prefs.forceOrientation.get());
            // The opt-out must not change behavior for existing desktop/game consumers.
            policy=new X11WindowModeController(host);policy.setManageHostOrientation(false);policy.applyWindowPreferences(true);
            assertNotEquals(0,activity.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_FULLSCREEN);
            assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN,activity.getWindow().getAttributes().softInputMode);
        }
    }
}
