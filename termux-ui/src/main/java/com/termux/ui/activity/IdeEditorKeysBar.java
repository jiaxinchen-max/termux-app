package com.termux.ui.activity;

import android.app.Activity;
import android.view.*;
import android.widget.*;
import androidx.core.view.*;
import com.google.android.material.button.MaterialButton;
import com.termux.shared.termux.extrakeys.*;
import com.termux.ui.R;
import com.termux.ui.ide.*;
import java.util.function.BooleanSupplier;

/** Overlay of the actual terminal extra-keys widget, bound to one editor for its entire lifetime. */
@android.annotation.SuppressLint("ViewConstructor") // Programmatic overlay requires its editor and lifecycle binding.
final class IdeEditorKeysBar extends HorizontalScrollView implements ViewTreeObserver.OnPreDrawListener, AutoCloseable {
    final ExtraKeysView keys;
    private final Activity activity;
    private final FrameLayout host;
    private final IdeCodeEditor editor;
    private final BooleanSupplier available;
    private boolean active = true, closed, enabled, empty;
    private Boolean manual;

    IdeEditorKeysBar(Activity activity, FrameLayout host, IdeCodeEditor editor, BooleanSupplier available, Runnable save) {
        super(activity); this.activity=activity; this.host=host; this.editor=editor; this.available=available;
        setId(R.id.ide_editor_extra_keys); setHorizontalScrollBarEnabled(false); setFillViewport(true);
        setFocusable(false); setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        setBackgroundResource(R.color.local_games_surface); setElevation(dp(4));
        keys = new ExtraKeysView(activity,null); keys.setMinimumKeyWidth(dp(48));
        keys.setButtonTextAllCaps(false);
        keys.setExtraKeysViewClient(new ExtraKeysView.IExtraKeysView() {
            @Override public void onExtraKeyButtonClick(View view, ExtraKeyButton info, MaterialButton button) {
                if (!canInput()) { keys.cancelInteractions(); return; }
                int meta=0;
                if (Boolean.TRUE.equals(keys.readSpecialButton(SpecialButton.CTRL,true))) meta|=KeyEvent.META_CTRL_ON;
                if (Boolean.TRUE.equals(keys.readSpecialButton(SpecialButton.ALT,true))) meta|=KeyEvent.META_ALT_ON;
                if (Boolean.TRUE.equals(keys.readSpecialButton(SpecialButton.SHIFT,true))) meta|=KeyEvent.META_SHIFT_ON;
                IdeEditorKeys.perform(editor,info,meta,save);
            }
            @Override public boolean performExtraKeyButtonHapticFeedback(View v, ExtraKeyButton info, MaterialButton b) { return false; }
        });
        addView(keys,new LayoutParams(-2,-1));
        host.addView(this,new FrameLayout.LayoutParams(-1,dp(44),Gravity.BOTTOM));
        host.getViewTreeObserver().addOnPreDrawListener(this);
        reload(); setVisibility(GONE);
    }
    void reload() {
        keys.cancelInteractions();
        IdeEditorSettings settings=IdeEditorSettings.load(activity); enabled=settings.extraKeys;
        try {
            ExtraKeysInfo info=IdeEditorKeys.parse(settings.extraKeysLayout);
            empty=info.getMatrix().length==0;
            int height=dp(44)*info.getMatrix().length;
            getLayoutParams().height=height; requestLayout();
            keys.reload(info,height);
        } catch (org.json.JSONException impossible) { throw new IllegalStateException(impossible); }
    }
    void showManually(boolean value) { manual=value; keys.cancelInteractions(); }
    void active(boolean value) { active=value; if (!value) { keys.cancelInteractions(); setVisibility(GONE); editor.visibleContent(0,editor.getHeight()); } }
    int reservedHeight(View focus) { return focus==editor&&getVisibility()==VISIBLE?getLayoutParams().height:0; }
    private boolean canInput() { return !closed&&active&&available.getAsBoolean()&&editor.hasFocus()&&editor.isShown()&&isShown()&&activity.hasWindowFocus(); }
    @Override public boolean onPreDraw() {
        if (closed) return true;
        WindowInsetsCompat insets=ViewCompat.getRootWindowInsets(host);
        int ime=insets!=null&&insets.isVisible(WindowInsetsCompat.Type.ime())?insets.getInsets(WindowInsetsCompat.Type.ime()).bottom:0;
        boolean show=active&&enabled&&!empty&&available.getAsBoolean()&&editor.hasFocus()&&editor.isShown()
            &&activity.hasWindowFocus()&&(manual!=null?manual:ime>0);
        if ((getVisibility()==VISIBLE)!=show) { keys.cancelInteractions(); setVisibility(show?VISIBLE:GONE); }
        int[] screen=new int[2]; host.getRootView().getLocationOnScreen(screen);
        int bottom=screen[1]+host.getRootView().getHeight()-(ime>0?ime:insets==null?0:insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom);
        int top=screen[1]+(insets==null?0:insets.getInsets(WindowInsetsCompat.Type.statusBars()|WindowInsetsCompat.Type.displayCutout()).top);
        int[] origin=new int[2]; host.getLocationOnScreen(origin);
        int edge=Math.min(origin[1]+host.getHeight(),bottom);
        if (show) setTranslationY(edge-origin[1]-host.getHeight());
        editor.visibleContent(Math.max(0,top-origin[1]),Math.max(0,edge-origin[1]-(show?getLayoutParams().height:0)));
        return true;
    }
    @Override public void close() {
        if (closed) return;
        closed=true; keys.cancelInteractions(); keys.setExtraKeysViewClient(null);
        if (host.getViewTreeObserver().isAlive()) host.getViewTreeObserver().removeOnPreDrawListener(this);
        host.removeView(this); editor.visibleContent(0,editor.getHeight());
    }
    private int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }
}
