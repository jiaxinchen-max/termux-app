package com.termux.floatingime;

import android.app.Activity;
import android.os.Looper;
import android.os.SystemClock;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30,qualifiers="w800dp-h400dp-land-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
public class FloatingKeyboardControllerTest {
    ActivityController<Activity> lifecycle;
    Activity activity;
    FrameLayout host;
    View content;
    FloatingKeyboardController keyboard;
    Engine engine;
    Recording connection;
    int systemCalls,touches;
    @Before public void setup(){
        lifecycle=Robolectric.buildActivity(Activity.class).setup().visible();activity=lifecycle.get();
        activity.setTheme(R.style.fime_KeyboardSettingsTheme);
        activity.getSharedPreferences("keyboard_layout",0).edit().clear().putBoolean("chinese",false).commit();
        host=new FrameLayout(activity);content=new View(activity);content.setFocusableInTouchMode(true);
        content.setOnTouchListener((v,e)->{touches++;return true;});
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-1);lp.bottomMargin=7;host.addView(content,lp);activity.setContentView(host);
        engine=new Engine();connection=new Recording(content);
        keyboard=new FloatingKeyboardController(activity,host,content,()->{assertFalse(keyboard.isShowing());systemCalls++;},engine);
        layout();
    }
    @After public void cleanup(){keyboard.close();lifecycle.pause().stop().destroy();}
    void show(){keyboard.show(content,connection,new EditorInfo(),()->true);layout();}
    void layout(){Shadows.shadowOf(Looper.getMainLooper()).idle();}
    KeyboardPanel panel(){for(int i=0;i<host.getChildCount();i++){View child=host.getChildAt(i);if(child instanceof FrameLayout && ((FrameLayout)child).getChildCount()>0 && ((FrameLayout)child).getChildAt(0) instanceof KeyboardPanel)return (KeyboardPanel)((FrameLayout)child).getChildAt(0);}throw new AssertionError("No panel");}

    @Test public void floatingPreservesHostGeometryAndOutsideTouchPassesThrough(){
        int width=content.getWidth(),height=content.getHeight();show();assertEquals(width,content.getWidth());assertEquals(height,content.getHeight());assertEquals(7,((FrameLayout.LayoutParams)content.getLayoutParams()).bottomMargin);
        MotionEvent down=MotionEvent.obtain(0,0,MotionEvent.ACTION_DOWN,2,2,0),up=MotionEvent.obtain(0,10,MotionEvent.ACTION_UP,2,2,0);
        assertTrue(host.dispatchTouchEvent(down));assertTrue(host.dispatchTouchEvent(up));down.recycle();up.recycle();assertEquals(2,touches);
    }
    @Test public void keyboardTouchReachesOnlyInputTarget(){
        show();panel().findViewWithTag("q").performClick();assertEquals("q",connection.text);assertEquals(0,touches);
    }
    @Test public void compactBottomKeysRouteNavigationToTheActiveConnection(){
        show();
        for(String token:new String[]{"HOME","END","LEFT","RIGHT"})panel().findViewWithTag(token).performClick();
        assertEquals(Arrays.asList("D122","U122","D123","U123","D21","U21","D22","U22"),connection.events);
        assertEquals("",connection.text);assertEquals(0,touches);
    }
    @Test @Config(sdk=30,qualifiers="w411dp-h914dp-port-mdpi")
    public void portraitDefaultIsCompactAndPageChangesPreserveAutomaticHeight(){
        show();assertEquals(260,panel().getHeight());int hostHeight=content.getHeight();
        panel().findViewWithTag("PAGE:3").performClick();layout();assertEquals(351,panel().getHeight());
        panel().findViewWithTag("PAGE:0").performClick();layout();assertEquals(260,panel().getHeight());
        assertEquals(hostHeight,content.getHeight());assertEquals(0,new KeyboardPreferences(activity,false).height,0);
        findText(panel(),"EN/中").performClick();layout();assertEquals(0,new KeyboardPreferences(activity,false).height,0);
        keyboard.hide();connection=new Recording(content);show();assertTrue(panel().getHeight()<=284);
    }
    @Test public void hideReleasesModifiersToOldConnectionAndClosesIt(){
        show();panel().findViewWithTag("CTRL").performClick();assertEquals(Arrays.asList("D113"),connection.events);keyboard.hide();assertEquals(Arrays.asList("D113","U113"),connection.events);assertTrue(connection.closed);assertEquals(1,engine.cancels);
    }
    @Test public void switchingControllersReleasesFirstBeforeSecondReceivesInput(){
        show();panel().findViewWithTag("ALT").performClick();
        FloatingKeyboardController second=new FloatingKeyboardController(activity,host,content,()->{},new Engine());
        Recording next=new Recording(content);try{second.show(content,next,new EditorInfo(),()->true);assertFalse(keyboard.isShowing());assertTrue(connection.closed);assertEquals(Arrays.asList("D57","U57"),connection.events);assertTrue(next.events.isEmpty());}finally{second.close();}
    }
    @Test public void dockIsExplicitAndRestoresOriginalMarginWithoutAccumulation(){
        KeyboardSettings.floating(activity,false);show();
        assertNull(findText(panel(),activity.getString(R.string.fime_dock)));
        assertNull(findText(panel(),activity.getString(R.string.fime_floating)));
        int margin=((FrameLayout.LayoutParams)content.getLayoutParams()).bottomMargin;assertTrue(margin>7);layout();assertEquals(margin,((FrameLayout.LayoutParams)content.getLayoutParams()).bottomMargin);keyboard.hide();assertEquals(7,((FrameLayout.LayoutParams)content.getLayoutParams()).bottomMargin);
        KeyboardSettings.floating(activity,true);connection=new Recording(content);show();assertEquals(7,((FrameLayout.LayoutParams)content.getLayoutParams()).bottomMargin);
    }
    @Test public void lostFocusReleasesHeldKeys(){
        show();panel().findViewWithTag("SHIFT").performClick();host.getChildAt(1).onWindowFocusChanged(false);assertFalse(keyboard.isShowing());assertEquals(Arrays.asList("D59","U59"),connection.events);
    }
    @Test public void editorFocusChangeHidesAndRestoresSoftInputPolicy(){
        EditText editor=new EditText(activity);editor.setShowSoftInputOnFocus(true);host.addView(editor,new FrameLayout.LayoutParams(200,60));keyboard.showEditor(editor);assertFalse(editor.getShowSoftInputOnFocus());content.requestFocus();assertFalse(keyboard.isShowing());assertTrue(editor.getShowSoftInputOnFocus());
    }
    @Test public void settingsShortcutHidesBeforeOpeningAndBackDismisses(){
        show();keyboard.useSystemKeyboard();assertEquals(0,systemCalls);assertEquals(KeyboardSettingsActivity.class.getName(),Shadows.shadowOf(activity).getNextStartedActivity().getComponent().getClassName());assertTrue(connection.closed);connection=new Recording(content);show();assertTrue(keyboard.back());assertFalse(keyboard.isShowing());assertFalse(keyboard.back());
    }
    @Test public void invalidTargetAndLateDecoderCannotSendText(){
        keyboard.show(content,connection,new EditorInfo(),()->false);layout();panel().findViewWithTag("q").performClick();assertFalse(keyboard.isShowing());engine.receiver.ready(new InputSessionTest.FakeDecoder());assertEquals("",connection.text);assertFalse(keyboard.isShowing());
    }
    @Test public void hidingCancelsRepeatsAndRepeatedShowDoesNotStackViews(){
        show();View key=panel().findViewWithTag("BACKSPACE");MotionEvent down=MotionEvent.obtain(SystemClock.uptimeMillis(),SystemClock.uptimeMillis(),0,3,3,0);key.dispatchTouchEvent(down);down.recycle();keyboard.hide();int events=connection.events.size();Shadows.shadowOf(Looper.getMainLooper()).idleFor(1,TimeUnit.SECONDS);assertEquals(events,connection.events.size());connection=new Recording(content);show();assertEquals(2,host.getChildCount());keyboard.close();assertEquals(1,host.getChildCount());
    }
    @Test public void editTextAdapterCommitsChineseWithoutSystemIme(){
        EditText editor=new EditText(activity);host.addView(editor,new FrameLayout.LayoutParams(200,60));keyboard.showEditor(editor);layout();engine.receiver.ready(new InputSessionTest.FakeDecoder());
        findText(panel(),"EN/中").performClick();
        for(char c:"nihao".toCharArray())panel().findViewWithTag(String.valueOf(c)).performClick();
        assertEquals("",editor.getText().toString());
        panel().findViewWithTag("SPACE").performClick();
        assertEquals("你好",editor.getText().toString());assertFalse(editor.getShowSoftInputOnFocus());
    }
    static TextView findText(View view,String text){if(view instanceof TextView && ((TextView)view).getText().toString().equals(text))return (TextView)view;if(view instanceof ViewGroup){ViewGroup g=(ViewGroup)view;for(int i=0;i<g.getChildCount();i++){TextView found=findText(g.getChildAt(i),text);if(found!=null)return found;}}return null;}
    static final class Engine implements SharedPinyinEngine.Source{SharedPinyinEngine.Receiver receiver;int cancels;public void request(android.content.Context c,SharedPinyinEngine.Receiver r){receiver=r;}public void cancel(SharedPinyinEngine.Receiver r){cancels++;}}
    static final class Recording extends BaseInputConnection{List<String> events=new ArrayList<>();String text="";boolean closed;Recording(View v){super(v,false);}@Override public boolean commitText(CharSequence t,int cursor){text+=t;return true;}@Override public boolean sendKeyEvent(KeyEvent e){events.add((e.getAction()==0?"D":"U")+e.getKeyCode());return true;}@Override public void closeConnection(){closed=true;}}
}
