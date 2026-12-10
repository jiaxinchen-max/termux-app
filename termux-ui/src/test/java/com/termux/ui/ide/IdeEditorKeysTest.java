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
        java.util.List<IdeEditorKeys.Page> mixed=IdeEditorKeys.pages("[[['TAB','1','a']],{keys:[['x','DEL','7']]}]");
        assertEquals(2,mixed.size());
        assertEquals("1",mixed.get(0).keys.getMatrix()[0][1].getKey());
        assertEquals("DEL",mixed.get(1).keys.getMatrix()[0][1].getKey());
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
        assertEquals(IdeEditorKeys.codingLayout(context),IdeEditorSettings.load(context).keySchemes().layout(context));
        IdeEditorSettings settings=IdeEditorSettings.load(context);settings.extraKeysLayout="[['TAB'],['LEFT','RIGHT']]";settings.extraKeys=false;settings.save(context);
        assertEquals(settings.extraKeysLayout,IdeEditorSettings.load(context).extraKeysLayout);
        assertFalse(IdeEditorSettings.load(context).extraKeys);
    }
    @Test public void previousDefaultMovesToTwoRowsAndCustomRowsStayAsConfigured() throws Exception {
        android.content.Context context=RuntimeEnvironment.getApplication();
        android.content.SharedPreferences preferences=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0);
        preferences.edit().putString("extraKeysLayout",IdeEditorKeys.LEGACY_DEFAULT).commit();
        ExtraKeysInfo upgraded=IdeEditorKeys.parse(IdeEditorSettings.load(context).extraKeysLayout);
        assertEquals(2,upgraded.getMatrix().length);
        assertEquals(7,upgraded.getMatrix()[0].length);
        assertEquals(6,upgraded.getMatrix()[1].length);
        String custom="[['TAB','CTRL','ALT']]";
        preferences.edit().putString("extraKeysLayout",custom).commit();
        assertEquals(custom,IdeEditorSettings.load(context).extraKeysLayout);
    }

    @Test public void freshAndUntouchedLegacyDefaultsUseCodingPagesButSavedChoicesArePreserved() throws Exception {
        android.content.Context context = RuntimeEnvironment.getApplication();
        android.content.SharedPreferences preferences = context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0);
        preferences.edit().clear().commit();
        assertEquals(3, IdeEditorKeys.pages(IdeEditorSettings.load(context).keySchemes().layout(context)).size());
        for (String previous : new String[]{IdeEditorKeys.LEGACY_DEFAULT, IdeEditorKeys.DEFAULT}) {
            preferences.edit().putString("extraKeysLayout", previous).commit();
            assertEquals(IdeEditorKeySchemes.CODING, IdeEditorSettings.load(context).keySchemes().activeId());
        }
        IdeEditorSettings settings = IdeEditorSettings.load(context);
        IdeEditorKeySchemes schemes = settings.keySchemes();
        schemes.select(IdeEditorKeySchemes.STANDARD);
        settings.saveKeySchemes(context, schemes);
        assertEquals(IdeEditorKeys.DEFAULT, IdeEditorSettings.load(context).keySchemes().layout(context));

        String legacyCustom = "[['TAB','a','2']]";
        preferences.edit().remove("extraKeySchemes").putString("extraKeysLayout", legacyCustom).commit();
        assertEquals(legacyCustom, IdeEditorSettings.load(context).keySchemes().layout(context));
    }
    @Test public void savesNamedSchemesAndRestoresTheCodingPagesWithoutChangingLegacyKeys() throws Exception {
        android.content.Context context=RuntimeEnvironment.getApplication();
        IdeEditorSettings settings=new IdeEditorSettings();
        settings.extraKeysLayout="[['TAB']]";
        IdeEditorKeySchemes schemes=settings.keySchemes();
        schemes.select(IdeEditorKeySchemes.CODING);
        String coding=schemes.layout(context);
        java.util.List<IdeEditorKeys.Page> pages=IdeEditorKeys.pages(coding);
        assertEquals(3,pages.size());
        assertEquals("BKSP",pages.get(0).keys.getMatrix()[0][5].getKey());
        assertEquals("q",pages.get(1).keys.getMatrix()[0][0].getKey());
        assertEquals("1",pages.get(2).keys.getMatrix()[0][0].getKey());
        assertTrue(schemes.saveAs("Java",coding));
        assertTrue(schemes.saveAs("C++","[['ENTER','BKSP']]"));
        assertFalse(schemes.saveAs("Java","[['ENTER']]"));
        settings.setKeySchemes(schemes);
        settings.save(context);
        IdeEditorKeySchemes loaded=IdeEditorSettings.load(context).keySchemes();
        assertEquals("[['ENTER','BKSP']]",loaded.layout(context));
        loaded.select("custom:Java");assertEquals(coding,loaded.layout(context));
        loaded.deleteActive();assertEquals("[['TAB']]",loaded.layout(context));
        assertFalse(loaded.names(context).containsKey("custom:Java"));
    }
    @Test @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE) @Config(sdk=28)
    public void codeKeysCanTypeAndEditWithTheSystemKeyboardDisabled() throws Exception {
        android.content.Context context=RuntimeEnvironment.getApplication();
        IdeEditorSettings settings=new IdeEditorSettings();
        settings.softKeyboard=false;settings.save(context);
        ready();text("");
        assertFalse(editor.isSoftKeyboardEnabled());
        for (String key : new String[]{"'i'","'n'","'t'","'SPACE'","{macro:'SHIFT n'}","'='","'1'","';'","'ENTER'","'x'","'BKSP'"})
            press(key);
        assertEquals("int N=1;\n",editor.getText().toString());
    }
    @Test public void codingLayoutFillsBothPagesAndPlacesSemicolonBeforeQuotes() throws Exception {
        java.util.List<IdeEditorKeys.Page> pages = IdeEditorKeys.pages(
            IdeEditorKeys.codingLayout(RuntimeEnvironment.getApplication()));
        for (ExtraKeyButton[] row : pages.get(0).keys.getMatrix()) assertEquals(10, row.length);
        for (ExtraKeyButton[] row : pages.get(2).keys.getMatrix()) assertEquals(10, row.length);
        ExtraKeyButton[] last = pages.get(2).keys.getMatrix()[2];
        assertEquals(";", last[3].getKey());
        assertEquals("\"", last[4].getKey());
    }

    @Test public void openingBracketsAutoCloseForJavaCAndCppAndKeepTheCursorInside() throws Exception {
        for (String filename : new String[]{"Main.java", "main.c", "main.cpp"}) {
            editor = new IdeCodeEditor(RuntimeEnvironment.getApplication(), filename);
            editor.measure(android.view.View.MeasureSpec.makeMeasureSpec(600,1073741824),android.view.View.MeasureSpec.makeMeasureSpec(600,1073741824));
            editor.layout(0,0,600,600);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            for (String pair : new String[]{"()", "[]", "{}"}) {
                text("");editor.setSelection(0);
                press(JSONObject.quote(pair.substring(0, 1)));
                assertEquals(filename, pair, editor.getText().toString());
                assertEquals(1, editor.getSelectionStart());
                text("");editor.setSelection(0);
                press(JSONObject.quote(pair.substring(1)));
                assertEquals(pair.substring(1), editor.getText().toString());
            }
            text("for");editor.setSelection(3);press("'('");
            assertEquals("for()", editor.getText().toString());
            press("'i'");assertEquals("for(i)", editor.getText().toString());
            text("void f");editor.setSelection(6);press("'('");editor.setSelection(8);press("'{'");
            assertEquals("void f(){}", editor.getText().toString());
            assertEquals(9, editor.getSelectionStart());
            press("'UNDO'");assertEquals("void f()", editor.getText().toString());
            text("alpha");editor.restoreSelection(1, 4);press("'['");
            assertEquals("a[lph]a", editor.getText().toString());
            assertEquals(2, editor.getSelectionStart());
            assertEquals(5, editor.getCursor().getRight());
            editor.release();editor=null;
        }
    }

    @Test public void javaLessThanOperatorDoesNotAutoCloseEvenThroughImeCommit() throws Exception {
        ready();
        text("for(int i=0;i");
        editor.setSelection(editor.length());
        editor.commitText("<", true);
        editor.commitText("10;i++)", true);
        assertEquals("for(int i=0;i<10;i++)", editor.getText().toString());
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
