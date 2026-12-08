package com.termux.ui.ide;

import android.app.Activity;
import android.os.Looper;
import com.termux.shared.termux.extrakeys.*;
import com.termux.ui.R;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30)
public class IdeEditorKeysTest {
    private IdeCodeEditor editor;
    @After public void release() { if(editor!=null)editor.release(); }
    private ExtraKeyButton key(String json) throws Exception { return IdeEditorKeys.parse("[["+json+"]]").getMatrix()[0][0]; }
    private void press(String key) throws Exception { IdeEditorKeys.perform(editor,key(key),0,()->{}); }
    private void ready() {
        editor=new IdeCodeEditor(RuntimeEnvironment.getApplication(),"Main.java");
        editor.measure(android.view.View.MeasureSpec.makeMeasureSpec(600,1073741824),android.view.View.MeasureSpec.makeMeasureSpec(600,1073741824));
        editor.layout(0,0,600,600);Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    private void text(String value) throws Exception {
        editor.setText(value);
        for(int i=0;i<300;i++) { Shadows.shadowOf(Looper.getMainLooper()).idle();if(editor.isEditable())return;Thread.sleep(10); }
        fail("Sora layout did not finish");
    }
    @Test public void terminalMatricesAndPopupsAreCompatibleButUnsupportedCommandsAreRejected() throws Exception {
        ExtraKeysInfo info=IdeEditorKeys.parse("[['TAB',{macro:'CTRL z',display:'撤销',popup:{macro:'CTRL SHIFT z'}}],['SHIFT','LEFT']]");
        assertEquals(2,info.getMatrix().length);assertTrue(info.getMatrix()[0][1].isMacro());
        assertEquals("CTRL SHIFT z",info.getMatrix()[0][1].getPopup().getKey());
        assertEquals(0,IdeEditorKeys.parse("[]").getMatrix().length);
        for(String invalid:new String[]{"[['DRAWER']]","[[{macro:'FN a'}]]","[[{macro:'CTRL'}]]","[[{key:'a',popup:{key:'b',popup:'c'}}]]","[[]]","[[{key:'a',run:'shell'}]]"}) {
            try { IdeEditorKeys.parse(invalid); fail(invalid); } catch(JSONException expected) { }
        }
    }
    @Test public void symbolsReplaceSelectionAndUndoRedoAndReadOnlyRespectTheEditor() throws Exception {
        ready();text("abc");editor.restoreSelection(1,2);
        press("'中🙂'");assertEquals("a中🙂c",editor.getText().toString());
        press("{macro:'CTRL z'}");assertEquals("abc",editor.getText().toString());
        press("{macro:'CTRL SHIFT z'}");assertEquals("a中🙂c",editor.getText().toString());
        editor.setEditable(false);String text=editor.getText().toString();
        press("'x'");press("'BKSP'");press("'UNDO'");assertEquals(text,editor.getText().toString());
        press("'SELECT_ALL'");assertTrue(editor.getCursor().isSelected());
    }
    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE) @Config(sdk=28) public void shiftedArrowExpandsSelectionAndTabUsesIndentationRatherThanFocusTraversal() throws Exception {
        ready();text("abc");editor.setSelection(1);
        assertEquals("initial position",1,editor.getCursor().getLeft());
        press("{macro:'SHIFT RIGHT'}");assertEquals("after shift right: "+editor.getCursor().getLeft()+","+editor.getCursor().getRight(),1,editor.getCursor().getLeft());assertEquals(2,editor.getCursor().getRight());
        text("");editor.setSelection(0);press("'TAB'");
        assertEquals("    ",editor.getText().toString());
    }
    @Test public void corruptPreferencesFallBackAndEditorLayoutNeverWritesTerminalSettings() throws Exception {
        android.content.Context context=RuntimeEnvironment.getApplication();
        context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0).edit().clear().putString("extraKeysLayout","[[").commit();
        assertEquals(IdeEditorKeys.DEFAULT,IdeEditorSettings.load(context).extraKeysLayout);
        IdeEditorSettings settings=IdeEditorSettings.load(context);settings.extraKeysLayout="[['TAB'],['LEFT','RIGHT']]";settings.extraKeys=false;settings.save(context);
        assertEquals(settings.extraKeysLayout,IdeEditorSettings.load(context).extraKeysLayout);
        assertFalse(IdeEditorSettings.load(context).extraKeys);
    }
    @Test public void completionFitsTheVisibleEditorAboveTheKeyboardAndShortcutBar() throws Exception {
        ready();text("one\ntwo\nthree\nfour\nfive\nsix\nseven");editor.setSelection(editor.length());
        io.github.rosemoe.sora.widget.component.EditorAutoCompletion popup=editor.getComponent(io.github.rosemoe.sora.widget.component.EditorAutoCompletion.class);
        int caretBottom=editor.imeAnchor().bottom;
        editor.visibleContent(0,caretBottom+20);
        popup.setSize(200,300);popup.updateCompletionWindowPosition(false);
        int y=org.robolectric.util.ReflectionHelpers.getField(popup,"windowY");
        assertTrue(popup.getHeight()>0);assertTrue(y>=editor.visibleTop());assertTrue(y+popup.getHeight()<=editor.visibleBottom());
        // A panned host can be clipped at the top even when its bottom is fully visible.
        editor.visibleContent(20,editor.getHeight());
        popup.setSize(200,300);popup.updateCompletionWindowPosition(false);
        y=org.robolectric.util.ReflectionHelpers.getField(popup,"windowY");
        assertTrue(y>=editor.visibleTop());assertTrue(y+popup.getHeight()<=editor.visibleBottom());
    }
}
