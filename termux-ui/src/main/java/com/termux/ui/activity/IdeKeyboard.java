package com.termux.ui.activity;

import android.view.View;
import android.view.ViewTreeObserver;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

/** A focus/attachment handshake, rather than a timer, for the first IME request. */
public final class IdeKeyboard {
    private IdeKeyboard() { }
    static void input(View target) {
        target.setTag(com.termux.ui.R.id.ide_ime_request, new Object());
        if (target instanceof com.termux.view.TerminalView) {
            ((com.termux.view.TerminalView)target).setTopRow(0);
            target.invalidate();
        }
    }
    private static void bindTerminal(View view) {
        if(!(view instanceof com.termux.view.TerminalView))return;
        com.termux.view.TerminalView terminal=(com.termux.view.TerminalView)view;
        com.termux.terminal.TerminalSession session=terminal.getCurrentSession();
        com.termux.floatingime.AppKeyboard.bind(view,new com.termux.floatingime.AppKeyboard.Provider() {
            public android.view.inputmethod.InputConnection connect(android.view.inputmethod.EditorInfo info) {
                android.view.inputmethod.InputConnection delegate=terminal.onCreateInputConnection(info);
                info.inputType=android.text.InputType.TYPE_NULL;
                return new TerminalKeyboardInputConnection(delegate,this::current,
                    event->event.getAction()==android.view.KeyEvent.ACTION_DOWN?terminal.onKeyDown(event.getKeyCode(),event):terminal.onKeyUp(event.getKeyCode(),event));
            }
            public boolean current(){return session!=null&&terminal.getCurrentSession()==session;}
        });
    }
    public static void show(View target) {
        if (target == null) return;
        input(target);
        target.requestFocus();
        class Request implements ViewTreeObserver.OnWindowFocusChangeListener, View.OnAttachStateChangeListener {
            void remove() {
                if (target.getViewTreeObserver().isAlive()) target.getViewTreeObserver().removeOnWindowFocusChangeListener(this);
                target.removeOnAttachStateChangeListener(this);
            }
            void attempt() {
                if (!target.isAttachedToWindow() || !target.isShown() || !target.hasFocus()) { remove(); return; }
                if (!target.hasWindowFocus()) return;
                remove();
                bindTerminal(target);
                com.termux.floatingime.AppKeyboard.show(target);
            }
            @Override public void onWindowFocusChanged(boolean focus) { if (focus) target.post(this::attempt); }
            @Override public void onViewAttachedToWindow(View view) { target.post(this::attempt); }
            @Override public void onViewDetachedFromWindow(View view) { remove(); }
        }
        Request request = new Request();
        target.addOnAttachStateChangeListener(request);
        target.getViewTreeObserver().addOnWindowFocusChangeListener(request);
        target.post(request::attempt);
    }
}
