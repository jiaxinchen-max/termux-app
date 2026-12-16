package com.termux.ui.activity;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.FrameLayout;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.x11.X11SessionView;
import com.termux.x11.X11Automation;
import com.termux.x11.X11FrameGeometry;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.Assert.*;

/** Candidate input stack against an externally started GTK/Qt receiver, in the isolated test app. */
@RunWith(AndroidJUnit4.class)
public class IdeGuiInputDeviceTest {
    private IdeLinuxGraphicsView graphics;
    private final Handler main=new Handler(Looper.getMainLooper());
    private ActivityScenario<IdeActivity> scenario;
    @Test public void realGuestReceivesCompleteGesturesAndText()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        try(ActivityScenario<IdeActivity> activity=ActivityScenario.launch(new Intent(context,IdeActivity.class))) {
            scenario=activity;
            activity.onActivity(a->{graphics=new IdeLinuxGraphicsView(a);graphics.geometry("800x600");a.setContentView(graphics);graphics.display.bind(a,"800x600",new X11SessionView.Listener(){});graphics.display.onHostResume();});
            awaitFrame();
            action("{action:'click'}",120,70,null); // Count button
            action("{action:'click'}",200,180,null); // Text field
            action("{action:'text',text:'Agent 中文 😀'}",0,0,null);
            action("{action:'key',key:'a',modifiers:['Ctrl']}",0,0,null);
            action("{action:'text',text:'Verified 中文'}",0,0,null);
            action("{action:'double_click'}",150,380,null);
            action("{action:'click',button:'right'}",170,380,null);
            action("{action:'click',button:'middle'}",190,380,null);
            action("{action:'drag',duration_ms:300}",200,400,new int[]{500,450});
            action("{action:'scroll',delta_y:2,delta_x:1}",400,400,null);
            action("{action:'touch_tap',duration_ms:700}",400,400,null);
            action("{action:'touch_swipe',duration_ms:300}",250,400,new int[]{500,450});
            action("{action:'click'}",650,180,null);
            action("{action:'key',key:'Escape'}",0,0,null);
            AtomicReference<X11SessionView.AutomationFrame> old=new AtomicReference<>();activity.onActivity(a->{old.set(graphics.display.automationFrame());graphics.setFit(false);});
            SystemClock.sleep(200);activity.onActivity(a->assertFalse("Old frame survived viewport change",old.get().current()));
            activity.onActivity(a->graphics.setLayoutParams(new FrameLayout.LayoutParams(480,360)));awaitFrame();
            action("{action:'viewport',mode:'pan',delta_x:200,delta_y:120}",0,0,null);awaitFrame();
            action("{action:'click'}",650,180,null);
            action("{action:'key',key:'Escape'}",0,0,null);
            action("{action:'drag',duration_ms:1000}",250,400,new int[]{500,450},true);
            action("{action:'viewport',mode:'fit'}",0,0,null);awaitFrame();
            action("{action:'click'}",120,70,null);
            activity.onActivity(a->{graphics.setLayoutParams(new FrameLayout.LayoutParams(-1,-1));graphics.setFit(true);});awaitFrame();
            CompletableFuture<Bitmap> capture=new CompletableFuture<>();activity.onActivity(a->graphics.display.captureFrame(640).whenComplete((b,e)->{if(e!=null)capture.completeExceptionally(e);else capture.complete(b);}));
            Bitmap bitmap=capture.get(10,TimeUnit.SECONDS);File out=new File(context.getExternalFilesDir(null),"gui-input");assertTrue(out.isDirectory()||out.mkdirs());
            try(FileOutputStream stream=new FileOutputStream(new File(out,"after-input.png"))){assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,stream));}finally{bitmap.recycle();}
        }finally{if(graphics!=null)InstrumentationRegistry.getInstrumentation().runOnMainSync(()->graphics.display.unbind());}
    }
    private void awaitFrame()throws Exception {
        long end=SystemClock.uptimeMillis()+15000;AtomicReference<Exception> last=new AtomicReference<>();
        while(SystemClock.uptimeMillis()<end){AtomicReference<Boolean> ready=new AtomicReference<>(false);scenario.onActivity(a->{try{graphics.display.automationFrame();ready.set(true);}catch(Exception e){last.set(e);}});if(ready.get()){SystemClock.sleep(300);return;}SystemClock.sleep(100);}
        throw new AssertionError("X11 fixture did not connect",last.get());
    }
    private void action(String json,int guestX,int guestY,int[] to)throws Exception {
        action(json,guestX,guestY,to,false);
    }
    private void action(String json,int guestX,int guestY,int[] to,boolean stop)throws Exception {
        AtomicBoolean cancelled=new AtomicBoolean();
        CompletableFuture<JSONObject> result=new CompletableFuture<>();scenario.onActivity(a->{
            try{
                X11SessionView.AutomationFrame frame=graphics.display.automationFrame();X11FrameGeometry g=frame.geometry;
                JSONObject args=new JSONObject(json);boolean pointer=java.util.Arrays.asList("click","double_click","drag","scroll","touch_tap","touch_swipe").contains(args.getString("action"));
                if(pointer){args.put("x",Math.round(g.left+guestX*g.drawWidth/(float)g.sourceWidth));args.put("y",Math.round(g.top+guestY*g.drawHeight/(float)g.sourceHeight));}
                if(to!=null){args.put("to_x",Math.round(g.left+to[0]*g.drawWidth/(float)g.sourceWidth));args.put("to_y",Math.round(g.top+to[1]*g.drawHeight/(float)g.sourceHeight));}
                IdeGuiInput.Command c=IdeGuiInput.parse(args,g,g.width,g.height);X11Automation lease=graphics.display.beginAutomation(frame);
                IdeGuiInput.Sink sink=new IdeGuiInput.Sink(){
                    public boolean valid(){return lease.valid();}public void move(float x,float y){lease.move(x,y);}public void button(int b,boolean down){lease.button(b,down);}
                    public void scroll(float x,float y){lease.scroll(x,y);}public void touch(int action,int x,int y){lease.touch(action,x,y);}
                    public void key(int key,boolean down){lease.key(key,down);}public void text(String text){lease.text(text);}
                    public void viewport(String mode,float x,float y){lease.close();graphics.agentViewport(mode,x,y);}public void close(){lease.close();}
                };
                IdeGuiInput.run(main,c,sink,cancelled::get).whenComplete((v,e)->{if(e!=null)result.completeExceptionally(e);else result.complete(v);});
                if(stop)main.postDelayed(()->cancelled.set(true),100);
            }catch(Exception e){result.completeExceptionally(e);}
        });
        JSONObject value=result.get(8,TimeUnit.SECONDS);assertEquals(value.toString(),!stop,value.getBoolean("completed"));SystemClock.sleep(150);
    }
}
