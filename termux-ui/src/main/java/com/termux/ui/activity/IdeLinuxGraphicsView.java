package com.termux.ui.activity;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import com.termux.x11.EmbeddedViewport;
import com.termux.x11.X11SessionView;

/** Scrolls a bounded X11 viewport without resizing its guest or stealing guest scroll gestures. */
final class IdeLinuxGraphicsView extends FrameLayout {
    final X11SessionView display;
    private final EmbeddedViewport viewport = new EmbeddedViewport();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean pan;
    private int gesture;
    private float lastX, lastY;
    private Point clickAnchor;

    IdeLinuxGraphicsView(Context context) {
        super(context);
        viewport.fit = true;
        display = new X11SessionView(context);
        display.setManageHostWindow(false); display.setEmbeddedHost(true);
        addView(display, new LayoutParams(-1, -1));
    }
    boolean isFit() { return viewport.fit; }
    boolean isPan() { return pan; }
    void setFit(boolean fit) { viewport.fit = fit; viewport.scroll(viewport.offsetX, viewport.offsetY); apply(); }
    void setPan(boolean enabled) { display.releaseEmbeddedInput(); pan = enabled; gesture = 0; }
    void geometry(String size) {
        int[] dimensions = com.termux.ui.ide.IdeLinuxWindow.parse(size);
        if (dimensions != null) {
            if (viewport.sourceWidth != dimensions[0] || viewport.sourceHeight != dimensions[1]) clickAnchor = null;
            viewport.source(dimensions[0], dimensions[1]); apply();
        }
    }
    void save(Bundle state) {
        state.putBoolean("fit", viewport.fit); state.putBoolean("pan", pan);
        state.putInt("scrollX", viewport.offsetX); state.putInt("scrollY", viewport.offsetY);
    }
    void restore(Bundle state) {
        viewport.fit = state.getBoolean("fit", true); pan = state.getBoolean("pan");
        viewport.scroll(state.getInt("scrollX"), state.getInt("scrollY")); apply();
    }
    Rect inputAnchor() {
        if (clickAnchor == null || pan || gesture != 0 || !display.inputView().hasFocus()) return null;
        int x = viewport.left() + Math.round(clickAnchor.x * viewport.scale());
        int y = viewport.top() + Math.round(clickAnchor.y * viewport.scale());
        if (x < 0 || y < 0 || x >= getWidth() || y >= getHeight()) return null;
        return new Rect(x, y, x + 1, Math.min(getHeight(), y + dp(20)));
    }
    private void apply() {
        display.setEmbeddedViewport(viewport.fit, viewport.offsetX, viewport.offsetY); invalidate();
    }
    void agentViewport(String mode, float dx, float dy) {
        if ("fit".equals(mode)) setFit(true);
        else if ("native".equals(mode)) setFit(false);
        else { viewport.scroll(viewport.offsetX + Math.round(dx), viewport.offsetY + Math.round(dy)); apply(); }
    }
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh); viewport.resize(w, h); apply();
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        display.noteManualInput();
        float x = event.getX(), y = event.getY(); int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            gesture = viewport.maxX() > 0 && y >= getHeight() - dp(20) ? 1
                : viewport.maxY() > 0 && x >= getWidth() - dp(20) ? 2 : pan ? 3 : 0;
            lastX = x; lastY = y;
            if (gesture != 0) { getParent().requestDisallowInterceptTouchEvent(true); display.releaseEmbeddedInput(); }
            else if (x < viewport.left() || y < viewport.top()
                    || x >= viewport.left() + viewport.drawWidth() || y >= viewport.top() + viewport.drawHeight()) {gesture=4;return true;}
        }
        if (gesture != 0) {
            if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_DOWN) {
                if (gesture == 1) viewport.scroll(Math.round(x / Math.max(1, getWidth()) * viewport.maxX()), viewport.offsetY);
                else if (gesture == 2) viewport.scroll(viewport.offsetX, Math.round(y / Math.max(1, getHeight()) * viewport.maxY()));
                else if(gesture==3) viewport.scroll(viewport.offsetX + Math.round(lastX - x), viewport.offsetY + Math.round(lastY - y));
                lastX = x; lastY = y; apply();
            }
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) { gesture = 0; getParent().requestDisallowInterceptTouchEvent(false); }
            return true;
        }
        if(action==MotionEvent.ACTION_DOWN)display.inputView().requestFocus();
        boolean handled = super.dispatchTouchEvent(event);
        if (action == MotionEvent.ACTION_UP) {
            // Query the guest pointer after dispatch: touchpad mode need not point at the finger.
            clickAnchor = display.getPointerPosition();
        }
        return handled;
    }
    @Override protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas); paint.setColor(0xbba0aab8);
        if (viewport.maxX() > 0) {
            float length = Math.max(dp(24), getWidth() * getWidth() / (float)viewport.drawWidth());
            float start = (getWidth() - length) * viewport.offsetX / viewport.maxX();
            canvas.drawRoundRect(start, getHeight() - dp(6), start + length, getHeight() - dp(2), dp(2), dp(2), paint);
        }
        if (viewport.maxY() > 0) {
            float length = Math.max(dp(24), getHeight() * getHeight() / (float)viewport.drawHeight());
            float start = (getHeight() - length) * viewport.offsetY / viewport.maxY();
            canvas.drawRoundRect(getWidth() - dp(6), start, getWidth() - dp(2), start + length, dp(2), dp(2), paint);
        }
    }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
}
