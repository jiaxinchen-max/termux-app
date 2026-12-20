package com.termux.x11;

import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;

/** Manual keyboard input bound to one X11 connection generation. Never stores composing text. */
class X11KeyboardInputConnection extends BaseInputConnection {
    interface Channel {
        boolean current();
        void manualInput();
        void text(String text);
        boolean key(int code,boolean down);
    }
    private final Channel channel;
    private final Set<Integer> held=new LinkedHashSet<>();
    private boolean closed;
    X11KeyboardInputConnection(View target,Channel channel){super(target,false);this.channel=channel;}
    @Override public boolean commitText(CharSequence text,int cursor){
        if(closed || !channel.current() || text==null)return false;
        channel.manualInput();channel.text(text.toString());return true;
    }
    @Override public boolean sendKeyEvent(KeyEvent event){
        if(closed || !channel.current() || event==null)return false;
        boolean down=event.getAction()==KeyEvent.ACTION_DOWN;
        if(!down && event.getAction()!=KeyEvent.ACTION_UP)return false;
        if(down)channel.manualInput();
        boolean accepted=channel.key(event.getKeyCode(),down);
        if(accepted && down)held.add(event.getKeyCode());else if(!down)held.remove(event.getKeyCode());
        return accepted;
    }
    @Override public boolean setComposingText(CharSequence text,int cursor){return false;}
    @Override public boolean deleteSurroundingText(int before,int after){return false;}
    @Override public CharSequence getTextBeforeCursor(int length,int flags){return null;}
    @Override public CharSequence getTextAfterCursor(int length,int flags){return null;}
    @Override public CharSequence getSelectedText(int flags){return null;}
    @Override public boolean performEditorAction(int action){return false;}
    @Override public void closeConnection(){
        if(closed)return;
        if(channel.current()){
            ArrayList<Integer> reverse=new ArrayList<>(held);
            for(int i=reverse.size()-1;i>=0;i--)channel.key(reverse.get(i),false);
        }
        held.clear();closed=true;
    }
}
