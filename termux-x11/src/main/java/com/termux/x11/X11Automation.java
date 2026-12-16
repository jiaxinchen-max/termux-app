package com.termux.x11;

import android.os.Looper;
import com.termux.x11.input.InputStub;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;

/** Main-thread, short-lived input lease. Only inputs pressed by this lease are released. */
public final class X11Automation implements AutoCloseable {
    public interface Guard { boolean valid(); }
    private final LorieView view;
    private final Guard current, connection;
    private final Runnable released;
    private final Set<Integer> keys=new LinkedHashSet<>(),buttons=new LinkedHashSet<>();
    private boolean closed,touch;
    private int touchX,touchY;
    X11Automation(LorieView view,Guard current,Guard connection,Runnable released) {
        this.view=view;this.current=current;this.connection=connection;this.released=released;
    }
    static void mainThread() {
        if(Looper.myLooper()!=Looper.getMainLooper())throw new IllegalStateException("X11 input requires main thread");
    }
    private void check() {
        mainThread();
        if(closed||!current.valid()) { close();throw new IllegalStateException("X11 输入已失效，请重新截图"); }
    }
    public boolean valid() { mainThread();return !closed&&current.valid(); }
    public void move(float x,float y) { check();view.sendMouseEvent(x,y,0,false,false); }
    public void button(int button,boolean down) {
        check();if(down)buttons.add(button);
        view.sendMouseEvent(-1,-1,button,down,true);
        if(!down)buttons.remove(button);
    }
    public void scroll(float x,float y) { check();view.sendMouseWheelEvent(x,y); }
    public void key(int code,boolean down) {
        check();if(down)keys.add(code);
        if(!view.sendKeyEvent(0,code,down))throw new IllegalArgumentException("X11 不支持该按键");
        if(!down)keys.remove(code);
    }
    public void text(String text) { check();view.sendTextEvent(text.getBytes(StandardCharsets.UTF_8)); }
    public void touch(int action,int x,int y) {
        check();touchX=x;touchY=y;if(action==18)touch=true;
        view.sendTouchEvent(action,0,x,y);if(action==20)touch=false;
    }
    @Override public void close() {
        mainThread();if(closed)return;closed=true;
        // Never send an old release to a replacement runtime or a reconnected server.
        if(connection.valid()) {
            if(touch)view.sendTouchEvent(20,0,touchX,touchY);
            ArrayList<Integer> reverse=new ArrayList<>(keys);
            for(int i=reverse.size()-1;i>=0;i--)view.sendKeyEvent(0,reverse.get(i),false);
            for(int button:buttons)view.sendMouseEvent(-1,-1,button,false,true);
        }
        touch=false;keys.clear();buttons.clear();released.run();
    }
}
