package com.termux.ui.activity;

import android.os.Handler;
import android.os.SystemClock;
import android.view.KeyEvent;
import com.termux.x11.X11Automation;
import com.termux.x11.X11RootGeometry;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

/** Strict protocol and asynchronous complete gestures; no Android focus or Activity key dispatch. */
final class IdeGuiInput {
    interface Sink extends AutoCloseable {
        boolean valid();
        void move(float x,float y);void button(int button,boolean down);void scroll(float dx,float dy);
        void touch(int action,int x,int y);void text(String text);void key(int code,boolean down);
        void close();
    }
    static final class Command {
        String action,text;int button=1,duration=100;int[] keys=new int[0];
        float x,y,toX,toY,dx,dy;
    }
    private static int integer(JSONObject args,String name,int min,int max,int fallback) throws Exception {
        if(!args.has(name)){if(fallback!=Integer.MIN_VALUE)return fallback;throw new IllegalArgumentException("缺少参数："+name);}
        Object value=args.get(name);
        if(!(value instanceof Number))throw new IllegalArgumentException("参数应为整数："+name);
        double number=((Number)value).doubleValue();
        if(!Double.isFinite(number)||number!=Math.rint(number)||number<min||number>max)throw new IllegalArgumentException("参数超出范围："+name);
        return (int)number;
    }
    private static String string(JSONObject args,String name) throws Exception {
        Object value=args.get(name);if(!(value instanceof String))throw new IllegalArgumentException("参数应为字符串："+name);return (String)value;
    }
    static Command parse(JSONObject args,X11RootGeometry geometry,int imageWidth,int imageHeight) throws Exception {
        Command c=new Command();c.action=string(args,"action");
        Set<String> allowed=new HashSet<>(Arrays.asList("action","frame_id"));
        boolean position=Arrays.asList("move","click","double_click","drag","scroll","touch_tap","touch_swipe").contains(c.action);
        if(position) {
            allowed.addAll(Arrays.asList("x","y"));
            float[] p=geometry.point(integer(args,"x",0,Integer.MAX_VALUE,Integer.MIN_VALUE),integer(args,"y",0,Integer.MAX_VALUE,Integer.MIN_VALUE),imageWidth,imageHeight);c.x=p[0];c.y=p[1];
        }
        if(Arrays.asList("click","double_click","drag").contains(c.action)) {
            allowed.add("button");String button=args.has("button")?string(args,"button"):"left";
            c.button=Arrays.asList("left","middle","right").indexOf(button)+1;
            if(c.button==0||"double_click".equals(c.action)&&c.button!=1)throw new IllegalArgumentException("鼠标按钮无效，双击仅支持 left");
        }
        if(Arrays.asList("drag","touch_swipe").contains(c.action)) {
            allowed.addAll(Arrays.asList("to_x","to_y"));
            float[] p=geometry.point(integer(args,"to_x",0,Integer.MAX_VALUE,Integer.MIN_VALUE),integer(args,"to_y",0,Integer.MAX_VALUE,Integer.MIN_VALUE),imageWidth,imageHeight);c.toX=p[0];c.toY=p[1];c.duration=300;
        }
        if(Arrays.asList("click","double_click","drag","touch_tap","touch_swipe").contains(c.action)) {
            allowed.add("duration_ms");c.duration=integer(args,"duration_ms",50,5000,c.duration);
        }
        switch(c.action) {
            case "move":case "click":case "double_click":case "drag":case "touch_tap":case "touch_swipe":break;
            case "scroll":
                allowed.addAll(Arrays.asList("delta_x","delta_y"));
                c.dx=integer(args,"delta_x",-100,100,0)*120;c.dy=integer(args,"delta_y",-100,100,0)*120;
                if(c.dx==0&&c.dy==0)throw new IllegalArgumentException("滚动量不能全为 0");break;
            case "text":
                allowed.add("text");c.text=string(args,"text");
                if(c.text.isEmpty()||c.text.length()>4096||c.text.indexOf(0)>=0)throw new IllegalArgumentException("文字长度应为 1–4096，且不能包含 NUL");
                for(int i=0;i<c.text.length();i++)if(Character.isSurrogate(c.text.charAt(i))) {
                    if(!Character.isHighSurrogate(c.text.charAt(i))||i+1==c.text.length()||!Character.isLowSurrogate(c.text.charAt(++i)))throw new IllegalArgumentException("文字包含无效 Unicode");
                }
                break;
            case "key": {
                allowed.addAll(Arrays.asList("key","modifiers"));
                List<Integer> codes=new ArrayList<>();
                if(args.has("modifiers")) {
                    Object raw=args.get("modifiers");if(!(raw instanceof JSONArray))throw new IllegalArgumentException("modifiers 应为数组");
                    JSONArray mods=(JSONArray)raw;if(mods.length()>4)throw new IllegalArgumentException("修饰键过多");
                    for(int i=0;i<mods.length();i++) {
                        String mod=mods.getString(i);int code;
                        switch(mod){case "Ctrl":code=KeyEvent.KEYCODE_CTRL_LEFT;break;case "Alt":code=KeyEvent.KEYCODE_ALT_LEFT;break;case "Shift":code=KeyEvent.KEYCODE_SHIFT_LEFT;break;case "Meta":code=KeyEvent.KEYCODE_META_LEFT;break;default:throw new IllegalArgumentException("未知修饰键："+mod);}
                        if(codes.contains(code))throw new IllegalArgumentException("重复修饰键");codes.add(code);
                    }
                }
                codes.add(key(string(args,"key")));c.keys=new int[codes.size()];for(int i=0;i<codes.size();i++)c.keys[i]=codes.get(i);
                break;
            }
            default:throw new IllegalArgumentException("未知图形输入动作");
        }
        java.util.Iterator<String> fields=args.keys();while(fields.hasNext()){String field=fields.next();if(!allowed.contains(field))throw new IllegalArgumentException("该动作不接受参数："+field);}
        return c;
    }
    private static int key(String name) {
        if(name.matches("[a-zA-Z]"))return KeyEvent.KEYCODE_A+Character.toUpperCase(name.charAt(0))-'A';
        if(name.matches("[0-9]"))return KeyEvent.KEYCODE_0+name.charAt(0)-'0';
        if(name.matches("F([1-9]|1[0-2])"))return KeyEvent.KEYCODE_F1+Integer.parseInt(name.substring(1))-1;
        switch(name) {
            case "Enter":return KeyEvent.KEYCODE_ENTER;case "Tab":return KeyEvent.KEYCODE_TAB;
            case "Escape":return KeyEvent.KEYCODE_ESCAPE;case "Backspace":return KeyEvent.KEYCODE_DEL;
            case "Delete":return KeyEvent.KEYCODE_FORWARD_DEL;case "Space":return KeyEvent.KEYCODE_SPACE;
            case "ArrowLeft":return KeyEvent.KEYCODE_DPAD_LEFT;case "ArrowRight":return KeyEvent.KEYCODE_DPAD_RIGHT;
            case "ArrowUp":return KeyEvent.KEYCODE_DPAD_UP;case "ArrowDown":return KeyEvent.KEYCODE_DPAD_DOWN;
            case "Home":return KeyEvent.KEYCODE_MOVE_HOME;case "End":return KeyEvent.KEYCODE_MOVE_END;
            case "PageUp":return KeyEvent.KEYCODE_PAGE_UP;case "PageDown":return KeyEvent.KEYCODE_PAGE_DOWN;
            default:throw new IllegalArgumentException("未知按键："+name);
        }
    }
    private static final class Step {
        final int at;final Runnable emit;Step(int at,Runnable emit){this.at=at;this.emit=emit;}
    }
    static CompletableFuture<JSONObject> run(Handler handler,Command command,X11Automation lease,
            BooleanSupplier current,BooleanSupplier cancelled) {
        return run(handler,command,new Sink() {
            public boolean valid(){return current.getAsBoolean()&&lease.valid();}
            public void move(float x,float y){lease.move(x,y);}
            public void button(int button,boolean down){lease.button(button,down);}
            public void scroll(float dx,float dy){lease.scroll(dx,dy);}
            public void touch(int action,int x,int y){lease.touch(action,x,y);}
            public void text(String text){lease.text(text);}
            public void key(int code,boolean down){lease.key(code,down);}
            public void close(){lease.close();}
        },cancelled);
    }
    static CompletableFuture<JSONObject> run(Handler handler,Command c,Sink sink,BooleanSupplier cancelled) {
        CompletableFuture<JSONObject> result=new CompletableFuture<>();List<Step> steps=new ArrayList<>();
        switch(c.action) {
            case "move":steps.add(new Step(0,()->sink.move(c.x,c.y)));break;
            case "click":case "double_click":
                steps.add(new Step(0,()->sink.move(c.x,c.y)));steps.add(new Step(0,()->sink.button(c.button,true)));
                steps.add(new Step(c.duration,()->sink.button(c.button,false)));
                if("double_click".equals(c.action)) {
                    steps.add(new Step(c.duration+100,()->sink.button(c.button,true)));
                    steps.add(new Step(c.duration*2+100,()->sink.button(c.button,false)));
                }
                break;
            case "drag":case "touch_tap":case "touch_swipe": {
                boolean touch=!"drag".equals(c.action),move=!"touch_tap".equals(c.action);
                steps.add(new Step(0,()->{if(touch)sink.touch(18,(int)c.x,(int)c.y);else{sink.move(c.x,c.y);sink.button(c.button,true);}}));
                if(move)for(int at=16;at<c.duration;at+=16) {
                    float ratio=at/(float)c.duration;float x=c.x+(c.toX-c.x)*ratio,y=c.y+(c.toY-c.y)*ratio;
                    steps.add(new Step(at,()->{if(touch)sink.touch(19,(int)x,(int)y);else sink.move(x,y);}));
                }
                steps.add(new Step(c.duration,()->{
                    float x=move?c.toX:c.x,y=move?c.toY:c.y;
                    if(touch){if(move)sink.touch(19,(int)x,(int)y);sink.touch(20,(int)x,(int)y);}
                    else{sink.move(x,y);sink.button(c.button,false);}
                }));break;
            }
            case "scroll":steps.add(new Step(0,()->{sink.move(c.x,c.y);sink.scroll(c.dx,c.dy);}));break;
            case "text":
                // Native text sends are paced. Yield between batches so pause and manual input
                // can cancel a long paste without splitting a Unicode code point.
                int offset=0,at=0;
                int remaining=c.text.codePointCount(0,c.text.length());
                while(remaining>0) {
                    int points=Math.min(8,remaining);
                    remaining-=points;
                    int end=c.text.offsetByCodePoints(offset,points);
                    String batch=c.text.substring(offset,end);
                    steps.add(new Step(at++,()->sink.text(batch)));
                    offset=end;
                }
                break;
            case "key":
                steps.add(new Step(0,()->{for(int code:c.keys)sink.key(code,true);}));
                steps.add(new Step(100,()->{for(int i=c.keys.length-1;i>=0;i--)sink.key(c.keys[i],false);}));break;
            default:throw new IllegalArgumentException("未知动作");
        }
        long queued=SystemClock.uptimeMillis();String actionId=UUID.randomUUID().toString();
        handler.post(new Runnable(){int index;boolean submitted;long started=-1,lastSent,nextDue;
            final JSONArray timings=new JSONArray();
            private void finish(String state,String error) {
                try { sink.close(); }catch(Exception release){state="cancelled";error="输入释放失败："+release.getMessage();}
                try { JSONObject out=new JSONObject().put("action_id",actionId).put("action",c.action).put("submitted",submitted)
                    .put("completed","completed".equals(state)).put("state",state).put("steps_sent",index)
                    .put("queued_at_uptime_ms",queued).put("started_at_uptime_ms",started)
                    .put("finished_at_uptime_ms",SystemClock.uptimeMillis()).put("queue_delay_ms",started<0?0:started-queued)
                    .put("step_timings",timings);
                    if(Arrays.asList("move","click","double_click","drag","scroll","touch_tap","touch_swipe").contains(c.action)) {
                        JSONObject coordinates=new JSONObject().put("x",(int)c.x).put("y",(int)c.y);
                        if(Arrays.asList("drag","touch_swipe").contains(c.action))coordinates.put("to_x",(int)c.toX).put("to_y",(int)c.toY);
                        out.put("mapped_coordinates",coordinates).put("input_coordinate_space","x11_root_pixels");
                    }
                    if(error!=null)out.put("reason",error);result.complete(out);
                }catch(Exception failed){result.completeExceptionally(failed);}
            }
            @Override public void run() {
                if(result.isDone()){sink.close();return;}
                try {
                    if(cancelled.getAsBoolean()||!sink.valid()){finish("cancelled","Agent 已停止或源几何/连接/人工输入已变化");return;}
                    long now=SystemClock.uptimeMillis();
                    if(started<0){started=now;nextDue=now;}
                    while(index<steps.size()&&now>=nextDue) {
                        if(cancelled.getAsBoolean()||!sink.valid()){finish("cancelled","输入中断");return;}
                        Step step=steps.get(index);long sent=SystemClock.uptimeMillis();
                        submitted=true;step.emit.run();
                        timings.put(new JSONObject().put("step",index).put("planned_ms",step.at)
                            .put("sent_at_uptime_ms",sent).put("interval_ms",index==0?0:sent-lastSent));
                        index++;lastSent=sent;
                        // Base every next interval on the actual previous emission. Never catch up
                        // a delayed press/release or the gap between two clicks in one callback.
                        if(index<steps.size())nextDue=SystemClock.uptimeMillis()+steps.get(index).at-step.at;
                        now=SystemClock.uptimeMillis();
                    }
                    if(index==steps.size())finish("completed",null);
                    else handler.postDelayed(this,Math.min(16,Math.max(1,nextDue-SystemClock.uptimeMillis())));
                }catch(Exception error){finish("cancelled",error.getMessage());}
            }
        });return result;
    }
}
