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
                // AndroidX posts the platform request after the focused view's input connection is ready.
                WindowInsetsControllerCompat controller = androidx.core.view.ViewCompat.getWindowInsetsController(target);
                if (controller != null) controller.show(WindowInsetsCompat.Type.ime());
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
