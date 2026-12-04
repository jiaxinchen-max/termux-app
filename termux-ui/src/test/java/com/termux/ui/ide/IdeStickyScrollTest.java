package com.termux.ui.ide;

import android.content.Context;
import android.os.Looper;
import io.github.rosemoe.sora.lang.styling.CodeBlock;
import io.github.rosemoe.sora.lang.styling.Styles;
import java.util.List;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 26)
public class IdeStickyScrollTest {
    @After public void clear() { RuntimeEnvironment.getApplication().getSharedPreferences(IdeEditorSettings.PREFERENCES, 0).edit().clear().commit(); }

    @Test public void nestedCompletedRegionsKeepCrLfAndUtf16ColumnsAndBothSortOrders() {
        String text = "class Demo {\r\n  void call() {\r\n    😀();\r\n  }\r\n}\r\n";
        List<CodeBlock> blocks = IdeJavaBlocks.scan(text);
        assertEquals(2, blocks.size());
        assertEquals(1, blocks.get(0).startLine); assertEquals(14, blocks.get(0).startColumn);
        assertEquals(3, blocks.get(0).endLine); assertEquals(2, blocks.get(0).endColumn);
        Styles styles = IdeSyntax.analyze(text, false, true);
        assertEquals(2, styles.blocksByStart.size()); assertEquals(0, styles.blocksByStart.get(0).startLine);
        assertTrue(IdeSyntax.analyze(text, true, false).blocksByStart.isEmpty());
        assertTrue(IdeSyntax.analyze(text, false, false).blocksByStart.isEmpty());
    }
    @Test public void commentsQuotesTextBlocksAndEscapesDoNotCreateRegions() {
        String text = "class A {\n// } {\r/* }\n{ */\nchar c = '}'; String s = \"\\\" { }\";\n"
            + "String b = \"\"\"\n } { \\\"\"\"\n } { \n\"\"\";\n}\n";
        List<CodeBlock> blocks = IdeJavaBlocks.scan(text);
        assertEquals(1, blocks.size()); assertEquals(0, blocks.get(0).startLine);
        assertEquals(9, blocks.get(0).endLine);
    }
    @Test public void incompleteAndSingleLineBlocksAreOmittedAndBrokenStringsResynchronize() {
        assertTrue(IdeJavaBlocks.scan("class A {\n // }\n").isEmpty());
        assertTrue(IdeJavaBlocks.scan("class A {}\n").isEmpty());
        assertEquals(1, IdeJavaBlocks.scan("class A {\rString s = \"unterminated\r}\r").size());
        assertTrue(IdeJavaBlocks.scan("class A {\n /* unterminated }\n").isEmpty());
        assertTrue(IdeJavaBlocks.scan("class A {\n String s = \"\"\"\n }\n").isEmpty());
    }
    @Test public void unicodeTranslationAndCapacityExhaustionDoNotPublishPartialRegions() {
        assertTrue(IdeJavaBlocks.scan("class A {\n // " + '\\' + "u007d\n}\n").isEmpty());
        StringBuilder deep = new StringBuilder();
        for (int i=0;i<257;i++) deep.append("{\n");
        for (int i=0;i<257;i++) deep.append("}\n");
        assertTrue(IdeJavaBlocks.scan(deep.toString()).isEmpty());
        StringBuilder wide = new StringBuilder(); for(int i=0;i<1001;i++) wide.append("{\n}\n");
        assertTrue(IdeJavaBlocks.scan(wide.toString()).isEmpty());
        Thread.currentThread().interrupt();
        try { assertNull(IdeJavaBlocks.scan("{\n}\n")); } finally { Thread.interrupted(); }
    }
    @Test public void preferenceIsOptInAndChangingItKeepsBufferSelectionAndOneUndo() throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        assertFalse(IdeEditorSettings.load(context).stickyScroll);
        context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0).edit().putString("stickyScroll","true").commit();
        assertFalse(IdeEditorSettings.load(context).stickyScroll);
        IdeCodeEditor editor=new IdeCodeEditor(context,"Demo.java");
        try {
            String original="class A {\n}\n"; editor.setText(original); awaitReady(editor);
            editor.getText().insert(1,0,"  int n;\n"); editor.restoreSelection(2,5);
            Object buffer=editor.getText(); IdeEditorSettings settings=new IdeEditorSettings();
            settings.stickyScroll=true; settings.save(context); editor.reloadSettings(); awaitReady(editor);
            assertTrue(editor.getProps().stickyScroll); assertSame(buffer,editor.getText());
            assertEquals(2,editor.getSelectionStart()); assertEquals(5,editor.getCursor().getRight());
            editor.undo(); assertEquals(original,editor.getText().toString());
            new IdeEditorSettings().save(context); editor.reloadSettings(); assertFalse(editor.getProps().stickyScroll);
        } finally {editor.release();}
    }
    @Test public void editingImmediatelyClearsOldRegionsAndLatestSnapshotRepopulatesThem() throws Exception {
        Context context=RuntimeEnvironment.getApplication(); IdeCodeEditor editor=new IdeCodeEditor(context,"Demo.java");
        IdeSyntax syntax=new IdeSyntax(editor,"Demo.java");
        try {
            editor.setText("class A {\n void m() {\n int n;\n }\n}\n"); awaitReady(editor);
            long end=System.currentTimeMillis()+5000;
            while(System.currentTimeMillis()<end&&(editor.getStyles()==null||editor.getStyles().blocks.size()!=2)) {Thread.sleep(20);Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200));}
            assertEquals(2,editor.getStyles().blocks.size());
            editor.getText().replace(0,editor.length(),"class Empty {}\n");
            assertTrue(editor.getStyles().blocks.isEmpty()); assertNull(editor.getStyles().blocksByStart);
            Thread.sleep(220); Shadows.shadowOf(Looper.getMainLooper()).idle();
            syntax.detach(); editor.setText("class New {\n}\n"); awaitReady(editor);
            Thread.sleep(100); Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertTrue(editor.getStyles()==null||editor.getStyles().blocks.isEmpty());
        } finally {syntax.detach();editor.release();}
    }
    private static void awaitReady(IdeCodeEditor editor)throws Exception {for(int i=0;i<300;i++){Shadows.shadowOf(Looper.getMainLooper()).idle();if(editor.isEditable())return;Thread.sleep(10);}fail("layout did not settle");}
}
