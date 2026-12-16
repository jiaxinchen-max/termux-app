package com.termux.ui.ide;

import android.graphics.*;
import android.os.Looper;
import android.view.*;
import io.github.rosemoe.sora.event.ClickEvent;
import io.github.rosemoe.sora.text.CharPosition;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
@GraphicsMode(GraphicsMode.Mode.NATIVE) @LooperMode(LooperMode.Mode.PAUSED)
public class IdeEditorGutterTest {
    private IdeCodeEditor editor;
    @Before public void create(){new IdeEditorSettings().save(RuntimeEnvironment.getApplication());editor=new IdeCodeEditor(RuntimeEnvironment.getApplication(),"Demo.java");}
    @After public void close(){editor.release();RuntimeEnvironment.getApplication().getSharedPreferences(IdeEditorSettings.PREFERENCES,0).edit().clear().commit();}
    private void open(String text)throws Exception{
        editor.setText(text);editor.measure(View.MeasureSpec.makeMeasureSpec(480,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(700,View.MeasureSpec.EXACTLY));editor.layout(0,0,480,700);
        for(int i=0;i<300;i++){Shadows.shadowOf(Looper.getMainLooper()).idle();if(editor.isLayoutReady())return;Thread.sleep(10);}fail("Layout not ready");
    }
    @Test public void digitsGrowAtDecimalBoundariesAndFollowFontSizeWithoutBlankColumns()throws Exception{
        float last=0;
        for(int lines:new int[]{9,10,99,100,999,1000}){
            open("\n".repeat(lines-1));float width=editor.numberGutterWidth();
            assertTrue(width>0);assertTrue(width>=last);if(lines==10||lines==100||lines==1000)assertTrue(width>last);last=width;
            assertEquals(width,editor.foldingGutterStart(),.01f);assertEquals(width+12*editor.getDpUnit(),editor.measureLineNumber(),.01f);
            Paint digits=new Paint();digits.setTypeface(editor.getTypefaceLineNumber());digits.setTextSize(editor.getTextSizePx());assertTrue(width>=digits.measureText(String.valueOf(lines)));
        }
        float before=editor.numberGutterWidth();editor.setTextSizePx(editor.getTextSizePx()*1.5f);assertTrue(editor.numberGutterWidth()>before);
        IdeEditorSettings settings=IdeEditorSettings.load(editor.getContext());settings.folding=false;settings.save(editor.getContext());editor.reloadSettings();
        assertEquals(editor.numberGutterWidth(),editor.measureLineNumber(),.01f);
        editor.debugGutter(line->{});assertEquals(12*editor.getDpUnit()+editor.numberGutterWidth(),editor.measureLineNumber(),.01f);
        editor.debugGutter(null);assertEquals(editor.numberGutterWidth(),editor.measureLineNumber(),.01f);
    }
    @Test public void rendererPlacesNumbersBetweenBreakpointAndFoldWithPinnedAndScrollingOffsets()throws Exception{
        open("class Demo {\n int value;\n}\n");editor.debugGutter(line->{});
        java.lang.reflect.Method draw=editor.getRenderer().getClass().getDeclaredMethod("drawLineNumber",Canvas.class,int.class,int.class,float.class,float.class,int.class);draw.setAccessible(true);
        class RecordingCanvas extends Canvas {float right;String text;@Override public void drawText(char[] chars,int index,int count,float x,float y,Paint paint){text=new String(chars,index,count);right=x;}}
        for(float offset:new float[]{0,-3*editor.getDpUnit()}){
            RecordingCanvas canvas=new RecordingCanvas();draw.invoke(editor.getRenderer(),canvas,0,0,offset,editor.measureLineNumber(),Color.WHITE);
            assertEquals("1",canvas.text);assertEquals(offset+editor.foldingGutterStart(),canvas.right,.01f);assertTrue(canvas.right<offset+editor.measureLineNumber());
        }
    }
    @Test public void adjacentColumnsDoNotTriggerEachOthersActionsWhenPinnedScrolledOrWrapped()throws Exception{
        String source="class Demo {\n String value = \""+"x".repeat(150)+"\";\n}\n";open(source);editor.setFoldRegions(IdeFoldRegions.scan(source,"Demo.java"));
        int[] breakpoint={0};editor.debugGutter(line->breakpoint[0]++);
        for(boolean pinned:new boolean[]{true,false})for(boolean wrap:new boolean[]{false,true}){
            editor.setPinLineNumber(pinned);editor.setWordwrap(wrap);open(source);editor.setFoldRegions(IdeFoldRegions.scan(source,"Demo.java"));
            if(!wrap)editor.restoreScroll(2,0);
            int previous=breakpoint[0];click(editor.debugGutterWidth()/2);assertEquals(previous+1,breakpoint[0]);assertFalse(editor.isLineFolded(1));
            click(editor.debugGutterWidth()+editor.numberGutterWidth()/2);assertEquals(previous+1,breakpoint[0]);assertFalse(editor.isLineFolded(1));
            click(editor.foldingGutterStart()+6*editor.getDpUnit());assertEquals(previous+1,breakpoint[0]);assertTrue(editor.isLineFolded(1));
            click(editor.measureLineNumber()+3*editor.getDpUnit());assertEquals(previous+1,breakpoint[0]);assertTrue(editor.isLineFolded(1));
            assertEquals(source,editor.getText().toString());assertFalse(editor.canUndo());
        }
    }
    private void click(float gutterX){
        float x=gutterX-(editor.isLineNumberPinned()?0:editor.getOffsetX());MotionEvent motion=MotionEvent.obtain(0,0,MotionEvent.ACTION_UP,x,editor.getRowHeight()/2f,0);
        try{editor.dispatchEvent(new ClickEvent(editor,new CharPosition(0,0,0),motion,null,null));}finally{motion.recycle();}
    }
}
