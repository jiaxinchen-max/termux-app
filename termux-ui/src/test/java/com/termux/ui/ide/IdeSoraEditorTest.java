package com.termux.ui.ide;

import android.content.Context;
import android.view.inputmethod.EditorInfo;
import io.github.rosemoe.sora.text.Content;
import io.github.rosemoe.sora.widget.component.EditorAutoCompletion;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Runs editor lifecycle/undo against the Android API26 implementation. No APK installation. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 26)
public class IdeSoraEditorTest {
    @Test public void clangdCandidatesCanBeDisplayedWithoutLocalSyntaxStyles() {
        Context context = RuntimeEnvironment.getApplication();
        for (String filename : new String[]{"main.c", "main.cpp", "Main.java"}) {
            IdeCodeEditor editor = new IdeCodeEditor(context, filename);
            try {
                editor.setStyles(null);
                assertEquals(filename, filename.endsWith(".java"),
                    editor.getComponent(EditorAutoCompletion.class).checkNoCompletion());
            } finally { editor.release(); }
        }
    }
    private static void awaitReady(IdeCodeEditor editor) throws Exception {
        for (int i = 0; i < 300; i++) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            if (editor.isEditable()) return;
            Thread.sleep(10);
        }
        fail("Sora layout did not finish");
    }
    @Test public void releasingAndReopeningDocumentPreservesUndoAndUtf16Selection() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        IdeCodeEditor first = new IdeCodeEditor(context);
        first.setText("// \uD83D\uDE00\nclass A {}\n");
        awaitReady(first);
        Content buffer = first.getText();
        int offset = buffer.toString().indexOf("A");
        first.setSelection(offset);
        assertEquals(offset, first.getSelectionStart());
        buffer.insert(1, 9, " int field; ");
        assertTrue(first.canUndo());
        first.release();
        IdeCodeEditor reopened = new IdeCodeEditor(context);
        try {
            reopened.setText(buffer);
            assertSame(buffer, reopened.getText());
            assertTrue(reopened.canUndo());
            reopened.undo();
            awaitReady(reopened);
            assertEquals("// \uD83D\uDE00\nclass A {}\n", reopened.getText().toString());
            reopened.redo();
            assertTrue(reopened.getText().toString().contains("int field;"));
        } finally { reopened.release(); }
    }
    @Test public void editsQueuedDuringLayoutAreOrderedAndFormattingRemainsOneUndoStep() throws Exception {
        IdeCodeEditor editor = new IdeCodeEditor(RuntimeEnvironment.getApplication());
        String original = "class Demo{int n=1;}";
        String formatted = "class Demo {\n  int n = 1;\n}\n";
        try {
            editor.setText(original);
            editor.whenReady(() -> editor.getText().replace(0, editor.length(), formatted));
            editor.undo();
            awaitReady(editor);
            assertEquals(original, editor.getText().toString());
            editor.redo(); assertEquals(formatted, editor.getText().toString());
        } finally { editor.release(); }
    }
    @Test public void scrollRestorationWaitsForViewSizeAndAsyncLayout() throws Exception {
        IdeCodeEditor editor = new IdeCodeEditor(RuntimeEnvironment.getApplication());
        try {
            StringBuilder text = new StringBuilder();
            for (int i = 0; i < 200; i++) {
                text.append("line ").append(i);
                if (i == 0) for (int column = 0; column < 240; column++) text.append('x');
                text.append('\n');
            }
            editor.setText(text);
            editor.setEditable(false);
            editor.restoreScroll(160, 320);
            int width = android.view.View.MeasureSpec.makeMeasureSpec(160, android.view.View.MeasureSpec.EXACTLY);
            int height = android.view.View.MeasureSpec.makeMeasureSpec(400, android.view.View.MeasureSpec.EXACTLY);
            java.util.concurrent.atomic.AtomicBoolean layoutFinished = new java.util.concurrent.atomic.AtomicBoolean();
            editor.whenLayoutReady(() -> layoutFinished.set(true));
            assertFalse(layoutFinished.get());
            editor.measure(width, height); editor.layout(0, 0, 160, 400);
            for (int i = 0; i < 100; i++) {
                Thread.sleep(10);
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
                if (layoutFinished.get()) break;
            }
            assertTrue(layoutFinished.get());
            assertFalse(editor.isEditable());
            assertEquals(Math.min(160, editor.getScrollMaxX()), editor.getOffsetX());
            assertEquals(320, editor.getOffsetY());
        } finally { editor.release(); }
    }
    @Test public void keyboardConnectionDisablesFullscreenAndPersonalizedLearning() throws Exception {
        IdeCodeEditor editor = new IdeCodeEditor(RuntimeEnvironment.getApplication());
        try {
            // Sora measures lines on a worker and disables input until the UI callback runs.
            for (int i = 0; i < 100; i++) {
                Thread.sleep(10);
                org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
                if (editor.isEditable()) break;
            }
            assertTrue("Sora layout did not finish", editor.isEditable());
            EditorInfo info = new EditorInfo();
            assertNotNull(editor.onCreateInputConnection(info));
            assertTrue((info.imeOptions & EditorInfo.IME_FLAG_NO_EXTRACT_UI) != 0);
            assertTrue((info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0);
        } finally { editor.release(); }
    }
}
