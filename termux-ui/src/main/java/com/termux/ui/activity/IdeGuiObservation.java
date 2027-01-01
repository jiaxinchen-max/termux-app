package com.termux.ui.activity;

import android.os.Handler;
import android.os.SystemClock;
import com.termux.ui.ide.agent.IdeGuiToolError;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import org.json.JSONObject;

/** Bounded, read-only observation. Pixel changes never acknowledge application input handling. */
final class IdeGuiObservation {
    private static final long MIN_MS=500, QUIET_MS=250, LIMIT_MS=2500, POLL_MS=150;

    static CompletableFuture<JSONObject> after(Handler handler, JSONObject action, String baseline,
            Supplier<CompletableFuture<JSONObject>> capture, BooleanSupplier cancelled) {
        return after(handler,action,baseline,capture,cancelled,"ide_screenshot","ide_logs");
    }

    static CompletableFuture<JSONObject> after(Handler handler, JSONObject action, String baseline,
            Supplier<CompletableFuture<JSONObject>> capture, BooleanSupplier cancelled, String screenshot, String logs) {
        CompletableFuture<JSONObject> result=new CompletableFuture<>();
        long start=SystemClock.uptimeMillis();
        handler.post(new Runnable() {
            String previous=baseline;
            boolean changed;
            long lastChange=start;
            int samples;
            void finish(JSONObject image, Throwable error) {
                try {
                    if(image!=null) {
                        java.util.Iterator<String> keys=image.keys();
                        while(keys.hasNext()){String key=keys.next();action.put(key,image.get(key));}
                    }
                    long now=SystemClock.uptimeMillis();
                    JSONObject observation=new JSONObject().put("state",error!=null?"unavailable":changed?"pixels_changed":"no_change_observed")
                        .put("application_acknowledged",false).put("elapsed_ms",now-start).put("samples",samples)
                        .put("settled",error==null&&changed&&now-lastChange>=QUIET_MS);
                    if(error!=null) {
                        Throwable cause=IdeGuiToolError.cause(error);
                        action.put("screenshot_error",String.valueOf(cause.getMessage()));
                        observation.put("error_code",cause instanceof IdeGuiToolError?((IdeGuiToolError)cause).code:"capture_failed");
                    }
                    action.put("observation",observation).put("recovery",
                        "画面变化不代表应用确认。结果未确认时先 "+screenshot+" 只读观察，必要时 "+logs+"；不要直接重放文字或点击。");
                    result.complete(action);
                }catch(Exception failure){result.completeExceptionally(failure);}
            }
            @Override public void run() {
                if(result.isDone())return;
                if(cancelled.getAsBoolean()) {finish(null,new IdeGuiToolError("observation_cancelled","观察已取消，动作可能已经发送","重新截图，禁止直接重放"));return;}
                try {
                    capture.get().whenComplete((image,error)->handler.post(()->{
                        if(result.isDone())return;
                        if(cancelled.getAsBoolean()){finish(null,new IdeGuiToolError("observation_cancelled","观察已取消","重新截图，禁止直接重放"));return;}
                        if(error!=null){finish(null,error);return;}
                        samples++;
                        String digest=image.optString("pixel_digest");
                        if(digest.isEmpty()){finish(null,new IllegalStateException("截图缺少像素摘要"));return;}
                        long now=SystemClock.uptimeMillis();
                        if(!digest.equals(previous)){lastChange=now;previous=digest;}
                        if(!digest.equals(baseline))changed=true;
                        if(now-start>=LIMIT_MS || changed&&now-start>=MIN_MS&&now-lastChange>=QUIET_MS)finish(image,null);
                        else handler.postDelayed(this,POLL_MS);
                    }));
                }catch(Exception error){finish(null,error);}
            }
        });
        return result;
    }
}
