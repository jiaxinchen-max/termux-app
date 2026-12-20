package com.termux.x11;

import android.view.View;
import com.termux.floatingime.AsyncTextInput;
import com.termux.x11.controller.winhandler.WinHandler;
import com.termux.x11.controller.winhandler.WineTextClient;

/** Unicode commits use the current Wine bridge; function keys retain the X11 event path. */
final class WineKeyboardInputConnection extends X11KeyboardInputConnection implements AsyncTextInput {
    private final Channel channel;
    private final WinHandler bridge;
    private volatile boolean closed;
    WineKeyboardInputConnection(View target,Channel channel,WinHandler bridge) {
        super(target,channel);this.channel=channel;this.bridge=bridge;
    }
    @Override public boolean commitText(CharSequence text,int cursor) {
        // There is no synchronous Wine text acknowledgement. Do not claim success after enqueueing.
        return text!=null && text.length()==0 && !closed && channel.current();
    }
    @Override public boolean submitText(String text,Callback callback) {
        if(closed || bridge==null || !channel.current())return false;
        channel.manualInput();
        return bridge.submitText(this,text,()->!closed && channel.current(),result->callback.completed(
            result==WineTextClient.OK?Result.ACCEPTED:result==WineTextClient.UNKNOWN?Result.UNKNOWN:Result.REJECTED));
    }
    @Override public void closeConnection() {
        if(closed)return;
        closed=true;if(bridge!=null)bridge.cancelText(this);super.closeConnection();
    }
}
