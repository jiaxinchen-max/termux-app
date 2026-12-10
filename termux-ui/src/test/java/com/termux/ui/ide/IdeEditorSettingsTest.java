package com.termux.ui.ide;

import android.content.Context;
import android.os.Looper;
import android.text.InputType;
import io.github.rosemoe.sora.text.Content;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 26)
public class IdeEditorSettingsTest {
    @Test public void javaIndentationAndBracketSettingsAreIndependentAndOptOut() {
        Context context = RuntimeEnvironment.getApplication();
        IdeEditorSettings settings = IdeEditorSettings.load(context);
        assertTrue(settings.javaBracketNewlines);
        assertTrue(settings.javaQueryIndentation);
        settings.treeSitter = true;
        settings.javaBracketNewlines = false;
        settings.save(context);
        settings = IdeEditorSettings.load(context);
        assertTrue(settings.treeSitter);
        assertFalse(settings.javaBracketNewlines);
        assertTrue(settings.javaQueryIndentation);
        settings.javaBracketNewlines = true;
        settings.javaQueryIndentation = false;
        settings.save(context);
        assertTrue(IdeEditorSettings.load(context).javaBracketNewlines);
        assertFalse(IdeEditorSettings.load(context).javaQueryIndentation);
    }
    private Context context;
    @Before public void prepare() { context = RuntimeEnvironment.getApplication(); clear(); }
    @After public void clear() { context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0).edit().clear().commit(); }

    @Test public void automaticCompletionSwitchesPersistIndependentlyForEveryProjectLanguage() {
        IdeEditorSettings settings = IdeEditorSettings.load(context);
        assertTrue(settings.automaticCompletion(new java.io.File("Solution.cpp")));
        settings.automaticNativeCompletion = false;
        settings.save(context);
        settings = IdeEditorSettings.load(context);
        assertFalse(settings.automaticCompletion(new java.io.File("p0001.c")));
        assertFalse(settings.automaticCompletion(new java.io.File("p0001.cpp")));
        assertTrue(settings.automaticCompletion(new java.io.File("Solution.java")));
        assertTrue(settings.automaticCompletion(new java.io.File("layout.xml")));
        settings.automaticJavaCompletion = false;
        settings.automaticNativeCompletion = true;
        settings.save(context);
        assertTrue(IdeEditorSettings.load(context).automaticCompletion(new java.io.File("p0001.cpp")));
        assertFalse(IdeEditorSettings.load(context).automaticCompletion(new java.io.File("Solution.java")));
        context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0).edit().putString("automaticNativeCompletion","off").commit();
        assertTrue(IdeEditorSettings.load(context).automaticNativeCompletion);
    }
    @Test public void malformedOrOutOfRangePreferencesFallBackWithoutBreakingEditorStartup() {
        context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0).edit()
            .putString("fontSize", "huge").putInt("tabWidth", -1).putString("wordwrap", "true")
            .putInt("whitespace", 0xffff).commit();
        IdeEditorSettings settings = IdeEditorSettings.load(context);
        assertEquals(14, settings.fontSize); assertEquals(4, settings.tabWidth); assertFalse(settings.wordwrap);
        assertEquals(31, settings.whitespace);
        settings.fontSize = 500; settings.tabWidth = 3; settings.save(context);
        settings = IdeEditorSettings.load(context); assertEquals(14, settings.fontSize); assertEquals(4, settings.tabWidth);
    }
    @Test public void javaFormatterStyleUsesOriginalAospDefaultAndPersistsGoogleOnlyWhenSelected() {
        assertFalse(IdeEditorSettings.load(context).googleJavaStyle);
        IdeEditorSettings settings=IdeEditorSettings.load(context);settings.googleJavaStyle=true;settings.save(context);
        assertTrue(IdeEditorSettings.load(context).googleJavaStyle);
        context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0).edit().putString("googleJavaStyle","true").commit();
        assertFalse(IdeEditorSettings.load(context).googleJavaStyle);
    }
    @Test public void customFontIsOptInPersistsAndDefaultsRejectMalformedValues() {
        assertFalse(IdeEditorSettings.load(context).customFont);
        IdeEditorSettings settings = new IdeEditorSettings(); settings.customFont = true; settings.save(context);
        assertTrue(IdeEditorSettings.load(context).customFont);
        new IdeEditorSettings().save(context); assertFalse(IdeEditorSettings.load(context).customFont);
        context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0).edit().putString("customFont", "true").commit();
        assertFalse(IdeEditorSettings.load(context).customFont);
    }
    @Test public void codeKeyboardUsesOriginalDefaultAndKeepsBaseInputFlags() {
        IdeCodeEditor editor = new IdeCodeEditor(context);
        int base = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
            | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
        try {
            assertEquals(base | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, editor.getInputType());
            IdeEditorSettings settings = IdeEditorSettings.load(context);
            settings.visiblePasswordInput = false;
            settings.save(context);
            editor.reloadSettings();
            assertFalse(IdeEditorSettings.load(context).visiblePasswordInput);
            assertEquals(base, editor.getInputType());
            assertTrue(editor.getProps().disallowSuggestions);
            assertFalse(editor.getProps().allowFullscreen);
            new IdeEditorSettings().save(context);
            editor.reloadSettings();
            assertEquals(base | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, editor.getInputType());
        } finally { editor.release(); }
    }
    @Test public void applyingWrappingAndFontSettingsPreservesBufferSelectionAndUndo() throws Exception {
        IdeCodeEditor editor = new IdeCodeEditor(context);
        String original = "alpha😀\nbeta\n";
        try {
            editor.setText(original); awaitReady(editor);
            Content buffer = editor.getText(); buffer.insert(0, 0, "draft ");
            editor.restoreSelection(2, 10);
            IdeEditorSettings settings = new IdeEditorSettings(); settings.wordwrap = true;
            settings.fontSize = 22; settings.tabWidth = 8; settings.whitespace = 31;
            settings.pinLineNumbers = false; settings.save(context); editor.reloadSettings(); awaitReady(editor);
            assertSame(buffer, editor.getText()); assertEquals(2, editor.getCursor().getLeft());
            assertEquals(10, editor.getCursor().getRight()); assertTrue(editor.isWordwrap());
            assertEquals(22 * context.getResources().getDisplayMetrics().scaledDensity, editor.getTextSizePx(), 0.01);
            assertFalse(editor.isLineNumberPinned()); assertEquals(31, editor.getNonPrintablePaintingFlags());
            assertTrue(editor.canUndo()); editor.undo(); assertEquals(original, editor.getText().toString());
        } finally { editor.release(); }
    }
    @Test public void softTabWidthAndBackspaceSettingsChangeActualEdits() throws Exception {
        IdeCodeEditor editor = new IdeCodeEditor(context);
        try {
            IdeEditorSettings settings = new IdeEditorSettings(); settings.softTabs = false; settings.tabWidth = 8;
            settings.save(context); editor.reloadSettings(); editor.setText("x"); awaitReady(editor);
            assertFalse("stored tab mode", IdeEditorSettings.load(context).softTabs);
            assertTrue("language tab mode", editor.getEditorLanguage().useTab());
            editor.setSelection(0); editor.indentOrCommitTab(); assertEquals("\tx", editor.getText().toString());
            editor.undo(); assertEquals("x", editor.getText().toString());
            settings.softTabs = true; settings.tabWidth = 2; settings.deleteTabs = false;
            settings.save(context); editor.reloadSettings(); awaitReady(editor);
            editor.setSelection(0); editor.indentOrCommitTab(); assertEquals("  x", editor.getText().toString());
            // Single-grapheme deletion uses Android native text layout; exercise it on device.
            assertEquals(1, editor.getProps().deleteMultiSpaces);
            editor.setText("  x"); awaitReady(editor); settings.deleteTabs = true;
            settings.save(context); editor.reloadSettings(); editor.setSelection(2); editor.deleteText();
            assertEquals("x", editor.getText().toString());
        } finally { editor.release(); }
    }
    @Test public void hardTabIndentationNormalizesSelectedLinesAndUndoesAsOneEdit() throws Exception {
        IdeEditorSettings settings = new IdeEditorSettings(); settings.softTabs = false; settings.save(context);
        IdeCodeEditor editor = new IdeCodeEditor(context);
        String original = "    first😀\n\tsecond\n  third";
        try {
            editor.setText(original); awaitReady(editor); editor.restoreSelection(0, original.length());
            editor.indentSelection();
            assertEquals("\t\tfirst😀\n\t\tsecond\n\tthird", editor.getText().toString());
            editor.undo(); assertEquals(original, editor.getText().toString());
            editor.redo(); assertEquals("\t\tfirst😀\n\t\tsecond\n\tthird", editor.getText().toString());
        } finally { editor.release(); }
    }
    private static void awaitReady(IdeCodeEditor editor) throws Exception {
        for (int i = 0; i < 300; i++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle(); if (editor.isEditable()) return; Thread.sleep(10);
        }
        fail("Sora layout did not finish");
    }
}
