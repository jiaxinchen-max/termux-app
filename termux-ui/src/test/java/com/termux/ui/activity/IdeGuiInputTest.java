package com.termux.ui.activity;

import android.os.Handler;
import android.os.Looper;
import com.termux.x11.X11FrameGeometry;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28) @LooperMode(LooperMode.Mode.PAUSED)
public class IdeGuiInputTest {
    private final X11FrameGeometry geometry=new X11FrameGeometry(1000,800,1600,900,0,119,1000,563,1);
    private IdeGuiInput.Command parse(String json)throws Exception{return IdeGuiInput.parse(new JSONObject(json),geometry,500,400);}
    private static final class Sink implements IdeGuiInput.Sink {
        final List<String> events=new ArrayList<>();boolean valid=true,closed;Set<Integer> keys=new LinkedHashSet<>(),buttons=new LinkedHashSet<>();boolean contact;
        public boolean valid(){return valid&&!closed;}
        public void move(float x,float y){events.add("move");}public void button(int b,boolean down){events.add("button:"+b+":"+down);if(down)buttons.add(b);else buttons.remove(b);}
        public void scroll(float x,float y){events.add("scroll:"+x+":"+y);}public void touch(int a,int x,int y){events.add("touch:"+a);contact=a!=20;}
        public void text(String text){events.add("text:"+text);}public void key(int k,boolean down){events.add("key:"+k+":"+down);if(down)keys.add(k);else keys.remove(k);}
        public void viewport(String mode,float x,float y){events.add("viewport:"+mode);valid=false;}
        public void close(){if(closed)return;closed=true;for(int k:new ArrayList<>(keys))key(k,false);for(int b:new ArrayList<>(buttons))button(b,false);if(contact)touch(20,0,0);}
    }
    private CompletableFuture<JSONObject> run(String json,Sink sink,AtomicBoolean cancel)throws Exception {
        return IdeGuiInput.run(new Handler(Looper.getMainLooper()),parse(json),sink,cancel::get);
    }
    @Test public void finalImageScaleLetterboxAndNativePanMapToGuest() {
        assertArrayEquals(new float[]{800,449.2f},geometry.point(250,200,500,400),.1f);
        X11FrameGeometry nativePan=new X11FrameGeometry(500,400,1600,900,-240,-100,1600,900,2);
        assertArrayEquals(new float[]{490,300},nativePan.point(125,100,250,200),.001f);
        for(int[] point:new int[][]{{250,0},{500,200},{-1,200},{250,399}})
            assertThrows(IllegalArgumentException.class,()->geometry.point(point[0],point[1],500,400));
        assertFalse(geometry.same(new X11FrameGeometry(1000,800,1600,900,0,119,1000,563,2)));
    }
    @Test public void malformedArgumentsFailBeforeSendingAnyEvent() {
        for(String json:Arrays.asList(
            "{action:'click',x:2,y:0}","{action:'click',x:2.3,y:200}","{action:'click',x:'2',y:200}",
            "{action:'drag',x:2,y:200,to_x:0,to_y:0}","{action:'click',x:2,y:200,duration_ms:0}",
            "{action:'double_click',x:2,y:200,button:'right'}","{action:'text',text:'ok',x:2}",
            "{action:'key',key:'LaunchApp'}","{action:'key',key:'a',modifiers:['Ctrl','Ctrl']}",
            "{action:'viewport',mode:'fit',delta_x:2}","{action:'scroll',x:2,y:200}","{action:'unknown'}"))
            assertThrows(json,Exception.class,()->parse(json));
        assertThrows(Exception.class,()->IdeGuiInput.parse(new JSONObject().put("action","text").put("text","\ud800"),geometry,500,400));
    }
    @Test public void dragIsContinuousAndDoesNotBlockMainLooper()throws Exception {
        Sink sink=new Sink();CompletableFuture<JSONObject> result=run("{action:'drag',x:100,y:100,to_x:400,to_y:300,duration_ms:300}",sink,new AtomicBoolean());
        shadowOf(Looper.getMainLooper()).idle();assertFalse(result.isDone());assertTrue(sink.buttons.contains(1));
        AtomicBoolean responsive=new AtomicBoolean();new Handler(Looper.getMainLooper()).post(()->responsive.set(true));shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150));
        assertTrue(responsive.get());assertTrue(sink.events.size()>5);assertFalse(result.isDone());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200));assertTrue(result.get().getBoolean("completed"));assertTrue(sink.buttons.isEmpty());
    }
    @Test public void cancellationAndManualInterruptionReleaseOnlyThisGesture()throws Exception {
        for(boolean manual:new boolean[]{false,true}) {
            Sink sink=new Sink();AtomicBoolean cancel=new AtomicBoolean();CompletableFuture<JSONObject> result=run("{action:'touch_swipe',x:100,y:100,to_x:400,to_y:300,duration_ms:1000}",sink,cancel);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));assertTrue(sink.contact);
            if(manual)sink.valid=false;else cancel.set(true);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20));assertEquals("cancelled",result.get().getString("state"));assertFalse(sink.contact);
            int size=sink.events.size();shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));assertEquals(size,sink.events.size());
            assertFalse(sink.events.stream().anyMatch(e->e.startsWith("button:")));
        }
    }
    @Test public void doubleClickKeyOrderUnicodeAndViewportComplete()throws Exception {
        Sink click=new Sink();CompletableFuture<JSONObject> result=run("{action:'double_click',x:100,y:200}",click,new AtomicBoolean());shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400));assertTrue(result.get().getBoolean("completed"));
        assertEquals(Arrays.asList("move","button:1:true","button:1:false","button:1:true","button:1:false"),click.events);
        Sink key=new Sink();result=run("{action:'key',key:'a',modifiers:['Ctrl','Shift']}",key,new AtomicBoolean());shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150));assertTrue(result.get().getBoolean("completed"));
        assertEquals(Arrays.asList("key:113:true","key:59:true","key:29:true","key:29:false","key:59:false","key:113:false"),key.events);
        Sink text=new Sink();result=run("{action:'text',text:'中文 😀'}",text,new AtomicBoolean());shadowOf(Looper.getMainLooper()).idle();assertTrue(result.get().getBoolean("completed"));assertEquals("text:中文 😀",text.events.get(0));
        Sink viewport=new Sink();result=run("{action:'viewport',mode:'fit'}",viewport,new AtomicBoolean());shadowOf(Looper.getMainLooper()).idle();assertTrue(result.get().getBoolean("completed"));
    }
}
