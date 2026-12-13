package com.termux.ui.activity;

import android.app.Activity;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import com.termux.ui.R;
import com.termux.ui.ide.*;
import com.termux.shared.termux.extrakeys.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30) @LooperMode(LooperMode.Mode.PAUSED)
public class IdeAgentKeysBarTest {
    @Test public void agentKeysShareLayoutsRouteNativeTextAndLeaveWorkspaceDimensionsUnchanged()throws Exception {
        try(ActivityController<Activity> lifecycle=Robolectric.buildActivity(Activity.class).setup().visible()){
            Activity activity=lifecycle.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);lifecycle.windowFocusChanged(true);
            IdeEditorSettings settings=new IdeEditorSettings();settings.extraKeysLayout="[[['CTRL','SHIFT','a','ENTER','BKSP'],['UP','DOWN','HOME','END']],[['z','1']]]";settings.save(activity);
            activity.getSharedPreferences(IdeEditorSettings.PREFERENCES,0).edit().putInt("keyboardPage",2).apply();
            FrameLayout root=new FrameLayout(activity),layer=new FrameLayout(activity),composer=new FrameLayout(activity);composer.setId(R.id.ide_agent_composer);
            EditText input=new EditText(activity);input.setId(R.id.ide_agent_prompt);input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);composer.addView(input,new FrameLayout.LayoutParams(-1,100));layer.addView(composer,new FrameLayout.LayoutParams(-1,160,Gravity.BOTTOM));root.addView(layer,new FrameLayout.LayoutParams(-1,-1));activity.setContentView(root);layout(root);input.requestFocus();
            java.util.List<String> navigation=new java.util.ArrayList<>();
            try(IdeImeController ime=new IdeImeController(activity,root,focus->null);IdeAgentKeysBar keys=new IdeAgentKeysBar(activity,root,input,()->true,ime,key->{if(!java.util.Arrays.asList("UP","DOWN","HOME","END").contains(key))return false;navigation.add(key);return true;})){
                ime.layer(layer);int[] origin=new int[2];root.getLocationOnScreen(origin);int edge=origin[1]+500;
                keys.position(input,300,edge);layout(root);keys.position(input,300,edge);
                assertEquals(View.VISIBLE,keys.getVisibility());int height=keys.reservedHeight(input);assertTrue(height>0);
                ime.apply(input,300,origin[1],edge-height);int[] at=new int[2];keys.getLocationOnScreen(at);assertEquals(edge,at[1]+keys.getHeight());assertEquals(800,layer.getMeasuredHeight());assertTrue(input.hasFocus());
                IdeEditorKeyboardView pager=(IdeEditorKeyboardView)keys.getChildAt(0);assertEquals(2,pager.getAdapter().getCount());
                input.setText("ab");input.setSelection(2);
                java.lang.reflect.Method canInput=IdeAgentKeysBar.class.getDeclaredMethod("canInput");canInput.setAccessible(true);
                assertTrue("canInput focus="+input.hasFocus()+", shown="+input.isShown()+", window="+activity.hasWindowFocus()+", paging="+pager.isPaging(),(Boolean)canInput.invoke(keys));
                assertNotNull("Missing native input connection",input.onCreateInputConnection(new android.view.inputmethod.EditorInfo()));
                press(pager,"a");assertEquals("aba",input.getText().toString());
                press(pager,"CTRL");press(pager,"a");assertEquals(0,input.getSelectionStart());assertEquals(3,input.getSelectionEnd());press(pager,"CTRL");
                press(pager,"SHIFT");press(pager,"a");press(pager,"a");assertEquals("AA",input.getText().toString());press(pager,"SHIFT");
                press(pager,"ENTER");assertEquals("AA\n",input.getText().toString());press(pager,"BKSP");assertEquals("AA",input.getText().toString());
                for(String key:java.util.Arrays.asList("UP","DOWN","HOME","END"))press(pager,key);
                assertEquals(java.util.Arrays.asList("UP","DOWN","HOME","END"),navigation);assertEquals("AA",input.getText().toString());
                pager.setCurrentItem(1,false);layout(root);keys.position(input,300,edge);press(pager,"z");assertEquals("AAz",input.getText().toString());
                assertEquals(1,activity.getSharedPreferences(IdeEditorSettings.PREFERENCES,0).getInt("agentKeyboardPage",-1));assertEquals(2,activity.getSharedPreferences(IdeEditorSettings.PREFERENCES,0).getInt("keyboardPage",-1));
                freezePan(ime);float beforeResize=layer.getTranslationY();ime.apply(input,180,origin[1],origin[1]+620-height);
                assertTrue("Changed IME height must release navigation freeze",layer.getTranslationY()>beforeResize);
                freezePan(ime);keys.position(input,0,origin[1]+800);layout(root);ime.apply(input,0,origin[1],origin[1]+800-height);
                assertEquals(View.VISIBLE,keys.getVisibility());assertEquals("Hidden IME must restore the whole workspace",0,layer.getTranslationY(),0);
                assertEquals(height,((ViewGroup.MarginLayoutParams)composer.getLayoutParams()).bottomMargin);
                int[] composerAt=new int[2],keysAt=new int[2];composer.getLocationOnScreen(composerAt);keys.getLocationOnScreen(keysAt);
                assertEquals("Persistent keys must not cover the composer",keysAt[1],composerAt[1]+composer.getHeight());
                activity.getSharedPreferences(IdeEditorSettings.PREFERENCES,0).edit().putBoolean("extraKeys",false).apply();
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
                keys.position(input,0,origin[1]+800);ime.apply(input,0,origin[1],origin[1]+800);assertEquals(View.GONE,keys.getVisibility());assertEquals(0,keys.reservedHeight(input));assertEquals(0,layer.getTranslationY(),0);
                assertEquals(0,((ViewGroup.MarginLayoutParams)composer.getLayoutParams()).bottomMargin);
                press(pager,"z");assertEquals("AAz",input.getText().toString());
            }
            assertEquals(1,root.getChildCount());
        }
    }
    private static void freezePan(IdeImeController ime){
        long now=android.os.SystemClock.uptimeMillis();MotionEvent down=MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,100,300,0),move=MotionEvent.obtain(now,now+20,MotionEvent.ACTION_MOVE,100,420,0);
        try{ime.touch(down);ime.touch(move);}finally{down.recycle();move.recycle();}
    }
    private static void press(IdeEditorKeyboardView pager,String key){ExtraKeysView grid=pager.keys();assertNotNull(grid);for(int i=0;i<grid.getChildCount();i++)if(key.contentEquals(grid.getChildAt(i).getContentDescription())){grid.getChildAt(i).performClick();return;}fail("No key "+key);}
    private static void layout(View view){view.measure(View.MeasureSpec.makeMeasureSpec(400,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY));view.layout(0,0,400,800);}
}
