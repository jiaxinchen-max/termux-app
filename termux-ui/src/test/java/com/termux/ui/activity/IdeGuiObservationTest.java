package com.termux.ui.activity;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import com.termux.ui.ide.agent.IdeGuiToolError;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28) @LooperMode(LooperMode.Mode.PAUSED)
public class IdeGuiObservationTest {
    private final Handler handler=new Handler(Looper.getMainLooper());
    private JSONObject action()throws Exception{return new JSONObject().put("action_id","once").put("submitted",true).put("completed",true).put("steps_sent",1);}
    private CompletableFuture<JSONObject> frame(String digest) {
        try{return CompletableFuture.completedFuture(new JSONObject().put("pixel_digest",digest).put("width",524).put("height",1000).put("frame_id",digest));}
        catch(Exception error){throw new AssertionError(error);}
    }
    @Test public void delayedTextIsSentOnceWhileReadOnlyObservationWaitsForPixels()throws Exception {
        AtomicInteger sends=new AtomicInteger(),captures=new AtomicInteger();
        IdeGuiInput.Sink sink=new IdeGuiInput.Sink(){
            public boolean valid(){return true;}public void move(float x,float y){}public void button(int b,boolean d){}
            public void scroll(float x,float y){}public void touch(int a,int x,int y){}public void key(int k,boolean d){}
            public void viewport(String m,float x,float y){}public void close(){}
            public void text(String text){assertEquals("mean(L1)",text);sends.incrementAndGet();}
        };
        IdeGuiInput.Command command=new IdeGuiInput.Command();command.action="text";command.text="mean(L1)";
        long start=SystemClock.uptimeMillis();
        CompletableFuture<JSONObject> result=IdeGuiInput.run(handler,command,sink,()->false).thenCompose(action->
            IdeGuiObservation.after(handler,action,"blank",()->{captures.incrementAndGet();return frame(SystemClock.uptimeMillis()-start<600?"blank":"mean(L1)");},()->false));
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500));assertFalse(result.isDone());assertEquals(1,sends.get());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
        JSONObject out=result.get(),observation=out.getJSONObject("observation");
        assertEquals(1,sends.get());assertTrue(captures.get()>2);assertTrue(out.getBoolean("completed"));
        assertEquals("pixels_changed",observation.getString("state"));assertTrue(observation.getBoolean("settled"));
        assertFalse(observation.getBoolean("application_acknowledged"));assertEquals("mean(L1)",out.getString("frame_id"));
        assertEquals(524,out.getInt("width"));assertEquals(1000,out.getInt("height"));
    }
    @Test public void unchangedAndAnimatedViewsStopAtBoundWithoutPretendingAcknowledgment()throws Exception {
        for(boolean animated:new boolean[]{false,true}) {
            AtomicInteger captures=new AtomicInteger();
            CompletableFuture<JSONObject> result=IdeGuiObservation.after(handler,action(),"old",()->frame(animated?"frame-"+captures.incrementAndGet():"old"),()->false);
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2));assertFalse(result.isDone());
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
            JSONObject observation=result.get().getJSONObject("observation");
            assertEquals(animated?"pixels_changed":"no_change_observed",observation.getString("state"));
            assertFalse(observation.getBoolean("settled"));assertFalse(observation.getBoolean("application_acknowledged"));
            assertTrue(observation.getLong("elapsed_ms")>=2500);assertTrue(observation.getLong("elapsed_ms")<=2700);
        }
    }
    @Test public void captureFailureRetainsCompletedActionAndGivesSafeRecovery()throws Exception {
        AtomicInteger captures=new AtomicInteger();
        CompletableFuture<JSONObject> result=IdeGuiObservation.after(handler,action(),"before",()->{
            captures.incrementAndGet();CompletableFuture<JSONObject> failed=new CompletableFuture<>();
            failed.completeExceptionally(new IdeGuiToolError("panel_hidden","hidden","重新截图"));return failed;
        },()->false);
        shadowOf(Looper.getMainLooper()).idle();JSONObject out=result.get();
        assertEquals(1,captures.get());assertEquals("once",out.getString("action_id"));assertTrue(out.getBoolean("submitted"));
        assertTrue(out.getBoolean("completed"));assertEquals(1,out.getInt("steps_sent"));
        assertEquals("panel_hidden",out.getJSONObject("observation").getString("error_code"));assertTrue(out.has("screenshot_error"));
    }
    @Test public void cancellationDiscardsInFlightFrameAndStopsFurtherCaptures()throws Exception {
        AtomicBoolean cancel=new AtomicBoolean();AtomicInteger captures=new AtomicInteger();
        CompletableFuture<JSONObject> copy=new CompletableFuture<>();
        CompletableFuture<JSONObject> result=IdeGuiObservation.after(handler,action(),"before",()->{captures.incrementAndGet();return copy;},cancel::get);
        shadowOf(Looper.getMainLooper()).idle();cancel.set(true);copy.complete(frame("after").get());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3));JSONObject out=result.get();
        assertTrue(out.getBoolean("submitted"));assertFalse(out.has("frame_id"));assertEquals(1,captures.get());
        assertEquals("observation_cancelled",out.getJSONObject("observation").getString("error_code"));
    }
}
