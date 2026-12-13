package com.termux.ui.activity;

import android.app.Activity;
import android.graphics.Rect;
import android.view.View;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import com.termux.ui.R;
import android.view.ViewTreeObserver;
import android.view.WindowManager;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsAnimationCompat;
import java.util.List;
import com.termux.ui.ide.IdeCodeEditor;
import com.termux.ui.ide.IdeImeGeometry;
import com.termux.view.TerminalView;

/** Keeps measured dimensions fixed; only the workspace presentation moves around the IME. */
final class IdeImeController implements AutoCloseable, ViewTreeObserver.OnPreDrawListener {
    interface Anchor { Rect get(View focus); }
    private final Activity activity;
    private final View root;
    private final Anchor fallback;
    private View layer;
    private IdeEditorKeysBar editorKeys;
    private IdeAgentKeysBar agentKeys;
    void agentKeys(IdeAgentKeysBar value){agentKeys=value;root.invalidate();}
    void removeAgentKeys(IdeAgentKeysBar value){if(agentKeys==value){agentKeys=null;focused=null;root.invalidate();}}
    void editorKeys(IdeEditorKeysBar value) { editorKeys=value; }
    private View focused;
    private float anchorTop, anchorBottom, targetPan;
    private int keyboardBottom;
    private boolean active = true, navigating;
    private float downX, downY;
    private long editorVersion;
    private int selectionStart, selectionEnd, inputLength;
    private Object keyboardRequest;

