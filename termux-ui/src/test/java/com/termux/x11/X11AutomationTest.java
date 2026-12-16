package com.termux.x11;
import android.content.Context;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Implementation;
import org.robolectric.shadow.api.Shadow;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=28,shadows=X11AutomationTest.Surface.class)
public class X11AutomationTest {
    @Implements(LorieView.class) public static class Surface extends org.robolectric.shadows.ShadowSurfaceView {
        final List<String> events=new ArrayList<>();
        @Implementation protected static void __staticInitializer__(){}
        @Implementation protected void __constructor__(Context context){}
        @Implementation protected void regenerate(){}
        @Implementation protected void sendMouseEvent(float x,float y,int b,boolean down,boolean relative){events.add("button:"+b+":"+down);}
        @Implementation protected boolean sendKeyEvent(int scan,int key,boolean down){events.add("key:"+key+":"+down);return true;}
        @Implementation protected void sendTouchEvent(int a,int id,int x,int y){events.add("touch:"+a);}
    }
    @Test public void cleanupReleasesOnlyOwnKeysAndButtonsInReverseKeyOrder() {
        LorieView view=new LorieView(RuntimeEnvironment.getApplication());Surface surface=Shadow.extract(view);AtomicBoolean released=new AtomicBoolean();
        X11Automation lease=new X11Automation(view,()->true,()->true,()->released.set(true));
        lease.key(113,true);lease.key(29,true);lease.button(3,true);lease.touch(18,20,30);lease.close();lease.close();
        assertTrue(released.get());assertEquals(Arrays.asList("key:113:true","key:29:true","button:3:true","touch:18","touch:20","key:29:false","key:113:false","button:3:false"),surface.events);
    }
    @Test public void disconnectedConnectionDoesNotReceiveStaleRelease() {
        LorieView view=new LorieView(RuntimeEnvironment.getApplication());Surface surface=Shadow.extract(view);AtomicBoolean connection=new AtomicBoolean(true);
        X11Automation lease=new X11Automation(view,connection::get,connection::get,()->{});lease.button(1,true);
        connection.set(false);assertThrows(IllegalStateException.class,()->lease.move(20,30));assertEquals(Collections.singletonList("button:1:true"),surface.events);
    }
    @Test public void invalidGeometryCancelsAndReleasesOnSameConnection() {
        LorieView view=new LorieView(RuntimeEnvironment.getApplication());Surface surface=Shadow.extract(view);AtomicBoolean current=new AtomicBoolean(true);
        X11Automation lease=new X11Automation(view,current::get,()->true,()->{});lease.button(1,true);current.set(false);
        assertThrows(IllegalStateException.class,()->lease.move(20,30));assertEquals(Arrays.asList("button:1:true","button:1:false"),surface.events);
    }
}
