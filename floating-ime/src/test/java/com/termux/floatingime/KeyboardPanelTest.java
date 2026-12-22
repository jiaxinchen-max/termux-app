package com.termux.floatingime;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.Shadows;
import java.io.*;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30,qualifiers="mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) @LooperMode(LooperMode.Mode.PAUSED)
public class KeyboardPanelTest {
    private Context context;
    private Actions actions;
    private KeyboardPanel panel;
    @Before public void setup(){context=RuntimeEnvironment.getApplication();context.setTheme(R.style.fime_KeyboardSettingsTheme);context.getSharedPreferences("keyboard_layout",0).edit().clear().commit();actions=new Actions();panel=new KeyboardPanel(context,actions);}
    @Test public void tapEmitsExactlyOnePressAndRelease(){
        measure(600,300);View key=panel.findViewWithTag("q");touch(key,MotionEvent.ACTION_DOWN);assertEquals(1,actions.presses);assertEquals(0,actions.releases);touch(key,MotionEvent.ACTION_UP);assertEquals(1,actions.presses);assertEquals(1,actions.releases);
    }
    @Test public void cancelledTouchStopsRepeatAndRequestsRelease(){
        measure(600,300);View key=panel.findViewWithTag("BACKSPACE");touch(key,MotionEvent.ACTION_DOWN);Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(500,TimeUnit.MILLISECONDS);assertTrue(actions.presses>1);touch(key,MotionEvent.ACTION_CANCEL);int count=actions.presses;Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(1000,TimeUnit.MILLISECONDS);assertEquals(count,actions.presses);assertEquals(1,actions.releases);assertTrue(actions.cancels>0);
    }
    @Test public void accessibilityClickEmitsOneKeyPair(){View key=panel.findViewWithTag("q");key.performClick();assertEquals(1,actions.presses);assertEquals(1,actions.releases);}
    @Test public void cursorKeysShareCompactBottomRowWithoutAddingHeight() throws Exception {
        InputSession session=new InputSession();session.attach(new InputSessionTest.Recording(),new EditorInfo());
        session.decoder(new InputSessionTest.FakeDecoder());
        for(boolean nine:new boolean[]{false,true}) {
            assertTrue(session.layout(nine));panel.update(session,new KeyboardPreferences(context,false),0);
            for(int page:new int[]{0,1,2}) {
                panel.findViewWithTag("PAGE:"+page).performClick();
                assertEquals(260,panel.preferredHeight());
                for(int width:new int[]{292,360,800}) {
                    measure(width,260);assertBounds(panel,panel);
                    ViewGroup bottom=(ViewGroup)panel.findViewWithTag("SPACE").getParent();
                    assertEquals(8,bottom.getChildCount());
                    for(String token:new String[]{"HOME","END","LEFT","RIGHT"}) {
                        TextView key=panel.findViewWithTag(token);assertNotNull(key);assertSame(bottom,key.getParent());
                        assertTrue(displayed(key));assertTrue(key.getWidth()>=20);
                        assertTrue("Clipped key: "+key.getText(),key.getPaint().measureText(key.getText().toString())<=key.getWidth()-key.getPaddingLeft()-key.getPaddingRight());
                    }
                }
            }
        }
        panel.findViewWithTag("PAGE:0").performClick();
        measure(360,260);
        snapshot("keyboard-cursor-bottom-portrait.png",360,260);
        measure(800,260);
        snapshot("keyboard-cursor-bottom-landscape.png",800,260);
        session.detach();
    }
    @Test public void bottomCursorTapEmitsOnePairAndArrowsStopRepeatingAfterCancel(){
        measure(360,260);
        for(String token:new String[]{"HOME","END","LEFT","RIGHT"}) {
            int presses=actions.presses,releases=actions.releases;
            View key=panel.findViewWithTag(token);touch(key,MotionEvent.ACTION_DOWN);touch(key,MotionEvent.ACTION_UP);
            assertEquals(presses+1,actions.presses);assertEquals(releases+1,actions.releases);
        }
        for(String token:new String[]{"LEFT","RIGHT"}) {
            View key=panel.findViewWithTag(token);int start=actions.presses;
            touch(key,MotionEvent.ACTION_DOWN);Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(550,TimeUnit.MILLISECONDS);
            assertTrue(actions.presses>start+1);touch(key,MotionEvent.ACTION_CANCEL);int end=actions.presses;
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(1000,TimeUnit.MILLISECONDS);assertEquals(end,actions.presses);
        }
    }
    @Test public void switchingPagesReleasesHeldBottomArrowAndStopsRepeat(){
        measure(360,260);View left=panel.findViewWithTag("LEFT");touch(left,MotionEvent.ACTION_DOWN);
        panel.findViewWithTag("PAGE:1").performClick();assertEquals(1,actions.releases);int presses=actions.presses;
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(1000,TimeUnit.MILLISECONDS);assertEquals(presses,actions.presses);
    }
    @Test public void pendingCommitDoesNotSwallowAnExistingTouchRelease(){
        class Target extends android.view.inputmethod.BaseInputConnection implements AsyncTextInput {
            Target(){super(new View(context),true);}
            public boolean submitText(String text,Callback callback){return true;}
        }
        InputSession session=new InputSession();session.attach(new Target(),new EditorInfo());
        session.language(false);measure(600,300);
        View key=panel.findViewWithTag("q");touch(key,MotionEvent.ACTION_DOWN);
        session.press("a");assertTrue(session.sending());
        panel.update(session,new KeyboardPreferences(context,false),0);
        touch(key,MotionEvent.ACTION_UP);assertEquals(1,actions.releases);
        session.detach();
    }
    @Test public void collapsedPanelKeepsToolbarAndHidesKeys(){KeyboardPreferences p=new KeyboardPreferences(context,false);p.collapsed=true;InputSession s=new InputSession();panel.update(s,p,0);measure(292,40);assertFalse(displayed(panel.findViewWithTag("q")));assertTrue(panel.getChildAt(0).getVisibility()==View.VISIBLE);}
    @Test public void portraitAndLandscapeViewsFitAndRender() throws Exception {
        render(360,640,"portrait");render(800,360,"landscape");
    }
    @Test public void nineKeyGridAndDisambiguationFitBothOrientations() throws Exception {
        for(int[] size:new int[][]{{360,640},{800,360}}) {
            InputSession session=new InputSession();session.attach(new InputSessionTest.Recording(),new EditorInfo());
            session.decoder(new PinyinDecoder(){
                public String[] spellings(){return new String[]{"ni","mi","hao","gao","gan"};}
                public State search(String raw){return new State(1,0,2,raw.length(),0,"你好");}
                public State choose(int index){return search("nihao");}
                public String candidate(int index){return index==0?"你好":"";}
                public void close(){}
            });
            assertTrue(session.layout(true));for(char c:"64426".toCharArray())session.press("T9:"+c);
            KeyboardPreferences prefs=new KeyboardPreferences(context,size[0]>size[1]);prefs.nineKey=true;
            panel.update(session,prefs,0);
            FloatingGeometry.Box b=FloatingGeometry.place(0,0,size[0],size[1],1,true,false,prefs.x,prefs.y,prefs.width,prefs.height);
            measure(b.width,b.height);assertBounds(panel,panel);
            TextView key=panel.findViewWithTag("T9:6");assertNotNull(key);assertTrue(displayed(key));
            assertTrue(key.getWidth()>=60);assertTrue(key.getHeight()>=24);
            assertEquals("6 MNO",key.getText().toString());assertNull(panel.findViewWithTag("q"));
            Bitmap image=Bitmap.createBitmap(b.width,b.height,Bitmap.Config.ARGB_8888);panel.draw(new Canvas(image));
            File file=new File(System.getProperty("floatingime.test.evidence"),"keyboard-t9-"+size[0]+".png");
            try(FileOutputStream output=new FileOutputStream(file)){assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,output));}
            image.recycle();session.detach();
        }
    }
    @Test public void languageAndLayoutAreNormalBottomKeysAndDoNotEmitText(){
        measure(600,300);
        TextView language=FloatingKeyboardControllerTest.findText(panel,"中/EN");
        TextView layout=FloatingKeyboardControllerTest.findText(panel,"9/26");
        assertNotNull(language);assertNotNull(layout);assertSame(language.getParent(),layout.getParent());
        assertSame(language.getParent(),panel.findViewWithTag("SPACE").getParent());
        assertNotSame(panel.getChildAt(0),language.getParent());
        language.performClick();layout.performClick();assertEquals(1,actions.languages);assertEquals(1,actions.layouts);assertEquals(0,actions.presses);
        assertNotNull(panel.findViewWithTag("CTRL"));assertNotNull(panel.findViewWithTag("ALT"));assertNotNull(panel.findViewWithTag("TAB"));
    }
    @Test public void pageKeysFormOneLeftColumnAndNeverEmitTheirLabels(){
        measure(411,260);View first=panel.findViewWithTag("PAGE:0");
        for(int i=0;i<4;i++) {
            View key=panel.findViewWithTag("PAGE:"+i);assertSame(first.getParent(),key.getParent());
            assertEquals(LinearLayout.VERTICAL,((LinearLayout)key.getParent()).getOrientation());
            key.performClick();measure(411,panel.preferredHeight());assertBounds(panel,panel);assertTrue(key.isSelected());
        }
        assertNotNull(panel.findViewWithTag("F12"));assertNotNull(panel.findViewWithTag("LEFT"));
        first.performClick();assertNotNull(panel.findViewWithTag("q"));assertEquals(0,actions.presses);
        assertNotSame(first.getParent(),panel.findViewWithTag("SPACE").getParent());
        assertEquals(8,((ViewGroup)panel.findViewWithTag("SPACE").getParent()).getChildCount());
    }
    @Test public void portraitRowsStayCompactWhileActiveCompositionCanExpand() throws Exception {
        InputSession s=new InputSession();s.attach(new InputSessionTest.Recording(),new EditorInfo());s.language(false);
        KeyboardPreferences p=new KeyboardPreferences(context,false);panel.update(s,p,0);
        FloatingGeometry.Box b=FloatingGeometry.place(0,0,411,880,1,true,false,p.x,p.y,p.width,p.height,panel.preferredHeight(),panel.minimumHeight());
        assertEquals(260,b.height);measure(b.width,b.height);View q=panel.findViewWithTag("q");
        assertTrue(q.getHeight()>=48 && q.getHeight()<=56);assertBounds(panel,panel);
        assertFalse(displayed(FloatingKeyboardControllerTest.findText(panel,"")));
        assertNull(FloatingKeyboardControllerTest.findText(panel,context.getString(R.string.fime_english_hint)));
        snapshot("keyboard-compact-idle.png",b.width,b.height);
        s.language(true);s.decoder(new InputSessionTest.FakeDecoder());for(char c:"nihao".toCharArray())s.press(String.valueOf(c));
        panel.update(s,p,0);assertTrue(panel.preferredHeight()>260);measure(b.width,panel.preferredHeight());assertBounds(panel,panel);
        assertTrue(displayed(FloatingKeyboardControllerTest.findText(panel,"nihao")));
        snapshot("keyboard-compact-composition.png",b.width,panel.preferredHeight());
        s.detach();
    }
    @Test public void errorAndProgressRemainVisibleWithoutIdleInstructionRow(){
        InputSession s=new InputSession();s.attach(new android.view.inputmethod.BaseInputConnection(new View(context),true){
            @Override public boolean commitText(CharSequence text,int cursor){return false;}
        },new EditorInfo());s.language(false);s.press("a");panel.update(s,new KeyboardPreferences(context,false),0);
        assertTrue(displayed(FloatingKeyboardControllerTest.findText(panel,context.getString(R.string.fime_input_rejected))));
        s.detach();
        class PendingTarget extends android.view.inputmethod.BaseInputConnection implements AsyncTextInput {
            PendingTarget(){super(new View(context),true);}
            public boolean submitText(String text,Callback callback){return true;}
        }
        s.attach(new PendingTarget(),new EditorInfo());s.language(false);s.press("a");
        panel.update(s,new KeyboardPreferences(context,false),0);
        assertTrue(displayed(FloatingKeyboardControllerTest.findText(panel,context.getString(R.string.fime_input_sending))));
        s.detach();
    }
    private void snapshot(String name,int width,int height) throws Exception {
        File directory=new File(System.getProperty("floatingime.test.evidence"));directory.mkdirs();
        Bitmap bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);panel.draw(new Canvas(bitmap));
        try(FileOutputStream output=new FileOutputStream(new File(directory,name))){assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,output));}
        bitmap.recycle();
    }
    private void render(int width,int height,String name) throws Exception {
        boolean landscape=width>height;KeyboardPreferences p=new KeyboardPreferences(context,landscape);
        InputSession s=new InputSession();s.attach(new InputSessionTest.Recording(),new EditorInfo());s.decoder(new InputSessionTest.FakeDecoder());
        for(char c:"nihao".toCharArray())s.press(String.valueOf(c));panel.update(s,p,0);
        FloatingGeometry.Box b=FloatingGeometry.place(0,0,width,height,1,true,false,p.x,p.y,p.width,p.height);
        FrameLayout root=new FrameLayout(context);root.setBackgroundColor(0xff4a555b);FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(b.width,b.height);lp.leftMargin=b.x;lp.topMargin=b.y;
        root.addView(panel,lp);root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));root.layout(0,0,width,height);
        assertBounds(panel,panel);assertTrue(panel.getBottom()<=height);assertTrue(panel.getRight()<=width);
        Bitmap image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);root.draw(new Canvas(image));
        int[] pixels=new int[width*height];image.getPixels(pixels,0,width,0,0,width,height);int foreground=0;
        for(int pixel:pixels)if(pixel!=0xff4a555b)foreground++;
        assertTrue("Actual panel must be rendered",foreground>b.width*b.height/2);
        TextView q=panel.findViewWithTag("q");int qx=0,qy=0;
        for(View v=q;v!=root;v=(View)v.getParent()){qx+=v.getLeft();qy+=v.getTop();}
        int glyphs=0;for(int py=qy;py<qy+q.getHeight();py++)for(int px=qx;px<qx+q.getWidth();px++){
            int color=image.getPixel(px,py);if(android.graphics.Color.red(color)>220 && android.graphics.Color.green(color)>220 && android.graphics.Color.blue(color)>220)glyphs++;
        }
        assertTrue("Key label must render: text="+q.getText()+" size="+q.getTextSize()+" color="+Integer.toHexString(q.getCurrentTextColor())+" bounds="+q.getWidth()+"x"+q.getHeight()+" layout="+q.getLayout(),glyphs>0);
        File dir=new File(System.getProperty("floatingime.test.evidence"));assertTrue(dir.isDirectory()||dir.mkdirs());
        try(FileOutputStream out=new FileOutputStream(new File(dir,"keyboard-"+name+".png"))){assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,out));}
        root.removeView(panel);image.recycle();s.detach();
    }
    private void assertBounds(View root,View current){
        if(!displayed(current))return;
        if(current instanceof TextView){assertTrue(current.getWidth()>0);assertTrue(current.getHeight()>0);}
        if(current instanceof ViewGroup){ViewGroup g=(ViewGroup)current;for(int i=0;i<g.getChildCount();i++){View child=g.getChildAt(i);if(child.getVisibility()!=View.GONE){assertTrue(child.getBottom()<=g.getHeight()+1);assertTrue(child.getTop()>=0);if(!(g instanceof HorizontalScrollView))assertTrue(child.getRight()<=g.getWidth()+1);}assertBounds(root,child);}}
    }
    private static boolean displayed(View view){for(View current=view;current!=null;){if(current.getVisibility()!=View.VISIBLE)return false;android.view.ViewParent parent=current.getParent();current=parent instanceof View?(View)parent:null;}return true;}
    private void measure(int w,int h){panel.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));panel.layout(0,0,w,h);}
    private void touch(View view,int action){MotionEvent event=MotionEvent.obtain(SystemClock.uptimeMillis(),SystemClock.uptimeMillis(),action,Math.max(1,view.getWidth()/2),Math.max(1,view.getHeight()/2),0);view.dispatchTouchEvent(event);event.recycle();}
    private static final class Actions implements KeyboardPanel.Listener {
        int presses,releases,cancels,languages,layouts;
        public void press(String key){presses++;}public void release(String key){releases++;}public void cancel(){cancels++;}
        public void layoutChanged(){}
        public void candidate(int index){}public void page(int d){}public void language(){languages++;}public void keyboardLayout(){layouts++;}public void dock(){}public void collapse(){}
        public void move(float x,float y,boolean f){}public void resize(float x,float y,boolean f){}public void preference(int which,float value){}public void switchInputMethod(){}
    }
}
