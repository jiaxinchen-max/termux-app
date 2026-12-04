package com.termux.ui.ide;

import io.github.rosemoe.sora.event.ContentChangeEvent;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=26)
public class IdeLineCommentsTest {
    private static void ready(IdeCodeEditor editor)throws Exception {
        for(int i=0;i<300;i++) {
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            if(editor.isEditable())return;
            Thread.sleep(10);
        }
        fail("Editor layout timed out");
    }
    @Test public void inclusiveLineSelectionPreservesCrLfEmojiAndOneUndoGroup()throws Exception {
        IdeCodeEditor editor=new IdeCodeEditor(RuntimeEnvironment.getApplication(),"Demo.java");
        String text="// 😀\r\n  int a;\r\n  int b;\r\nend",after="// 😀\r\n//  int a;\r\n//  int b;\r\n//end";
        try {
            editor.setText(text);ready(editor);int left=text.indexOf("int a"),right=text.indexOf("end");editor.restoreSelection(left,right);
            final int[] events={0};editor.subscribeEvent(ContentChangeEvent.class,(event,subscription)->{if(!event.isCausedByUndoManager()){assertTrue(editor.isApplyingCompletion());events[0]++;}});
            assertTrue(editor.commentLines(false));assertEquals(after,editor.getText().toString());assertEquals(3,events[0]);assertFalse(editor.isApplyingCompletion());
            assertEquals(left+2,editor.getSelectionStart());assertEquals(right+6,editor.getCursor().getRight());
            editor.undo();assertEquals(text,editor.getText().toString());assertFalse(editor.canUndo());
            editor.redo();assertEquals(after,editor.getText().toString());
        } finally {editor.release();}
    }
    @Test public void uncommentRemovesOnlyOneLeadingLayerAndRetainsWhitespaceAndPlainText()throws Exception {
        IdeCodeEditor editor=new IdeCodeEditor(RuntimeEnvironment.getApplication(),"Demo.java");
        String text="  // alpha\n\t////beta\n\u00a0//😀\nString s=\"//\";\n/* block */\n";
        try {
            editor.setText(text);ready(editor);editor.restoreSelection(0,text.length());assertTrue(editor.commentLines(true));
            assertEquals("   alpha\n\t//beta\n\u00a0😀\nString s=\"//\";\n/* block */\n",editor.getText().toString());
            editor.undo();assertEquals(text,editor.getText().toString());assertFalse(editor.canUndo());
        } finally {editor.release();}
    }
    @Test public void capacityRejectsWholeBatchWithoutTruncationOrUndoSideEffects()throws Exception {
        IdeCodeEditor editor=new IdeCodeEditor(RuntimeEnvironment.getApplication(),"Demo.java");
        StringBuilder source=new StringBuilder();for(int i=0;i<IdeEditorBuffer.MAX_LENGTH-3;i++)source.append('x');source.append('\n');
        try {
            editor.setText(source);ready(editor);editor.restoreSelection(0,source.length());
            assertFalse(editor.commentLines(false));assertEquals(source.toString(),editor.getText().toString());assertFalse(editor.canUndo());
            assertEquals(0,editor.getSelectionStart());assertEquals(source.length(),editor.getCursor().getRight());
        } finally {editor.release();}
    }
    @Test public void emptyAndAlreadyCommentedLinesFollowUpstreamStackingAndReadOnlyIsProtected()throws Exception {
        IdeCodeEditor editor=new IdeCodeEditor(RuntimeEnvironment.getApplication(),"Demo.java");
        try {
            editor.setText("");ready(editor);assertTrue(editor.commentLines(false));assertEquals("//",editor.getText().toString());
            assertTrue(editor.commentLines(false));assertEquals("////",editor.getText().toString());
            assertTrue(editor.commentLines(true));assertEquals("//",editor.getText().toString());
            editor.setEditable(false);assertFalse(editor.commentLines(true));assertEquals("//",editor.getText().toString());
        } finally {editor.release();}
    }
}
