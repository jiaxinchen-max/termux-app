package com.termux.floatingime;

import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.inputmethod.InputConnection;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.Map;

/** Every release goes to the connection that accepted its press, even after an editor switch. */
final class KeyDispatcher {
    private static final class Press {
        final InputConnection connection; final long time;
        int repeats;
        Press(InputConnection c) { connection=c; time=SystemClock.uptimeMillis(); }
    }
    private final Map<Integer,Press> held=new LinkedHashMap<>();
    private InputConnection connection;
    private int meta;
    void attach(InputConnection c) { releaseAll(); connection=c; }
    int meta() { return KeyEvent.normalizeMetaState(meta); }
    boolean chord() { return (meta&(KeyEvent.META_CTRL_ON|KeyEvent.META_ALT_ON))!=0; }
    boolean shifted() { return (meta&KeyEvent.META_SHIFT_ON)!=0; }
    boolean isHeld(int code) { return held.containsKey(code); }
    boolean press(int code) {
        if(connection==null || code==KeyEvent.KEYCODE_UNKNOWN) return false;
        Press p=held.get(code);
        if(p==null) {
            p=new Press(connection);
            if(!send(p,code,KeyEvent.ACTION_DOWN,0)) return false;
            held.put(code,p);
            return true;
        }
        return send(p,code,KeyEvent.ACTION_DOWN,++p.repeats);
    }
    void release(int code) {
        Press p=held.remove(code);
        meta&=~modifier(code);
        if(p!=null) send(p,code,KeyEvent.ACTION_UP,0);
    }
    boolean toggle(int code) {
        int bit=modifier(code);
        if(bit==0) return false;
        if(held.containsKey(code)) { release(code); meta&=~bit; return true; }
        meta|=bit;
        if(press(code)) return true;
        meta&=~bit; return false;
    }
    void releaseAll() {
        ArrayList<Integer> keys=new ArrayList<>(held.keySet());
        for(int i=keys.size()-1;i>=0;i--) release(keys.get(i));
        meta=0;
    }
    private static int modifier(int code) {
        if(code==KeyEvent.KEYCODE_CTRL_LEFT) return KeyEvent.META_CTRL_ON|KeyEvent.META_CTRL_LEFT_ON;
        if(code==KeyEvent.KEYCODE_ALT_LEFT) return KeyEvent.META_ALT_ON|KeyEvent.META_ALT_LEFT_ON;
        if(code==KeyEvent.KEYCODE_SHIFT_LEFT) return KeyEvent.META_SHIFT_ON|KeyEvent.META_SHIFT_LEFT_ON;
        return 0;
    }
    private boolean send(Press p,int code,int action,int repeat) {
        try {
            return p.connection.sendKeyEvent(new KeyEvent(p.time,SystemClock.uptimeMillis(),action,code,repeat,
                meta(),KeyCharacterMap.VIRTUAL_KEYBOARD,0,KeyEvent.FLAG_SOFT_KEYBOARD|KeyEvent.FLAG_KEEP_TOUCH_MODE,
                InputDevice.SOURCE_KEYBOARD));
        } catch(RuntimeException disconnected) { return false; }
    }
}
