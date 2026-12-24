package com.termux.ui.ide;

import android.os.Looper;
import android.view.View;
import android.widget.TextView;
import com.termux.ui.R;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk = 26)
public class IdeSignatureWindowTest {
    @Test public void popupStaysInsideEditorKeepsFocusAndDoesNotChangeContentOrCursor() throws Exception {
        try (org.robolectric.android.controller.ActivityController<android.app.Activity> activity = Robolectric.buildActivity(android.app.Activity.class)) {
            // Use a platform test window, then restore the real theme for the editor and popup.
            activity.get().setTheme(android.R.style.Theme_Material_Light_NoActionBar);
            activity.setup();
            activity.get().setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            IdeCodeEditor editor = new IdeCodeEditor(activity.get()); activity.get().setContentView(editor);
            try {
                editor.setText("class Demo {void run(){call(1, );}}"); ready(editor); editor.layout(0, 0, 900, 600);
                int offset = editor.getText().toString().indexOf(",") + 1; editor.setSelection(offset); editor.requestFocus();
                String original = editor.getText().toString();
                AtomicBoolean resizeReceipt = new AtomicBoolean();
                editor.subscribeEvent(io.github.rosemoe.sora.event.ScrollEvent.class, (event, subscription) -> {
                    if (event.getCause() == io.github.rosemoe.sora.event.ScrollEvent.CAUSE_USER_DRAG)
                        resizeReceipt.set(editor.isResizing());
                });
                editor.layout(0, 0, 900, 580); assertTrue(resizeReceipt.get()); assertFalse(editor.isResizing());
                editor.showSignature("call(int,java.lang.String)void\nParameter 2");
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50));
                assertTrue(editor.isSignatureShowing()); assertTrue(editor.hasFocus());
                assertEquals(offset, editor.getSelectionStart()); assertEquals(original, editor.getText().toString());
                editor.visibleContent(20,200);
                IdeSignatureWindow window=org.robolectric.util.ReflectionHelpers.getField(editor,"signatureWindow");
                int y=org.robolectric.util.ReflectionHelpers.getField(window,"windowY");
                assertTrue(editor.isSignatureShowing());assertTrue(y>=20);assertTrue(y+window.getHeight()<=200);
                assertEquals(offset,editor.getSelectionStart());assertEquals(original,editor.getText().toString());
                editor.hideSignature(); assertFalse(editor.isSignatureShowing());
                editor.showSignature(""); assertFalse(editor.isSignatureShowing());
            } finally { editor.release(); }
        }
    }
    @Test public void pairedCommitExposesTransactionDuringFinalCaretAdjustmentOnly() throws Exception {
        IdeCodeEditor editor = new IdeCodeEditor(RuntimeEnvironment.getApplication(), "Demo.java");
        try {
            editor.setText("call"); ready(editor); editor.setSelection(editor.length());
            AtomicBoolean inside = new AtomicBoolean();
            editor.subscribeEvent(io.github.rosemoe.sora.event.SelectionChangeEvent.class, (event, subscription) -> {
                if (event.getCause() != io.github.rosemoe.sora.event.SelectionChangeEvent.CAUSE_TEXT_MODIFICATION)
                    inside.set(editor.isCommittingText());
            });
            editor.commitText("(", false);
            assertEquals("call()", editor.getText().toString()); assertEquals(5, editor.getSelectionStart());
            assertTrue(inside.get()); assertFalse(editor.isCommittingText());
            editor.setSelection(0); assertFalse(inside.get());
        } finally { editor.release(); }
    }
    @Test public void javaPairsAreAtomicAndQuoteSurroundKeepsSelectedText() throws Exception {
        IdeCodeEditor editor = new IdeCodeEditor(RuntimeEnvironment.getApplication(), "Demo.java");
        IdeCodeEditor xml = new IdeCodeEditor(RuntimeEnvironment.getApplication(), "screen.xml");
        try {
            for (String pair : new String[]{"{}", "[]", "<>"}) {
                editor.setText(""); ready(editor); editor.commitText(pair.substring(0, 1), false);
                assertEquals(pair, editor.getText().toString()); assertEquals(1, editor.getSelectionStart());
                editor.undo(); assertEquals("", editor.getText().toString());
            }
            editor.setText("abc"); ready(editor); editor.restoreSelection(0, 3); editor.commitText("\"", false);
            assertEquals("\"abc\"", editor.getText().toString());
            assertEquals(1, editor.getSelectionStart()); assertEquals(4, editor.getCursor().getRight());
            xml.setText(""); ready(xml); xml.commitText("(", false); assertEquals("(", xml.getText().toString());
        } finally { editor.release(); xml.release(); }
    }
    private static void ready(IdeCodeEditor editor) throws Exception {
        long end = System.currentTimeMillis() + 10000;
        while (!editor.isEditable() && System.currentTimeMillis() < end) { Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10)); Thread.sleep(10); }
        assertTrue(editor.isEditable());
    }
}
