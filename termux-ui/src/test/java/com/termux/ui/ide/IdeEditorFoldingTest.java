package com.termux.ui.ide;

import android.os.Looper;
import android.view.View;
import io.github.rosemoe.sora.util.IntPair;
import java.util.List;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30) @LooperMode(LooperMode.Mode.PAUSED)
public class IdeEditorFoldingTest {
    private IdeCodeEditor editor;
    private static final String SOURCE="/* 题目\n * 输入与示例\n */\nclass Demo {\n  void run() {\n    int n = 1;\n  }\n}\n";
    @Before public void setup(){new IdeEditorSettings().save(RuntimeEnvironment.getApplication());}
    @After public void cleanup(){if(editor!=null)editor.release();RuntimeEnvironment.getApplication().getSharedPreferences(IdeEditorSettings.PREFERENCES,0).edit().clear().commit();}
    private void open(String text,String name)throws Exception{
        editor=new IdeCodeEditor(RuntimeEnvironment.getApplication(),name);editor.setText(text);
        editor.measure(View.MeasureSpec.makeMeasureSpec(480,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(700,View.MeasureSpec.EXACTLY));
        editor.layout(0,0,480,700);ready();editor.setFoldRegions(IdeFoldRegions.scan(text,name));
    }
    private void ready()throws Exception{
        for(int i=0;i<300;i++){Shadows.shadowOf(Looper.getMainLooper()).idle();if(editor.isEditable())return;Thread.sleep(10);}
        fail("Editor layout did not settle: ready="+editor.isLayoutReady()+", rows="+editor.getLayout().getRowCount());
    }
    @Test public void commentsDefaultClosedMethodsToggleAndNavigationRevealsOriginalLines()throws Exception{
        open(SOURCE,"Demo.java");Object buffer=editor.getText();
        assertTrue(editor.isLineFolded(1));assertTrue(editor.isLineFolded(2));assertFalse(editor.isLineFolded(4));
        assertEquals(editor.getText().getLineCount()-2,editor.getLayout().getRowCount());
        assertTrue(editor.toggleFold(4));assertTrue(editor.isLineFolded(5));
        assertEquals(SOURCE,editor.getText().toString());assertSame(buffer,editor.getText());assertFalse(editor.canUndo());
        int row=editor.getLayout().getRowIndexForPosition(editor.getText().getCharIndex(4,2));
        assertEquals(4,editor.getLayout().getRowAt(row).lineIndex);
        long down=editor.getLayout().getDownPosition(4,2);assertEquals(7,IntPair.getFirst(down));
        editor.setSelection(5,4);assertFalse(editor.isLineFolded(5));
        editor.setSelection(1,2);assertFalse(editor.isLineFolded(1));
        assertEquals(SOURCE,editor.getText().toString());
    }
    @Test public void typingBeforeAndInsideFoldedRegionsKeepsContentAndUndoIntact()throws Exception{
        open(SOURCE,"main.cpp");assertTrue(editor.isLineFolded(1));
        editor.getText().insert(0,0,"// first\n");ready();
        editor.setFoldRegions(IdeFoldRegions.scan(editor.getText().toString(),"main.cpp"));
        assertTrue(editor.isLineFolded(2));assertFalse(editor.isLineFolded(1));
        editor.setSelection(2,3);assertFalse(editor.isLineFolded(2));
        editor.getText().insert(2,3,"changed ");ready();editor.undo();ready();
        assertEquals("// first\n"+SOURCE,editor.getText().toString());
        editor.undo();ready();assertEquals(SOURCE,editor.getText().toString());
        editor.setFoldRegions(IdeFoldRegions.scan(SOURCE,"main.cpp"));
        // Explicitly expanded comments are not closed again by a later syntax pass.
        assertFalse(editor.isLineFolded(1));
    }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=28)
    public void wrappingAndSettingsKeepVisibleCoordinatesConsistent()throws Exception{
        String source=SOURCE.replace("int n = 1;","String longName = \""+"x".repeat(160)+"\";");
        open(source,"Demo.java");
        IdeEditorSettings options=IdeEditorSettings.load(editor.getContext());options.wordwrap=true;options.save(editor.getContext());
        editor.reloadSettings();ready();
        assertTrue(editor.isLineFolded(1));assertTrue(editor.getLayout().getRowCountForLine(5)>1);
        for(int line:new int[]{0,3,4,5,6,7}){
            float[] position=editor.getLayout().getCharLayoutOffset(line,0);
            long hit=editor.getLayout().getCharPositionForLayoutOffset(position[1],position[0]-editor.getRowHeight()/2f);
            assertEquals("line "+line,line,IntPair.getFirst(hit));
        }
        assertTrue(editor.toggleFold(4));assertTrue(editor.isLineFolded(5));
        editor.setSelection(5,100);assertFalse(editor.isLineFolded(5));
        options.folding=false;options.collapseComments=false;options.save(editor.getContext());editor.reloadSettings();ready();
        assertFalse(editor.isLineFolded(1));assertEquals(source,editor.getText().toString());
        assertFalse(IdeEditorSettings.load(editor.getContext()).folding);
    }
    @Test public void scannerSkipsQuotedBracesRawStringsAndPreservesTrailingCode(){
        String source="/* header\r\n text\r\n */ int value;\r\nvoid f() {\r\n auto s = R\"tag({\n /* not comment */\n})tag\";\r\n}\r\n";
        List<IdeFoldRegions.Region> regions=IdeFoldRegions.scan(source,"main.cpp");
        assertEquals(2,regions.size());assertTrue(regions.get(0).comment);assertEquals(1,regions.get(0).end);
        assertEquals(3,regions.get(1).start);assertFalse(regions.get(1).comment);
        assertTrue(IdeFoldRegions.scan("/* unfinished\n", "A.java").isEmpty());
        List<IdeFoldRegions.Region> xml=IdeFoldRegions.scan("<!-- info\n details\n-->\n<view/>","main.xml");
        assertEquals(1,xml.size());assertTrue(xml.get(0).comment);assertEquals(2,xml.get(0).end);
    }
}
