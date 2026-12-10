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

/** The terminal extra-keys grid at the bottom of the editor, above the IME when present. */
@android.annotation.SuppressLint("ViewConstructor") // Programmatic overlay requires its editor and lifecycle binding.
final class IdeEditorKeysBar extends FrameLayout implements ViewTreeObserver.OnPreDrawListener, AutoCloseable {
    private final IdeEditorKeyboardView keyboard;
    private final Activity activity;
    private final FrameLayout host;
    private final IdeCodeEditor editor;
    private final BooleanSupplier available;
    private final int[] screen = new int[2], origin = new int[2];
    private boolean active = true, closed;
    private int keysHeight;
    private String selectedScheme;

    IdeEditorKeysBar(Activity activity, FrameLayout host, IdeCodeEditor editor, BooleanSupplier available, Runnable save) {
        super(activity); this.activity=activity; this.host=host; this.editor=editor; this.available=available;
        setId(R.id.ide_editor_extra_keys);
        setFocusable(false); setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        keyboard = new IdeEditorKeyboardView(activity);
        keyboard.setKeyClient(new ExtraKeysView.IExtraKeysView() {
            @Override public void onExtraKeyButtonClick(View view, ExtraKeyButton info, MaterialButton button) {
                ExtraKeysView keys = keyboard.keys();
                if (!canInput() || keys == null || button.getParent() != keys) {
                    keyboard.cancelInteractions();
                    return;
                }
                int modifier = IdeEditorKeys.modifier(info.getKey());
                if (!info.isMacro() && modifier != 0) {
                    keyboard.toggleModifier(modifier);
                    return;
                }
                IdeEditorKeys.perform(editor,info,keyboard.modifiers(),save);
            }
            @Override public boolean onExtraKeyButtonLongPress(View view, ExtraKeyButton info, MaterialButton button) {
                return canInput() && keyboard.keys() != null && button.getParent() == keyboard.keys()
                    && IdeEditorKeys.performDelimiterPair(editor, info, keyboard.modifiers());
            }
            @Override public boolean performExtraKeyButtonHapticFeedback(View v, ExtraKeyButton info, MaterialButton b) { return false; }
        });
        keyboard.onPageChanged(page -> activity.getSharedPreferences(IdeEditorSettings.PREFERENCES, Activity.MODE_PRIVATE)
            .edit().putString("keyboardPageScheme", selectedScheme).putInt("keyboardPage", page).apply());
        addView(keyboard, new FrameLayout.LayoutParams(-1, -1));
        setVisibility(GONE);
        host.addView(this,new FrameLayout.LayoutParams(-1,0,Gravity.BOTTOM));
        host.getViewTreeObserver().addOnPreDrawListener(this);
        reload();
    }
    void reload() {
        IdeEditorSettings settings = IdeEditorSettings.load(activity);
        IdeEditorKeySchemes schemes = settings.keySchemes();
        selectedScheme = schemes.activeId();
        java.util.Map<String, ?> preferences = activity.getSharedPreferences(IdeEditorSettings.PREFERENCES, Activity.MODE_PRIVATE).getAll();
        Object page = preferences.get("keyboardPage");
        int preferred = selectedScheme.equals(preferences.get("keyboardPageScheme")) && page instanceof Integer ? (int) page : 0;
        java.util.List<IdeEditorKeys.Page> pages;
        try {
            pages = IdeEditorKeys.pages(schemes.layout(activity));
        } catch (org.json.JSONException invalid) {
            try { pages = IdeEditorKeys.pages(IdeEditorKeys.DEFAULT); }
            catch (org.json.JSONException impossible) { throw new IllegalStateException(impossible); }
        }
        int height = keyboard.load(pages, preferred);
        keysHeight = settings.extraKeys ? height : 0;
        getLayoutParams().height = keysHeight;
        setEditorBottomMargin(keysHeight);
        requestLayout();
    }
    private void setEditorBottomMargin(int height) {
        FrameLayout.LayoutParams layout = (FrameLayout.LayoutParams) editor.getLayoutParams();
        if (layout.bottomMargin == height) return;
        layout.bottomMargin = height;
        editor.setLayoutParams(layout);
    }
    void active(boolean value) { active=value; if (!value) { keyboard.cancelInteractions(); setVisibility(GONE); editor.visibleContent(0,editor.getHeight()); } }
    int reservedHeight(View focus) { return focus==editor&&getVisibility()==VISIBLE?keysHeight:0; }
    private boolean canInput() { return !closed && !keyboard.isPaging() && isShown() && canShow(); }
    private boolean canShow() {
        return active && keysHeight > 0 && available.getAsBoolean() && editor.hasFocus()
            && editor.isShown() && activity.hasWindowFocus();
    }
    @Override public boolean onPreDraw() {
        if (closed) return true;
        WindowInsetsCompat insets=ViewCompat.getRootWindowInsets(host);
        int ime=insets!=null&&insets.isVisible(WindowInsetsCompat.Type.ime())?insets.getInsets(WindowInsetsCompat.Type.ime()).bottom:0;
        boolean show = canShow();
        if ((getVisibility()==VISIBLE)!=show) { keyboard.cancelInteractions(); setVisibility(show?VISIBLE:GONE); }
        host.getRootView().getLocationOnScreen(screen);
        int bottom=screen[1]+host.getRootView().getHeight()-(ime>0?ime:insets==null?0:insets.getInsets(WindowInsetsCompat.Type.systemBars()).bottom);
        int top=screen[1]+(insets==null?0:insets.getInsets(WindowInsetsCompat.Type.statusBars()|WindowInsetsCompat.Type.displayCutout()).top);
        host.getLocationOnScreen(origin);
        int edge=Math.min(origin[1]+host.getHeight(),bottom);
        if (show) setTranslationY(edge-origin[1]-host.getHeight());
        editor.visibleContent(Math.max(0,top-origin[1]),Math.max(0,edge-origin[1]-reservedHeight(editor)));
        return true;
    }
    @Override public void close() {
        if (closed) return;
        closed=true; keyboard.cancelInteractions(); keyboard.setKeyClient(null);
        keyboard.onPageChanged(null);
        if (host.getViewTreeObserver().isAlive()) host.getViewTreeObserver().removeOnPreDrawListener(this);
        setEditorBottomMargin(0);
        host.removeView(this); editor.visibleContent(0,editor.getHeight());
    }
}