    IdeImeController(Activity activity, View root, Anchor fallback) {
        this.activity = activity; this.root = root; this.fallback = fallback;
        activity.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        root.getViewTreeObserver().addOnPreDrawListener(this);
        ViewCompat.setWindowInsetsAnimationCallback(root, new WindowInsetsAnimationCompat.Callback(
                WindowInsetsAnimationCompat.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
            @Override public WindowInsetsCompat onProgress(WindowInsetsCompat insets, List<WindowInsetsAnimationCompat> animations) {
                if (active && layer != null && layer.isShown() && activity.hasWindowFocus()) applyInsets(insets);
                return insets;
            }
        });
    }
    void layer(View layer) { if (this.layer != layer) { reset(); this.layer = layer; } }
    void active(boolean active) { this.active = active; if (!active) reset(); }
    float displacement(){return layer==null?0:layer.getTranslationY();}
    private void reset() {
        if(agentKeys!=null)agentKeys.hide();
        resetPan();
    }
    private void resetPan() {
        if (layer != null) layer.setTranslationY(0);
        targetPan = 0; focused = null; keyboardBottom = 0; navigating = false; keyboardRequest = null;
    }
    void touch(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = event.getRawX(); downY = event.getRawY();
        } else if (focused != null && event.getActionMasked() == MotionEvent.ACTION_MOVE
                && !(focused instanceof TerminalView)
                && Math.hypot(event.getRawX() - downX, event.getRawY() - downY)
                    > ViewConfiguration.get(root.getContext()).getScaledTouchSlop()) {
            // Freeze only our temporary displacement; the editor/guest keeps its own navigation.
            navigating = true;
        }
    }
    @Override public boolean onPreDraw() {
        if (!active || layer == null || !layer.isShown()) { reset(); return true; }
        if (!activity.hasWindowFocus()){
            if(agentKeys!=null)agentKeys.hide();
            WindowInsetsCompat insets=ViewCompat.getRootWindowInsets(root);
            if(insets==null||!insets.isVisible(WindowInsetsCompat.Type.ime()))resetPan();
            return true;
        }
        applyInsets(ViewCompat.getRootWindowInsets(root));
        return !layer.isLayoutRequested();
    }
    private void applyInsets(WindowInsetsCompat insets) {
        int ime = insets == null || !insets.isVisible(WindowInsetsCompat.Type.ime()) ? 0 : insets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
        int[] origin = new int[2]; root.getRootView().getLocationOnScreen(origin);
        int safeBottom = origin[1] + root.getRootView().getHeight() - (ime>0?ime:insets==null?0:insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom);
        int safeTop = origin[1] + (insets == null ? 0 : insets.getInsets(WindowInsetsCompat.Type.statusBars() | WindowInsetsCompat.Type.displayCutout()).top);
        View focus=activity.getCurrentFocus();
        if(agentKeys!=null)agentKeys.position(focus,ime,safeBottom);
        int reserved=(editorKeys==null?0:editorKeys.reservedHeight(focus))+(agentKeys==null?0:agentKeys.reservedHeight(focus));
        if(layer!=null&&layer.isLayoutRequested())return;
        apply(focus, ime, safeTop, safeBottom-reserved);
    }
    void apply(View focus, int ime, int safeTop, int safeBottom) {
        if (focus == null || layer == null || !inside(focus, layer)) { reset(); return; }
        // Virtual keys reserve space inside their pane; they must never keep the rail panned.
        if(ime<=0){resetPan();return;}
        Object request = focus.getTag(R.id.ide_ime_request);
        boolean resume = focus != focused || request != keyboardRequest;
        if (focus instanceof IdeCodeEditor) {
            IdeCodeEditor editor = (IdeCodeEditor)focus;
            long version = editor.getText().getDocumentVersion();
            int start = editor.getCursor().getLeft(), end = editor.getCursor().getRight();
            resume |= version != editorVersion || start != selectionStart || end != selectionEnd;
            editorVersion = version; selectionStart = start; selectionEnd = end;
        }
        if(focus.getId()==R.id.ide_agent_prompt && focus instanceof android.widget.EditText){
            android.widget.EditText input=(android.widget.EditText)focus;
            resume |= input.length()!=inputLength || input.getSelectionStart()!=selectionStart || input.getSelectionEnd()!=selectionEnd;
            inputLength=input.length();selectionStart=input.getSelectionStart();selectionEnd=input.getSelectionEnd();
        }
        if (resume || safeBottom!=keyboardBottom) navigating = false;
        if (focus != focused) { layer.setTranslationY(0); targetPan = 0; }
        focused = focus; keyboardRequest = request;
        Rect anchor = null;
        if (focus instanceof IdeCodeEditor) anchor = ((IdeCodeEditor)focus).imeAnchor();
        else if (focus instanceof TerminalView) anchor = ((TerminalView)focus).getTextCursorRect();
        else if(focus.getId()==R.id.ide_agent_prompt){
            // Reveal the whole composer, including Send/Stop, without resizing any IDE pane.
            View composer=layer.findViewById(R.id.ide_agent_composer);
            if(composer!=null){int[] a=new int[2],b=new int[2];focus.getLocationOnScreen(a);composer.getLocationOnScreen(b);
                anchor=new Rect(0,b[1]-a[1],focus.getWidth(),b[1]-a[1]+composer.getHeight());}
        } else anchor = fallback.get(focus);
        // Browsing terminal history (or no guest caret bridge) must not drop an already
        // raised pane back under the keyboard. Hide/focus changes still reset it.
        if (anchor == null || navigating) return;
        int[] location = new int[2]; focus.getLocationOnScreen(location);
        float top = location[1] + anchor.top - layer.getTranslationY();
        float bottom = location[1] + anchor.bottom - layer.getTranslationY();
        if (resume || Math.abs(top - anchorTop) > 0.5f || Math.abs(bottom - anchorBottom) > 0.5f || safeBottom != keyboardBottom) {
            focused = focus; anchorTop = top; anchorBottom = bottom; keyboardBottom = safeBottom;
            // The Agent anchor is the entire composer, not a caret. Its height must not
            // become an equally tall blank band above the keyboard.
            float margin=focus.getId()==R.id.ide_agent_prompt
                ? Math.max(4,8*root.getResources().getDisplayMetrics().density) : Math.max(4,bottom-top);
            targetPan = IdeImeGeometry.pan(top, bottom, safeTop, safeBottom, margin);
        }
        if (layer.getTranslationY() != targetPan) layer.setTranslationY(targetPan);
    }
    private static boolean inside(View child, View parent) {
        for (View current = child; current != null; current = current.getParent() instanceof View ? (View)current.getParent() : null)
            if (current == parent) return true;
        return false;
    }
    @Override public void close() {
        if(agentKeys!=null)agentKeys.close();
        reset(); if (root.getViewTreeObserver().isAlive()) root.getViewTreeObserver().removeOnPreDrawListener(this);
        ViewCompat.setWindowInsetsAnimationCallback(root, null);
        layer = null;
    }
}
