package com.termux.x11;

import android.app.Activity;
import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import com.termux.x11.controller.widget.InputControlsView;
import com.termux.x11.controller.widget.TouchpadView;
import com.termux.x11.controller.xserver.Pointer;
import com.termux.x11.input.InputEventSender;
import com.termux.x11.input.TouchInputHandler;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.LooperMode;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, manifest=Config.NONE, shadows=WinePointerInputTest.Surface.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class WinePointerInputTest {
    static class Event {
        final float x, y; final int button; final boolean down; final long time;
        Event(float x, float y, int button, boolean down) {
            this.x=x; this.y=y; this.button=button; this.down=down; time=SystemClock.uptimeMillis();
        }
    }
    @Implements(LorieView.class)
    public static class Surface extends org.robolectric.shadows.ShadowSurfaceView {
        final List<Event> events=new ArrayList<>();
        static int[] viewport;
        static int zoom;
        @Implementation protected static void setViewport(int x,int y,int w,int h,int rootW,int rootH) {
            viewport=new int[]{x,y,w,h,rootW,rootH};
        }
        @Implementation protected static void setRendererZoom(int value) { zoom=value; }
        @Implementation protected static void __staticInitializer__() {}
        @Implementation protected void nativeInit() {}
        @Implementation protected void regenerate() {}
        @Implementation protected static boolean connected() { return true; }
        @Implementation protected static void requestStylusEnabled(boolean enabled) {}
        @Implementation protected void sendMouseEvent(float x,float y,int button,boolean down,boolean relative) {
            events.add(new Event(x,y,button,down));
        }
    }
    Activity activity; LorieView view; Surface surface; TouchpadView touchpad;
    @Before public void setup() {
        org.robolectric.android.controller.ActivityController<Activity> controller=Robolectric.buildActivity(Activity.class);
        controller.get().setTheme(android.R.style.Theme_Material_Light_NoActionBar);
        activity=controller.setup().get();
        view=new LorieView(activity); surface=Shadow.extract(view);
        view.screenInfo.handleViewportChanged(100,50,800,600,1600,1200);
        touchpad=new TouchpadView(activity,view);
        surface.events.clear();
    }
    void advance(long ms) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }
    List<Event> buttons() {
        List<Event> result=new ArrayList<>();
        for(Event e:surface.events) if(e.button!=0) result.add(e);
        return result;
    }
    MotionEvent event(int action,int source,int state) {
        MotionEvent.PointerProperties prop=new MotionEvent.PointerProperties();
        prop.id=0; prop.toolType=source==InputDevice.SOURCE_MOUSE ? MotionEvent.TOOL_TYPE_MOUSE : MotionEvent.TOOL_TYPE_FINGER;
        MotionEvent.PointerCoords coords=new MotionEvent.PointerCoords(); coords.x=300;coords.y=250;coords.pressure=1;
        long now=SystemClock.uptimeMillis();
        return MotionEvent.obtain(now,now,action,1,new MotionEvent.PointerProperties[]{prop},
            new MotionEvent.PointerCoords[]{coords},0,state,1,1,0,0,source,0);
    }
    void touch(int action) {
        MotionEvent e=event(action,InputDevice.SOURCE_TOUCHSCREEN,0);
        try { touchpad.onTouchEvent(e); } finally {e.recycle();}
    }
    @Test public void heldButtonsDoNotTurnAbsoluteMotionIntoARelease() {
        view.pointer.setButton(Pointer.Button.BUTTON_LEFT,true);
        view.pointer.setButton(Pointer.Button.BUTTON_RIGHT,true);
        view.pointer.moveTo(300,250);
        assertEquals(2,buttons().size());
        Event move=surface.events.get(surface.events.size()-1);
        assertEquals(0,move.button);assertEquals(400,move.x,0);assertEquals(400,move.y,0);
        view.pointer.setButton(Pointer.Button.BUTTON_RIGHT,false);
        view.pointer.moveTo(400,350);
        assertTrue(view.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT));
        assertEquals(0,surface.events.get(surface.events.size()-1).button);
    }
    @Test public void controllerTapsUseTheSharedTimingAndQueue() {
        touch(MotionEvent.ACTION_DOWN);touch(MotionEvent.ACTION_UP);
        touch(MotionEvent.ACTION_DOWN);touch(MotionEvent.ACTION_UP);
        assertEquals(1,buttons().size());advance(59);assertEquals(1,buttons().size());
        advance(1);assertEquals(2,buttons().size());advance(39);assertEquals(2,buttons().size());
        advance(1);assertEquals(3,buttons().size());advance(60);assertEquals(4,buttons().size());
        assertTrue(buttons().get(2).time-buttons().get(1).time>=40);
    }
    @Test public void oldTapCannotReleaseANewManualButton() {
        touch(MotionEvent.ACTION_DOWN);touch(MotionEvent.ACTION_UP);
        view.pointer.setButton(Pointer.Button.BUTTON_LEFT,true);
        int count=surface.events.size();advance(500);
        assertEquals(count,surface.events.size());
        assertTrue(view.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT));
        view.pointer.setButton(Pointer.Button.BUTTON_LEFT,false);
    }
    @Test public void cancelAndModeChangeRemovePendingClicks() {
        for(boolean mode:new boolean[]{false,true}) {
            touch(MotionEvent.ACTION_DOWN);touch(MotionEvent.ACTION_UP);
            if(mode) touchpad.setTouchMode(TouchpadView.TouchMode.TRACK_PAD);
            else touch(MotionEvent.ACTION_CANCEL);
            int count=surface.events.size();advance(500);
            assertEquals(count,surface.events.size());assertFalse(view.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT));
        }
    }
    @Test public void hardwareHoverNeverSynthesizesATap() {
        for(int action:new int[]{MotionEvent.ACTION_HOVER_ENTER,MotionEvent.ACTION_HOVER_MOVE,MotionEvent.ACTION_HOVER_EXIT}) {
            MotionEvent e=event(action,InputDevice.SOURCE_MOUSE,0);
            touchpad.onTouchEvent(e);e.recycle();
        }
        advance(500);assertTrue(buttons().isEmpty());
    }
    @Test public void ordinaryMouseWorksAfterControllerInputIsReleased() {
        TouchInputHandler handler=ordinaryHandler();
        try {
            touch(MotionEvent.ACTION_DOWN);touch(MotionEvent.ACTION_UP);
            touchpad.releaseInput();view.pointer.releaseButtons();handler.releaseInput();
            surface.events.clear();
            for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}) {
                MotionEvent e=event(action,InputDevice.SOURCE_MOUSE,action==MotionEvent.ACTION_DOWN?1:0);
                handler.handleTouchEvent(view,view,e);e.recycle();
            }
            assertEquals(2,buttons().size());assertTrue(buttons().get(0).down);assertFalse(buttons().get(1).down);
            int count=surface.events.size();advance(500);assertEquals(count,surface.events.size());
        } finally {handler.dispose();}
    }
    @Test public void activeOverlayRoutesGenericMouseToOrdinaryHandler() {
        TouchInputHandler handler=ordinaryHandler();
        try {
            InputControlsView controls=new InputControlsView(activity);
            controls.setTouchpadView(touchpad);controls.setPassthroughTouchDispatcher(e->handler.handleTouchEvent(view,view,e));
            for(int action:new int[]{MotionEvent.ACTION_BUTTON_PRESS,MotionEvent.ACTION_BUTTON_RELEASE}) {
                MotionEvent e=event(action,InputDevice.SOURCE_MOUSE,action==MotionEvent.ACTION_BUTTON_PRESS?1:0);
                assertTrue(controls.onGenericMotionEvent(e));e.recycle();
            }
            assertEquals(2,buttons().size());
        } finally {handler.dispose();}
    }
    @Test public void ordinaryFingerTapStillClicksWithoutAnyController() {
        TouchInputHandler handler=ordinaryHandler();
        try {
            for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}) {
                MotionEvent e=event(action,InputDevice.SOURCE_TOUCHSCREEN,0);
                handler.handleTouchEvent(view,view,e);e.recycle();
            }
            assertEquals(1,buttons().size());advance(60);assertEquals(2,buttons().size());
        } finally {handler.dispose();}
    }
    @Test public void runtimeDisableAndPauseEndControllerClicksBeforeOrdinaryMouseTakesOver() {
        LorieViewRuntimeApi.Host host=(LorieViewRuntimeApi.Host)Proxy.newProxyInstance(
            getClass().getClassLoader(),new Class[]{LorieViewRuntimeApi.Host.class},
            (p,m,a)->m.getName().equals("getActivity")?activity:null);
        LorieViewRuntimeController runtime=new LorieViewRuntimeController(host,"pointer-test",true);
        FrameLayout frame=new FrameLayout(activity);
        view.setId(R.id.lorieView);frame.addView(view);activity.setContentView(frame);
        InputControlsView controls=new InputControlsView(activity);controls.setTouchpadView(touchpad);
        ReflectionHelpers.setField(runtime,"xServer",view);
        ReflectionHelpers.setField(runtime,"touchpadView",touchpad);
        ReflectionHelpers.setField(runtime,"inputControlsView",controls);
        X11InputController ordinary=new X11InputController(inputHost(),view,1);
        runtime.mX11InputController=ordinary;
        try {
            for(boolean pause:new boolean[]{false,true}) {
                touch(MotionEvent.ACTION_DOWN);touch(MotionEvent.ACTION_UP);
                if(pause)runtime.onPause();else runtime.hideInputControls();
                assertFalse(view.pointer.isButtonPressed(Pointer.Button.BUTTON_LEFT));
                surface.events.clear();
                for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}) {
                    MotionEvent e=event(action,InputDevice.SOURCE_MOUSE,action==MotionEvent.ACTION_DOWN?1:0);
                    ordinary.handleTouchEvent(frame,view,e);e.recycle();
                }
                assertEquals(2,buttons().size());assertTrue(buttons().get(0).down);assertFalse(buttons().get(1).down);
                int count=surface.events.size();advance(500);assertEquals(count,surface.events.size());
            }
        } finally {ordinary.dispose();LorieViewRuntimeRegistry.unregister(runtime);}
    }
    TouchInputHandler ordinaryHandler() {
        TouchInputHandler handler=new TouchInputHandler(inputHost(),new InputEventSender(view));
        handler.handleHostSizeChanged(1000,800);handler.handleClientSizeChanged(1600,1200);
        surface.events.clear();return handler;
    }
    LorieViewRuntimeApi.InputHost inputHost() {
        return (LorieViewRuntimeApi.InputHost)Proxy.newProxyInstance(
            getClass().getClassLoader(),new Class[]{LorieViewRuntimeApi.InputHost.class},(p,m,a)->{
                if(m.getName().equals("getActivity"))return activity;
                if(m.getName().equals("getLorieView"))return view;
                return null;
            });
    }
    @Test public void fixedBackbufferFitsPanelAndUsesTheSameGuestCoordinatesForClicks() {
        ProgramViewport program=ProgramViewport.create(0,0,1164,655,1366,768);
        android.graphics.Rect viewport=program.fit(0,0,3200,1440,1366,768);
        assertNotNull(viewport);
        assertEquals(0,viewport.top);
        // Content fills height, remains centered; root may extend beyond the panel.
        assertEquals(320,viewport.left,2);
        float buttonViewX=viewport.left+580f*viewport.width()/1366;
        float buttonViewY=viewport.top+480f*viewport.height()/768;
        com.termux.x11.input.RenderData data=new com.termux.x11.input.RenderData();
        data.screenWidth=1366;data.screenHeight=768;
        data.viewportOffsetX=viewport.left;data.viewportOffsetY=viewport.top;
        data.viewportWidth=viewport.width();data.viewportHeight=viewport.height();
        assertEquals(580,data.mapScreenX(buttonViewX),.01f);
        assertEquals(480,data.mapScreenY(buttonViewY),.01f);
        assertEquals(655,data.mapScreenDeltaY(1440),1f);
        // Controller uses the identical root viewport, including negative offsets.
        view.screenInfo.handleViewportChanged(viewport.left,viewport.top,viewport.width(),viewport.height(),1366,768);
        view.pointer.moveTo(Math.round(buttonViewX),Math.round(buttonViewY));
        Event move=surface.events.get(surface.events.size()-1);
        assertEquals(580,move.x,1);assertEquals(480,move.y,1);
    }
    @Test public void programViewportRejectsInvalidAndStaleRootGeometry() {
        assertNull(ProgramViewport.create(-1,0,100,100,1366,768));
        assertNull(ProgramViewport.create(0,0,0,100,1366,768));
        assertNull(ProgramViewport.create(0,0,Integer.MAX_VALUE,100,1366,768));
        assertNull(ProgramViewport.create(1300,0,100,100,1366,768));
        assertNull(ProgramViewport.create(0,0,100,100,0,768));
        ProgramViewport program=ProgramViewport.create(0,0,1164,655,1366,768);
        assertNull(program.fit(0,0,3200,1440,1920,1080));
        android.graphics.Rect portrait=program.fit(40,70,1000,1700,1366,768);
        assertEquals(40,portrait.left);
        assertTrue(portrait.top>70);
    }
    @Test public void viewportPacketsValidatePeerGeometryLengthAndStoppedOwnership() throws Exception {
        List<ProgramViewport> accepted=new ArrayList<>();
        LorieViewRuntimeApi.WinHandlerHost host=(LorieViewRuntimeApi.WinHandlerHost)Proxy.newProxyInstance(
            getClass().getClassLoader(),new Class[]{LorieViewRuntimeApi.WinHandlerHost.class},(proxy,method,args)->{
                if(method.getName().equals("getActivity")) return activity;
                if(method.getName().equals("setProgramViewport")) { accepted.add((ProgramViewport)args[0]);return null; }
                if(method.getReturnType()==boolean.class)return false;
                if(method.getReturnType()==int.class)return 0;
                return null;
            });
        com.termux.x11.controller.winhandler.WinHandler handler=new com.termux.x11.controller.winhandler.WinHandler(host);
        java.net.DatagramSocket owner=new java.net.DatagramSocket();
        ReflectionHelpers.setField(handler,"socket",owner);
        ReflectionHelpers.setField(handler,"running",true);
        java.net.DatagramPacket packet=ReflectionHelpers.getField(handler,"receivePacket");
        java.nio.ByteBuffer data=ReflectionHelpers.getField(handler,"receiveData");
        packet.setAddress(java.net.InetAddress.getByName("127.0.0.1"));packet.setLength(64);
        java.lang.reflect.Method receive=handler.getClass().getDeclaredMethod("handleRequest",byte.class,int.class);
        receive.setAccessible(true);
        try {
            data.clear();data.put((byte)14).putInt(0).putInt(0).putInt(1164).putInt(655).putInt(1366).putInt(768);data.position(1);
            receive.invoke(handler,(byte)14,7946);advance(0);
            assertEquals(1,accepted.size());assertNotNull(accepted.get(0));
            data.position(1);receive.invoke(handler,(byte)14,7945);advance(0);assertEquals(1,accepted.size());
            packet.setAddress(java.net.InetAddress.getByName("192.0.2.1"));
            data.position(1);receive.invoke(handler,(byte)14,7946);advance(0);assertEquals(1,accepted.size());
            packet.setAddress(java.net.InetAddress.getByName("127.0.0.1"));packet.setLength(16);
            data.position(1);receive.invoke(handler,(byte)14,7946);advance(0);assertEquals(1,accepted.size());
            packet.setLength(64);data.putInt(9,Integer.MAX_VALUE);
            data.position(1);receive.invoke(handler,(byte)14,7946);advance(0);assertEquals(1,accepted.size());
            for(int index=1;index<25;index++)data.put(index,(byte)0);
            data.position(1);receive.invoke(handler,(byte)14,7946);advance(0);
            assertEquals(2,accepted.size());assertNull(accepted.get(1));
            ReflectionHelpers.setField(handler,"running",false);
            data.position(1);receive.invoke(handler,(byte)14,7946);advance(0);assertEquals(2,accepted.size());
        } finally { owner.close(); }
    }
    @Test public void staleProgramGeometryCannotReplaceTheCurrentDisplayAndResetClearsIt() {
        android.graphics.Point dimensions=ReflectionHelpers.getField(view,"p");dimensions.set(1366,768);
        ProgramViewport current=ProgramViewport.create(0,0,1164,655,1366,768);
        view.setProgramViewport(current);
        view.setProgramViewport(ProgramViewport.create(0,0,800,600,1920,1080));
        assertSame(current,ReflectionHelpers.getField(view,"programViewport"));
        view.setProgramViewport(null);
        assertNull(ReflectionHelpers.getField(view,"programViewport"));
    }
    @Test public void activeDisplayFitsTheClientAndMouseUsesExactlyTheNativeViewportEvenAfterZoom() {
        Prefs prefs=new Prefs(activity);
        prefs.displayResolutionMode.put("custom");prefs.displayResolutionCustom.put("1366x768");
        prefs.displayStretch.put(false);prefs.adjustResolution.put(false);
        LorieViewRuntimeApi.LorieHost host=(LorieViewRuntimeApi.LorieHost)Proxy.newProxyInstance(
            getClass().getClassLoader(),new Class[]{LorieViewRuntimeApi.LorieHost.class},(proxy,method,args)->{
                switch(method.getName()) {
                    case "getActivity":return activity;
                    case "getLorieView":return view;
                    case "getX11Prefs":return prefs;
                    case "isActiveX11Display":return true;
                    default:if(method.getReturnType()==boolean.class)return false;return null;
                }
            });
        view.setLorieHost(host);
        view.measure(android.view.View.MeasureSpec.makeMeasureSpec(3200,android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(1440,android.view.View.MeasureSpec.EXACTLY));
        view.layout(0,0,3200,1440);
        TouchInputHandler input=ordinaryHandler();
        try {
            view.setCallback((w,h,rw,rh)->{input.handleHostSizeChanged(w,h);input.handleClientSizeChanged(rw,rh);});
            view.setProgramViewport(ProgramViewport.create(0,0,1164,655,1366,768));
            for(int zoom:new int[]{100,200,100}) {
                if(zoom==200)view.adjustRendererZoom(100);else view.resetRendererZoom();
                assertEquals(100,Surface.zoom); // No second, native crop hidden from input mapping.
                assertEquals(view.screenInfo.offsetX,Surface.viewport[0]);
                assertEquals(view.screenInfo.imageWidth,Surface.viewport[2]);
                surface.events.clear();
                MotionEvent event=event(MotionEvent.ACTION_HOVER_MOVE,InputDevice.SOURCE_MOUSE,0);
                event.setLocation(1600,720);
                try {input.handleTouchEvent(view,view,event);}finally{event.recycle();}
                Event moved=surface.events.get(surface.events.size()-1);
                assertEquals(582,moved.x,1);assertEquals(327.5,moved.y,1);
            }
            view.setProgramViewport(null);
            assertEquals(2561,view.screenInfo.imageWidth);
            assertEquals(1440,view.screenInfo.imageHeight);
        } finally {input.dispose();view.clearCallback();view.setLorieHost(null);}
    }
}
