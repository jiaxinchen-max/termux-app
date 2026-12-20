package com.termux.ui.activity;

import android.app.Activity;
import android.os.Looper;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import com.termux.floatingime.*;
import com.termux.ui.ide.IdeCodeEditor;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28,qualifiers="w800dp-h500dp-land-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class AppKeyboardIntegrationTest {
    @Test public void soraCommitsSelectionUndoAndInvalidatesOldDocument() throws Exception {
        org.robolectric.android.controller.ActivityController<Activity> lifecycle=Robolectric.buildActivity(Activity.class);Activity activity=lifecycle.get();
        activity.setTheme(com.termux.floatingime.R.style.fime_KeyboardSettingsTheme);lifecycle.setup().visible();
        KeyboardMode.setBuiltIn(activity,true);activity.getSharedPreferences("keyboard_layout",0).edit().clear().putBoolean("chinese",false).commit();
        IdeCodeEditor editor=new IdeCodeEditor(activity,"main.c");FrameLayout root=new FrameLayout(activity);root.addView(editor,new FrameLayout.LayoutParams(-1,-1));activity.setContentView(root);
        try {
            editor.setText("old");await(editor);editor.requestFocus();
            AppKeyboard.Provider provider=AppKeyboard.provider(editor);assertNotNull(provider);EditorInfo info=new EditorInfo();InputConnection input=provider.connect(info);
            assertNotNull(input);assertEquals(0,info.inputType&InputType.TYPE_MASK_VARIATION);
            editor.setSelectionRegion(0,0,0,3);assertTrue(input.commitText("中文",1));assertEquals("中文",editor.getText().toString());
            editor.undo();assertEquals("old",editor.getText().toString());
            assertTrue(AppKeyboard.show(editor));idle();
            activity.getWindow().getDecorView().findViewWithTag("q").performClick();assertTrue(editor.getText().toString().contains("q"));
            editor.setText("next");await(editor);assertFalse(AppKeyboard.showing(activity));assertFalse(input.commitText("stale",1));assertEquals("next",editor.getText().toString());
        } finally {AppKeyboard.unregister(activity.getWindow());editor.release();lifecycle.pause().stop().destroy();}
    }
    private static void idle(){Shadows.shadowOf(Looper.getMainLooper()).idle();}
    private static void await(IdeCodeEditor editor) throws Exception {for(int i=0;i<300;i++){idle();if(editor.isEditable())return;Thread.sleep(10);}fail("Sora layout not ready");}
}
