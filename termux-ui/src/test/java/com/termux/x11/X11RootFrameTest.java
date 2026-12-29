package com.termux.x11;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import androidx.appcompat.app.AppCompatActivity;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;
import java.lang.reflect.Constructor;
import static org.junit.Assert.*;

/** Guard tests use native geometry/connection doubles, not a running X server. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,shadows={X11RootFrameTest.Surface.class,X11RootFrameTest.Runtime.class})
public class X11RootFrameTest {
    @Implements(LorieView.class)
    public static class Surface extends org.robolectric.shadows.ShadowSurfaceView {
        static long[] root;
        static boolean connected;
        @Implementation protected static void __staticInitializer__() { }
        @Implementation protected void __constructor__(Context context) { }
        @Implementation protected void regenerate() { }
        @Implementation protected static boolean connected() { return connected; }
        @Implementation protected static long[] rootGeometryNative() { return root; }
    }
    @Implements(LorieViewRuntimeController.class)
    public static class Runtime {
        static long connection;
        static boolean active;
        @Implementation protected long automationConnection() { return connection; }
        @Implementation protected boolean isActiveX11Display() { return active; }
        @Implementation protected void onPause() { }
        @Implementation protected void onWindowFocusChanged(boolean focus) { }
    }
    private interface Check { void run(X11SessionView view,X11SessionView.AutomationFrame frame) throws Exception; }
    private void withFrame(Check check) throws Exception {
        Surface.root=new long[]{1600,900,1};Surface.connected=true;
        Runtime.connection=7;Runtime.active=true;
        try(ActivityController<AppCompatActivity> controller=Robolectric.buildActivity(AppCompatActivity.class)) {
            AppCompatActivity activity=controller.get();
            activity.setTheme(androidx.appcompat.R.style.Theme_AppCompat);controller.setup();
            X11SessionView view=new X11SessionView(activity);
            view.setEmbeddedHost(true);
            LorieViewRuntimeController runtime=Shadow.newInstanceOf(LorieViewRuntimeController.class);
            ReflectionHelpers.setField(view,"activity",activity);
            ReflectionHelpers.setField(view,"runtime",runtime);
            ((LorieView)view.inputView()).setAutomationInvalidation(()->ReflectionHelpers.callInstanceMethod(view,"invalidateAutomation"));
            Constructor<X11SessionView.AutomationFrame> constructor=X11SessionView.AutomationFrame.class.getDeclaredConstructor(
                X11SessionView.class,LorieViewRuntimeController.class,long.class,long.class,X11RootGeometry.class);
            constructor.setAccessible(true);
            X11SessionView.AutomationFrame frame=constructor.newInstance(view,runtime,7L,0L,new X11RootGeometry(1600,900,1));
            assertTrue(frame.current());check.run(view,frame);
        }
    }
    @Test public void hiddenHostAndLifecyclePresentationChangesKeepRootFrame() throws Exception {
        withFrame((view,frame)->{
            view.setVisibility(View.GONE);view.layout(0,0,250,800);
            view.onHostPause();view.onHostWindowFocusChanged(false);
            MotionEvent exit=MotionEvent.obtain(0,0,MotionEvent.ACTION_HOVER_EXIT,0,0,0);
            try {view.inputView().dispatchGenericMotionEvent(exit);}finally{exit.recycle();}
            assertTrue(frame.current());
            view.setVisibility(View.VISIBLE);view.layout(0,0,1200,400);
            assertTrue(frame.current());
        });
    }
    @Test public void manualInputInvalidatesEvenWithoutAnActiveGesture() throws Exception {
        withFrame((view,frame)->{
            MotionEvent move=MotionEvent.obtain(0,0,MotionEvent.ACTION_HOVER_MOVE,20,30,0);
            try {view.inputView().dispatchGenericMotionEvent(move);}finally{move.recycle();}
            assertEquals("input_epoch_changed",frame.invalidReason());
        });
    }
    @Test public void actualRootResizeInvalidatesEvenAfterSizeRestored() throws Exception {
        withFrame((view,frame)->{
            Surface.root=new long[]{900,1600,2};assertEquals("geometry_changed",frame.invalidReason());
            Surface.root=new long[]{1600,900,3};assertEquals("geometry_changed",frame.invalidReason());
        });
    }
    @Test public void replacementConnectionAndRuntimeCannotUseOldFrame() throws Exception {
        withFrame((view,frame)->{
            Runtime.connection=8;assertEquals("connection_changed",frame.invalidReason());Runtime.connection=7;
            Runtime.active=false;assertEquals("connection_changed",frame.invalidReason());Runtime.active=true;
            Surface.connected=false;assertEquals("connection_changed",frame.invalidReason());Surface.connected=true;
            ReflectionHelpers.setField(view,"runtime",Shadow.newInstanceOf(LorieViewRuntimeController.class));
            assertEquals("connection_changed",frame.invalidReason());
        });
    }
}
