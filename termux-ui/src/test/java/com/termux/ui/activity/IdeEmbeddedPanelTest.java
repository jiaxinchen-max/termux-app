package com.termux.ui.activity;

import android.app.Activity;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import com.termux.ui.R;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30)
public class IdeEmbeddedPanelTest {
    private void layout(View view, int width, int height) {
        view.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
        view.layout(0,0,width,height);
    }
    @Test public void programAdaptsAtAvailableWidthAndLegacyRunRemainsBelowEditor() {
        try(ActivityController<Activity> c=Robolectric.buildActivity(Activity.class).setup().visible()) {
            Activity a=c.get();a.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            LinearLayout parent=new LinearLayout(a);parent.setOrientation(LinearLayout.VERTICAL);
            View code=new View(a);parent.addView(code,new LinearLayout.LayoutParams(-1,0,1));
            IdeLogDock dock=new IdeLogDock(a,code,()->{},()->{});
            parent.addView(dock.dividerView);parent.addView(dock,new LinearLayout.LayoutParams(-1,0,1));a.setContentView(parent);
            int threshold=Math.round(720*a.getResources().getDisplayMetrics().density);
            layout(parent,threshold,800);dock.show(true,false,false,false,true);dock.adapt(threshold);layout(parent,threshold,800);
            assertEquals(LinearLayout.HORIZONTAL,parent.getOrientation());assertTrue(code.getWidth()>0);assertTrue(dock.getWidth()>0);
            dock.adapt(threshold-1);assertEquals(LinearLayout.VERTICAL,parent.getOrientation());
            dock.adapt(threshold);assertEquals(LinearLayout.HORIZONTAL,parent.getOrientation());
            dock.show(true,true,true,false);assertEquals(LinearLayout.VERTICAL,parent.getOrientation());assertEquals(View.VISIBLE,dock.clear.getVisibility());
            dock.show(false,false,false,false);assertEquals(View.GONE,dock.dividerView.getVisibility());assertEquals(View.VISIBLE,code.getVisibility());
        }
    }
    @Test public void dragPersistsIndependentProgramWidthAcrossRecreation() {
        try(ActivityController<Activity> c=Robolectric.buildActivity(Activity.class).setup().visible()) {
            Activity a=c.get();a.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            LinearLayout parent=new LinearLayout(a);View code=new View(a);parent.addView(code,new LinearLayout.LayoutParams(-1,0,1));
            IdeLogDock dock=new IdeLogDock(a,code,()->{},()->{});parent.addView(dock.dividerView);parent.addView(dock,new LinearLayout.LayoutParams(-1,0,1));a.setContentView(parent);
            int width=Math.round(1000*a.getResources().getDisplayMetrics().density);layout(parent,width,800);dock.show(true,false,false,false,true);dock.adapt(width);layout(parent,width,800);
            float before=dock.getWidth()/(float)width;
            for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_MOVE,MotionEvent.ACTION_UP}) {
                MotionEvent e=MotionEvent.obtain(0,1,action,action==MotionEvent.ACTION_DOWN?500:400,10,0);dock.dividerView.dispatchTouchEvent(e);e.recycle();
            }
            float saved=a.getSharedPreferences("termux_ide",0).getFloat("program_pane_width",0);
            assertTrue(saved>before);assertEquals(.4f,a.getSharedPreferences("termux_ide",0).getFloat("program_pane_height",.4f),0);
            parent.removeView(dock);IdeLogDock restored=new IdeLogDock(a,code,()->{},()->{});parent.addView(restored,new LinearLayout.LayoutParams(-1,0,1));
            restored.show(true,false,false,false,true);restored.adapt(width);layout(parent,width,800);
            assertEquals(saved/(1-saved),((LinearLayout.LayoutParams)restored.getLayoutParams()).weight,.001f);
        }
    }
    @Test public void imePansOnlyPresentationAndPreservesNavigationUntilExplicitKeyboardRequest() {
        try(ActivityController<Activity> c=Robolectric.buildActivity(Activity.class).setup().visible()) {
            Activity a=c.get();FrameLayout root=new FrameLayout(a),layer=new FrameLayout(a);View input=new View(a);
            layer.addView(input,new FrameLayout.LayoutParams(400,800));root.addView(layer,new FrameLayout.LayoutParams(400,800));a.setContentView(root);layout(root,400,800);
            int[] origin=new int[2];input.getLocationOnScreen(origin);int safeBottom=origin[1]+500;
            Rect[] anchor={new Rect(20,700,21,720)};
            try(IdeImeController ime=new IdeImeController(a,root,focus->anchor[0])) {
                ime.layer(layer);ime.apply(input,300,origin[1],safeBottom);assertEquals(-240,layer.getTranslationY(),0);
                assertEquals(800,layer.getMeasuredHeight());assertEquals(800,input.getMeasuredHeight());
                ime.apply(input,300,origin[1],safeBottom);assertEquals(-240,layer.getTranslationY(),0);
                anchor[0]=null;ime.apply(input,300,origin[1],safeBottom);assertEquals(-240,layer.getTranslationY(),0);
                MotionEvent down=MotionEvent.obtain(0,0,0,10,700,0),move=MotionEvent.obtain(0,1,2,10,500,0);ime.touch(down);ime.touch(move);down.recycle();move.recycle();
                anchor[0]=new Rect(20,500,21,520);ime.apply(input,300,origin[1],safeBottom);assertEquals(-240,layer.getTranslationY(),0);
                input.setTag(R.id.ide_ime_request,new Object());ime.apply(input,300,origin[1],safeBottom);assertEquals(-40,layer.getTranslationY(),0);
                ime.apply(input,0,0,800);assertEquals(0,layer.getTranslationY(),0);assertEquals(800,input.getMeasuredHeight());
                assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING,a.getWindow().getAttributes().softInputMode & WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST);
            }
            assertEquals(0,layer.getTranslationY(),0);
        }
    }
    @Test public void agentComposerDoesNotReserveItsOwnHeightAsKeyboardPadding(){
        try(ActivityController<Activity> c=Robolectric.buildActivity(Activity.class).setup().visible()){
            Activity a=c.get();FrameLayout root=new FrameLayout(a),layer=new FrameLayout(a),composer=new FrameLayout(a);
            composer.setId(R.id.ide_agent_composer);android.widget.EditText input=new android.widget.EditText(a);input.setId(R.id.ide_agent_prompt);
            composer.addView(input,new FrameLayout.LayoutParams(-1,100));layer.addView(composer,new FrameLayout.LayoutParams(-1,160,android.view.Gravity.BOTTOM));root.addView(layer,new FrameLayout.LayoutParams(400,800));a.setContentView(root);layout(root,400,800);
            int[] origin=new int[2];root.getLocationOnScreen(origin);int safeBottom=origin[1]+500;
            try(IdeImeController ime=new IdeImeController(a,root,focus->null)){
                ime.layer(layer);float translated=0;
                for(int i=0;i<4;i++){ime.apply(input,300,origin[1],safeBottom);int[] position=new int[2];composer.getLocationOnScreen(position);
                    int gap=safeBottom-position[1]-composer.getHeight();assertTrue("Unexpected blank keyboard band: "+gap,gap>=0&&gap<=Math.ceil(8*a.getResources().getDisplayMetrics().density)+1);
                    assertEquals(800,layer.getMeasuredHeight());if(i>0)assertEquals(translated,layer.getTranslationY(),0);translated=layer.getTranslationY();
                }
                ime.apply(input,0,origin[1],origin[1]+800);assertEquals(0,layer.getTranslationY(),0);
            }
        }
    }
    @Test public void hidingInputReleasesHardwareScanCodesAndContactsWithoutReplayingText() {
        java.util.List<String> sent=new java.util.ArrayList<>();
        com.termux.x11.input.InputStub stub=(com.termux.x11.input.InputStub)java.lang.reflect.Proxy.newProxyInstance(
            getClass().getClassLoader(),new Class<?>[]{com.termux.x11.input.InputStub.class},(proxy,method,args)->{
                if(method.getName().equals("sendKeyEvent")||method.getName().equals("sendTouchEvent"))sent.add(method.getName()+java.util.Arrays.toString(args));
                return method.getReturnType()==boolean.class?true:null;
            });
        com.termux.x11.input.InputEventSender sender=new com.termux.x11.input.InputEventSender(stub);sender.preferScancodes=true;
        sender.sendKeyEvent(new android.view.KeyEvent(1,1,android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_CTRL_LEFT,0,android.view.KeyEvent.META_CTRL_ON,1,29));
        sender.sendKeyEvent(new android.view.KeyEvent(1,1,android.view.KeyEvent.ACTION_DOWN,android.view.KeyEvent.KEYCODE_A,0,android.view.KeyEvent.META_CTRL_ON,1,30));
        com.termux.x11.input.RenderData data=new com.termux.x11.input.RenderData();data.screenWidth=100;data.screenHeight=100;data.viewportWidth=100;data.viewportHeight=100;
        MotionEvent touch=MotionEvent.obtain(1,1,MotionEvent.ACTION_DOWN,45,67,0);sender.sendTouchEvent(touch,data);touch.recycle();
        sent.clear();sender.releaseInput();
        assertTrue(sent.contains("sendKeyEvent[29, 113, false]"));assertTrue(sent.contains("sendKeyEvent[30, 29, false]"));
        assertTrue(sent.contains("sendTouchEvent[20, 0, 45, 67]"));assertEquals(3,sent.size());
        sent.clear();sender.releaseInput();assertTrue(sent.isEmpty());
        sender.sendCursorMove(45,67,false);assertEquals(45,sender.knownPointerPosition().x,0);
        sender.sendCursorMove(2,3,true);assertNull(sender.knownPointerPosition());
    }
    @Test public void scrolledAndFittedCanvasUseTheExistingGuestInputTransform() {
        com.termux.x11.EmbeddedViewport pane=new com.termux.x11.EmbeddedViewport();pane.source(1200,900);pane.resize(300,200);pane.scroll(900,700);
        com.termux.x11.input.RenderData input=new com.termux.x11.input.RenderData();input.screenWidth=1200;input.screenHeight=900;
        input.viewportOffsetX=pane.left();input.viewportOffsetY=pane.top();input.viewportWidth=pane.drawWidth();input.viewportHeight=pane.drawHeight();
        assertEquals(900,input.mapScreenX(0),0);assertEquals(1200,input.mapScreenX(300),0);
        assertEquals(700,input.mapScreenY(0),0);assertEquals(900,input.mapScreenY(200),0);
        pane.fit=true;pane.resize(300,200);input.viewportOffsetX=pane.left();input.viewportOffsetY=pane.top();input.viewportWidth=pane.drawWidth();input.viewportHeight=pane.drawHeight();
        assertEquals(0,input.mapScreenX(pane.left()),0);assertEquals(1200,input.mapScreenX(pane.left()+pane.drawWidth()),0);
        assertEquals(900,input.mapScreenY(pane.top()+pane.drawHeight()),0);
    }

}
