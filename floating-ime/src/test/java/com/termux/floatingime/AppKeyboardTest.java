package com.termux.floatingime;

import android.app.*;
import android.os.Looper;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30,qualifiers="w800dp-h600dp-land-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class AppKeyboardTest {
    ActivityController<Activity> lifecycle;Activity activity;FrameLayout root;EditText editor;
    @Before public void setup(){
        lifecycle=Robolectric.buildActivity(Activity.class).setup().visible();activity=lifecycle.get();
        activity.setTheme(R.style.fime_KeyboardSettingsTheme);
        activity.getSharedPreferences("keyboard_mode",0).edit().clear().commit();
        activity.getSharedPreferences("keyboard_layout",0).edit().clear().putBoolean("chinese",false).commit();
        root=new FrameLayout(activity);editor=new EditText(activity);root.addView(editor,new FrameLayout.LayoutParams(500,120));activity.setContentView(root);
        idle();AppKeyboard.register(activity,activity.getWindow());
    }
    @After public void cleanup(){AppKeyboard.unregister(activity.getWindow());lifecycle.pause().stop().destroy();}
    void idle(){Shadows.shadowOf(Looper.getMainLooper()).idle();}
    KeyboardPanel panel(View view){if(view instanceof KeyboardPanel)return (KeyboardPanel)view;if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++){KeyboardPanel found=panel(group.getChildAt(i));if(found!=null)return found;}}return null;}
    @Test public void explicitShowExpandsMinimizedKeysWithoutReconnecting() {
        final int[] connections={0};
        AppKeyboard.bind(editor,new AppKeyboard.Provider(){public InputConnection connect(EditorInfo info){connections[0]++;return editor.onCreateInputConnection(info);}});
        assertTrue(AppKeyboard.show(editor));idle();
        KeyboardPanel keys=panel(activity.getWindow().getDecorView());
        View collapse=findDescription(keys,activity.getString(R.string.fime_collapse_keyboard));assertNotNull(collapse);collapse.performClick();idle();
        assertFalse(keys.findViewWithTag("q").isShown());
        assertTrue(AppKeyboard.show(editor));idle();
        assertTrue("An explicit input request expands letter keys",keys.findViewWithTag("q").isShown());
        assertEquals("Expanding keeps the current input connection",1,connections[0]);
        keys.findViewWithTag("q").performClick();assertEquals("q",editor.getText().toString());
    }
    @Test public void tappingFocusedAgentStyleEditorReopensKeysAndKeepsComposition() throws Exception {
        final int[] connections={0};
        AppKeyboard.bind(editor,new AppKeyboard.Provider(){
            public InputConnection connect(EditorInfo info){connections[0]++;return editor.onCreateInputConnection(info);}
            public boolean automatic(){return true;}
        });
        lifecycle.windowFocusChanged(true);idle();
        assertTrue(AppKeyboard.show(editor));idle();
        KeyboardPanel keys=panel(activity.getWindow().getDecorView());
        final boolean[] ready={false};SharedPinyinEngine.Receiver receiver=decoder->{assertNotNull(decoder);ready[0]=true;};
        SharedPinyinEngine.INSTANCE.request(activity,receiver);
        try {
            for(int i=0;i<200&&!ready[0];i++){Thread.sleep(10);idle();}assertTrue(ready[0]);
            FloatingKeyboardControllerTest.findText(keys,"EN/中").performClick();
            keys.findViewWithTag("n").performClick();keys.findViewWithTag("i").performClick();
            findDescription(keys,activity.getString(R.string.fime_collapse_keyboard)).performClick();idle();
            assertFalse(keys.findViewWithTag("q").isShown());
            tapEditor();
            assertTrue("Touching a still-focused prompt expands the minimized keys",keys.findViewWithTag("q").isShown());
            assertEquals(1,connections[0]);
            keys.findViewWithTag("SPACE").performClick();assertEquals("你",editor.getText().toString());
            AppKeyboard.hide(activity);tapEditor();assertTrue(AppKeyboard.showing(activity));
            KeyboardMode.setBuiltIn(activity,false);tapEditor();assertFalse(AppKeyboard.showing(activity));
        } finally {SharedPinyinEngine.INSTANCE.cancel(receiver);}
    }
    @Test public void automaticFocusKeepsMinimizedStateButExplicitNewTargetRevealsKeys(){
        assertTrue(AppKeyboard.show(editor));idle();
        KeyboardPanel keys=panel(activity.getWindow().getDecorView());
        findDescription(keys,activity.getString(R.string.fime_collapse_keyboard)).performClick();idle();
        EditText other=new EditText(activity);root.addView(other,new FrameLayout.LayoutParams(400,120));
        lifecycle.windowFocusChanged(true);other.requestFocus();idle();
        assertTrue(AppKeyboard.showing(activity));assertFalse(keys.findViewWithTag("q").isShown());
        assertTrue(AppKeyboard.show(other));idle();assertTrue(keys.findViewWithTag("q").isShown());
        keys.findViewWithTag("q").performClick();assertEquals("q",other.getText().toString());assertEquals("",editor.getText().toString());
    }
    void tapEditor(){
        int[] location=new int[2];editor.getLocationOnScreen(location);
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
            MotionEvent event=MotionEvent.obtain(0,1,action,location[0]+20,location[1]+20,0);
            activity.getWindow().getCallback().dispatchTouchEvent(event);event.recycle();
        }
        idle();
    }
    static View findDescription(View view,String value){
        if(value.contentEquals(view.getContentDescription()==null?"":view.getContentDescription()))return view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){View found=findDescription(((ViewGroup)view).getChildAt(i),value);if(found!=null)return found;}
        return null;
    }
    @Test public void modeDefaultCorruptionAndLayoutResetAreIndependent(){
        assertTrue(KeyboardMode.builtIn(activity));
        activity.getSharedPreferences("keyboard_mode",0).edit().putInt("mode",9).commit();assertTrue(KeyboardMode.builtIn(activity));
        activity.getSharedPreferences("keyboard_mode",0).edit().putString("mode","unknown").commit();assertTrue(KeyboardMode.builtIn(activity));
        KeyboardMode.setBuiltIn(activity,false);activity.getSharedPreferences("keyboard_layout",0).edit().clear().commit();assertFalse(KeyboardMode.builtIn(activity));
        assertFalse(KeyboardMode.builtIn(activity.createConfigurationContext(new android.content.res.Configuration())));
    }
    @Test public void commonEditorCommitsAndModeChangeRestoresSystemAttributes(){
        editor.setShowSoftInputOnFocus(true);assertTrue(AppKeyboard.show(editor));idle();
        assertFalse(editor.getShowSoftInputOnFocus());panel(activity.getWindow().getDecorView()).findViewWithTag("q").performClick();
        assertEquals("q",editor.getText().toString());KeyboardMode.setBuiltIn(activity,false);
        assertFalse(AppKeyboard.showing(activity));assertTrue(editor.getShowSoftInputOnFocus());
        int[] system={0};assertTrue(AppKeyboard.toggle(activity,editor,()->system[0]++));assertEquals(1,system[0]);assertFalse(AppKeyboard.showing(activity));
        KeyboardMode.setBuiltIn(activity,true);assertTrue(AppKeyboard.show(editor));assertTrue(AppKeyboard.showing(activity));
    }
    @Test public void focusedLocalEditorWinsOverSurfaceFallback(){
        View surface=new View(activity);surface.setFocusableInTouchMode(true);root.addView(surface,new FrameLayout.LayoutParams(800,400));
        final int[] calls={0};AppKeyboard.bind(surface,new AppKeyboard.Provider(){public InputConnection connect(EditorInfo info){calls[0]++;return new BaseInputConnection(surface,true);}});
        editor.requestFocus();assertTrue("Local editor holds focus",editor.hasFocus());assertTrue(editor.onCheckIsTextEditor());assertTrue(AppKeyboard.toggle(activity,surface,()->{}));assertEquals(0,calls[0]);
        panel(activity.getWindow().getDecorView()).findViewWithTag("q").performClick();assertEquals("q",editor.getText().toString());
    }
    @Test public void customEditorUsesProviderAndInvalidationBlocksOldSession(){
        View custom=new View(activity);custom.setFocusableInTouchMode(true);root.addView(custom,new FrameLayout.LayoutParams(400,200));
        BaseInputConnection content=new BaseInputConnection(custom,true);boolean[] current={true};
        AppKeyboard.bind(custom,new AppKeyboard.Provider(){public InputConnection connect(EditorInfo info){return content;}public boolean current(){return current[0];}});
        assertTrue(AppKeyboard.show(custom));idle();KeyboardPanel keys=panel(activity.getWindow().getDecorView());keys.findViewWithTag("q").performClick();assertEquals("q",content.getEditable().toString());
        current[0]=false;keys.findViewWithTag("w").performClick();assertEquals("q",content.getEditable().toString());assertFalse(AppKeyboard.showing(activity));
    }
    @Test public void dialogOwnsItsKeyboardAndCreatesActualNamedFile() throws Exception {
        assertTrue(AppKeyboard.show(editor));
        EditText name=new EditText(activity);AlertDialog dialog=new AlertDialog.Builder(activity).setView(name).create();AppKeyboard.bindDialog(dialog);dialog.show();
        try {
            name.requestFocus();idle();assertTrue(AppKeyboard.show(name));idle();
            KeyboardPanel keys=panel(dialog.getWindow().getDecorView());assertNotNull(keys);assertNotSame(keys,panel(activity.getWindow().getDecorView()));
            assertTrue("Dialog keyboard has usable height",keys.getHeight()>=212);
            assertTrue("Keys remain tappable",keys.findViewWithTag("q").getHeight()>=24);
            keys.findViewWithTag("q").performClick();assertEquals("q",name.getText().toString());assertEquals("",editor.getText().toString());
            final boolean[] ready={false};SharedPinyinEngine.Receiver receiver=decoder->{assertNotNull(decoder);ready[0]=true;};
            SharedPinyinEngine.INSTANCE.request(activity,receiver);
            for(int i=0;i<200&&!ready[0];i++){Thread.sleep(10);idle();}assertTrue("Offline decoder ready",ready[0]);
            name.setText("");
            FloatingKeyboardControllerTest.findText(keys,"EN/中").performClick();
            for(char c:"nihao".toCharArray())keys.findViewWithTag(String.valueOf(c)).performClick();
            keys.findViewWithTag("SPACE").performClick();assertEquals("你好",name.getText().toString());
            SharedPinyinEngine.INSTANCE.cancel(receiver);
            java.io.File file=new java.io.File(activity.getCacheDir(),name.getText()+".txt");assertTrue(file.createNewFile());assertTrue(file.isFile());assertTrue(file.delete());
        } finally { AppKeyboard.unregister(dialog.getWindow());dialog.dismiss(); }
    }
    @Test public void backgroundLayoutAndDetachmentRestoreOriginalInputPolicy(){
        assertTrue(AppKeyboard.show(editor));assertFalse(editor.getShowSoftInputOnFocus());
        AppKeyboard.hide(activity);editor.requestLayout();idle();assertTrue(editor.getShowSoftInputOnFocus());
        assertTrue(AppKeyboard.show(editor));root.removeView(editor);idle();assertTrue(editor.getShowSoftInputOnFocus());assertFalse(AppKeyboard.showing(activity));
    }
    @Test public void readOnlyViewCannotPretendToAcceptInput(){View view=new View(activity);root.addView(view);assertFalse(AppKeyboard.show(view));}
    @Test public void unregisterRestoresCallbackAndDoesNotStackPanels(){Window.Callback callback=activity.getWindow().getCallback();AppKeyboard.register(activity,activity.getWindow());assertSame(callback,activity.getWindow().getCallback());assertTrue(AppKeyboard.show(editor));AppKeyboard.unregister(activity.getWindow());assertNull(panel(activity.getWindow().getDecorView()));}
}
