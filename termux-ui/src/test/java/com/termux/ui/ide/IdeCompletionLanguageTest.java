package com.termux.ui.ide;

import android.os.*;
import io.github.rosemoe.sora.lang.completion.*;
import io.github.rosemoe.sora.text.*;
import java.io.File;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk = 26)
public class IdeCompletionLanguageTest {
    @Test public void publishedSemanticItemReplacesTokenAndKeepsOneUndoStep() throws Exception {
        IdeCodeEditor editor = new IdeCodeEditor(RuntimeEnvironment.getApplication());
        String original = "// 😀\nhelper.draTail;";
        try {
            editor.setText(original); ready(editor); int offset = original.indexOf("draTail") + 3; editor.setSelection(offset);
            IdeCompletionLanguage language = (IdeCompletionLanguage)editor.getEditorLanguage();
            IdeCompletionSnapshot input = snapshot(original, offset);
            language.offer(input, Collections.singletonList(new IdeCompletionSnapshot.Edit(input.start, input.end, "draftOnly", "int")), () -> true);
            CompletionItem item = items(language, editor).get(0);
            Content content = editor.getText(); content.beginBatchEdit();
            try { item.performCompletion(editor, content, editor.getCursor().left()); } finally { content.endBatchEdit(); }
            assertEquals("// 😀\nhelper.draftOnly;", content.toString()); assertSame(content, editor.getText());
            editor.undo(); assertEquals(original, content.toString()); editor.redo(); assertEquals("// 😀\nhelper.draftOnly;", content.toString());
        } finally { editor.release(); }
    }
    @Test public void visibleItemCannotApplyAfterWorkspaceOrCursorChangedAndClearDropsPublisherInput() throws Exception {
        IdeCodeEditor editor = new IdeCodeEditor(RuntimeEnvironment.getApplication());
        try {
            editor.setText("helper.dra"); ready(editor); editor.setSelection(editor.length());
            IdeCompletionLanguage language = (IdeCompletionLanguage)editor.getEditorLanguage();
            AtomicBoolean current = new AtomicBoolean(true); IdeCompletionSnapshot input = snapshot("helper.dra", editor.length());
            language.offer(input, Collections.singletonList(new IdeCompletionSnapshot.Edit(input.start, input.end, "draftOnly", "int")), current::get);
            CompletionItem item = items(language, editor).get(0); current.set(false);
            item.performCompletion(editor, editor.getText(), editor.getCursor().left()); assertEquals("helper.dra", editor.getText().toString());
            current.set(true); editor.setSelection(0);
            item.performCompletion(editor, editor.getText(), editor.getCursor().left()); assertEquals("helper.dra", editor.getText().toString());
            editor.setSelection(editor.length()); language.clear(); assertTrue(items(language, editor).isEmpty());
        } finally { editor.release(); }
    }
    @Test public void typeAndHeaderImportApplyAsOneUndoAndPreserveRetainedContentAndCursor() throws Exception {
        IdeCodeEditor editor=new IdeCodeEditor(RuntimeEnvironment.getApplication());
        String original="/* license */\n/** docs */\nclass Demo { ArrTail value; }";
        try {
            editor.setText(original);ready(editor);int start=original.indexOf("ArrTail");editor.setSelection(start+3);
            IdeCompletionSnapshot input=snapshot(original,start+3);
            org.json.JSONObject result=new org.json.JSONObject().put("completions",new org.json.JSONArray().put(new org.json.JSONObject()
                .put("name","ArrayList").put("detail","java.util.ArrayList").put("importEdit",new org.json.JSONObject()
                    .put("offset",14).put("name","java.util.ArrayList").put("text","import java.util.ArrayList;\n\n"))));
            IdeCompletionLanguage language=(IdeCompletionLanguage)editor.getEditorLanguage();
            language.offer(input,input.edits(result),()->true);CompletionItem item=items(language,editor).get(0);
            Content content=editor.getText();item.performCompletion(editor,content,editor.getCursor().left());
            String completed=original.substring(0,14)+"import java.util.ArrayList;\n\n"+original.substring(14).replace("ArrTail","ArrayList");
            assertEquals(completed,content.toString());assertSame(content,editor.getText());
            assertEquals(completed.indexOf("ArrayList value")+"ArrayList".length(),editor.getSelectionStart());
            assertFalse(editor.isApplyingCompletion());editor.undo();assertEquals(original,content.toString());
            editor.redo();assertEquals(completed,content.toString());
        } finally {editor.release();}
    }
    @Test public void functionCompletionSelectsArgumentsAndUndoesWithStaticImport() throws Exception {
        IdeCodeEditor editor = new IdeCodeEditor(RuntimeEnvironment.getApplication(), "Demo.java");
        String original = "package demo;\nclass Demo { int value = ma; }";
        String imported = "\nimport static java.lang.Math.max;\n\n";
        try {
            editor.setText(original); ready(editor);
            int offset = original.indexOf("ma;") + 2;
            editor.setSelection(offset);
            IdeCompletionSnapshot input = snapshot(original, offset);
            org.json.JSONObject candidate = new org.json.JSONObject().put("name", "max")
                .put("kind", "METHOD").put("detail", "(int,int)int")
                .put("importEdit", new org.json.JSONObject().put("name", "java.lang.Math.max")
                    .put("text", imported).put("staticImport", true).put("offset", 13));
            org.json.JSONObject result = new org.json.JSONObject().put("completions", new org.json.JSONArray().put(candidate));
            IdeCompletionLanguage language = (IdeCompletionLanguage) editor.getEditorLanguage();
            language.offer(input, input.edits(result), () -> true);
            items(language, editor).get(0).performCompletion(editor, editor.getText(), editor.getCursor().left());
            String completed = original.substring(0, 13) + imported + original.substring(13).replace("ma;", "max(arg1, arg2);");
            assertEquals(completed, editor.getText().toString());
            int first = completed.indexOf("arg1"), second = completed.indexOf("arg2");
            assertEquals(first, editor.getSelectionStart());
            assertEquals(first + 4, editor.getCursor().getRight());
            editor.onKeyDown(android.view.KeyEvent.KEYCODE_TAB,
                new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_TAB));
            assertEquals(second, editor.getSelectionStart());
            assertEquals(second + 4, editor.getCursor().getRight());
            editor.getSnippetController().shiftToPreviousTabStop();
            assertEquals(first, editor.getSelectionStart());
            editor.undo();
            assertEquals(original, editor.getText().toString());
            editor.redo();
            assertEquals(completed, editor.getText().toString());
        } finally { editor.release(); }
    }
    @Test public void importActionAppliesMinimalBlockOnceAndPreservesBodySelection() throws Exception {
        IdeCodeEditor editor = new IdeCodeEditor(RuntimeEnvironment.getApplication(), "Demo.java");
        String before = "// 😀\r\nimport java.util.List;\r\nimport java.util.Set;\r\nclass Demo {List<?> values;}\r\n";
        String after = before.replace("import java.util.Set;\r\n", "");
        try {
            editor.setText(before); ready(editor); int left = before.indexOf("values"); editor.restoreSelection(left, left + 6);
            Content content = editor.getText(); IdeImportAction.Plan plan = IdeImportAction.plan(before, after);
            editor.applyImportAction(plan);
            assertEquals(after, content.toString()); assertSame(content, editor.getText());
            assertEquals(after.indexOf("values"), editor.getSelectionStart()); assertEquals(after.indexOf("values") + 6, editor.getCursor().getRight());
            assertFalse(editor.isApplyingCompletion()); editor.undo(); assertEquals(before, content.toString());
            editor.redo(); assertEquals(after, content.toString());
            try { editor.applyImportAction(plan); fail("Stale import plan applied"); } catch (IllegalStateException expected) { }
        } finally { editor.release(); }
    }
    @Test public void diagnosticImportOnlyPreservesIdentifierAndSelectionAndUndoesOnce() throws Exception {
        IdeCodeEditor editor = new IdeCodeEditor(RuntimeEnvironment.getApplication());
        String original = "// 😀\nclass Demo { Customer value; }";
        String header = "import models.Customer;\n\n";
        try {
            editor.setText(original); ready(editor);
            int left = original.indexOf("Demo"); editor.restoreSelection(left, left + 4);
            Content content = editor.getText();
            editor.applyImport(new IdeCompletionSnapshot.Edit(original.indexOf("Customer"),
                original.indexOf("Customer") + 8, "Customer", "models.Customer", 6, header));
            assertEquals(original.substring(0, 6) + header + original.substring(6), content.toString());
            assertSame(content, editor.getText()); assertEquals(left + header.length(), editor.getSelectionStart());
            assertEquals(left + 4 + header.length(), editor.getCursor().getRight());
            assertFalse(editor.isApplyingCompletion()); editor.undo(); assertEquals(original, content.toString());
            editor.redo(); assertTrue(content.toString().contains("import models.Customer;"));
        } finally { editor.release(); }
    }
    @Test public void deletionVisibilityReceiptSurvivesPopupDismissalDuringContentEvent() throws Exception {
        try (org.robolectric.android.controller.ActivityController<android.app.Activity> controller =
                Robolectric.buildActivity(android.app.Activity.class).setup()) {
            IdeCodeEditor editor = new IdeCodeEditor(controller.get());
            try {
                controller.get().setContentView(editor); editor.layout(0, 0, 1000, 600);
                editor.setText("helper.draft"); ready(editor); editor.setSelection(editor.length());
                io.github.rosemoe.sora.widget.component.EditorAutoCompletion popup = editor.getComponent(
                    io.github.rosemoe.sora.widget.component.EditorAutoCompletion.class);
                popup.setSize(300, 200); popup.setEnabled(true); popup.show();
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(100));
                assertTrue(popup.isShowing()); AtomicBoolean received = new AtomicBoolean();
                editor.subscribeEvent(io.github.rosemoe.sora.event.ContentChangeEvent.class, (event, unsubscribe) -> {
                    popup.hide(); received.set(editor.deletionHadCompletion());
                });
                editor.getText().delete(editor.length() - 1, editor.length());
                assertTrue(received.get()); assertFalse(editor.deletionHadCompletion());
            } finally { editor.release(); }
        }
    }
    @Test public void deletionRejectsOldRowAndRefreshedWiderPrefixReplacesSuffixWithUndo() throws Exception {
        IdeCodeEditor editor = new IdeCodeEditor(RuntimeEnvironment.getApplication());
        String original = "helper.draftTail", deleted = "helper.draTail";
        try {
            editor.setText(original); ready(editor); int offset = original.indexOf("Tail"); editor.setSelection(offset);
            IdeCompletionLanguage language = (IdeCompletionLanguage)editor.getEditorLanguage();
            IdeCompletionSnapshot before = snapshot(original, offset);
            language.offer(before, Collections.singletonList(new IdeCompletionSnapshot.Edit(before.start, before.end, "draftOnly", "int")), () -> true);
            CompletionItem stale = items(language, editor).get(0);
            editor.getText().delete(offset - 2, offset);
            stale.performCompletion(editor, editor.getText(), editor.getCursor().left());
            assertEquals(deleted, editor.getText().toString());
            int currentOffset = deleted.indexOf("Tail");
            IdeCompletionSnapshot after = snapshot(deleted, currentOffset);
            org.json.JSONObject response = new org.json.JSONObject().put("completions", new org.json.JSONArray()
                .put(new org.json.JSONObject().put("name", "drawOnly").put("detail", "int")));
            language.offer(after, after.edits(response), () -> true);
            CompletionItem wider = items(language, editor).get(0);
            editor.getText().beginBatchEdit();
            try { wider.performCompletion(editor, editor.getText(), editor.getCursor().left()); }
            finally { editor.getText().endBatchEdit(); }
            assertEquals("helper.drawOnly", editor.getText().toString());
            editor.undo(); assertEquals(deleted, editor.getText().toString());
        } finally { editor.release(); }
    }
    @Test public void automaticCompletionDefaultsOnAndPersistsAnExplicitOptOut() {
        android.content.Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0).edit().clear().commit();
        try {
            IdeEditorSettings settings = IdeEditorSettings.load(context); assertTrue(settings.automaticJavaCompletion);
            assertTrue(settings.automaticXmlCompletion);
            settings.automaticJavaCompletion = false; settings.save(context);
            assertFalse(IdeEditorSettings.load(context).automaticJavaCompletion); assertFalse(IdeEditorSettings.load(context).automaticJavaDiagnostics);
            assertTrue(IdeEditorSettings.load(context).automaticXmlCompletion);
            context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0).edit().putString("automaticJavaCompletion", "true").commit();
            assertTrue(IdeEditorSettings.load(context).automaticJavaCompletion);
        } finally { context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0).edit().clear().commit(); }
    }
    @Test public void xmlFlagEditUsesPublishedRangeAndUndoesWithoutChangingQuotesOrOtherFlags() throws Exception {
        IdeCodeEditor editor = new IdeCodeEditor(RuntimeEnvironment.getApplication());
        String original = "<!-- 😀 --><View a:gravity=\"top|stTail|bottom\"/>";
        try {
            editor.setText(original); ready(editor); int start = original.indexOf("stTail"), offset = start + 2; editor.setSelection(offset);
            File project = new File("/project"), file = new File(project, "res/layout/screen.xml");
            IdeEditorSession session = new IdeEditorSession(); session.documents.put(file.getPath(), new IdeEditorSession.Document(original, original));
            IdeCompletionSnapshot input = new IdeCompletionSnapshot(project, file, session, offset);
            org.json.JSONObject response = new org.json.JSONObject().put("completions", new org.json.JSONArray().put(
                new org.json.JSONObject().put("name", "start").put("detail", "a:gravity").put("start", start).put("end", start + 6)));
            IdeCompletionLanguage language = (IdeCompletionLanguage)editor.getEditorLanguage(); language.offer(input, input.edits(response), () -> true);
            CompletionItem item = items(language, editor).get(0); Content content = editor.getText(); content.beginBatchEdit();
            try { item.performCompletion(editor, content, editor.getCursor().left()); } finally { content.endBatchEdit(); }
            assertEquals(original.replace("stTail", "start"), content.toString()); assertSame(content, editor.getText());
            editor.undo(); assertEquals(original, content.toString()); editor.redo(); assertEquals(original.replace("stTail", "start"), content.toString());
        } finally { editor.release(); }
    }
    @Test public void xmlCompletionOptOutIsIndependentAndMalformedValuesUseTheDefault() {
        android.content.Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0).edit().clear().commit();
        try {
            IdeEditorSettings settings = IdeEditorSettings.load(context); settings.automaticXmlCompletion = false; settings.save(context);
            settings = IdeEditorSettings.load(context); assertFalse(settings.automaticXmlCompletion);
            assertTrue(settings.automaticJavaCompletion); assertFalse(settings.automaticJavaDiagnostics);
            context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0).edit().putString("automaticXmlCompletion", "true").commit();
            assertTrue(IdeEditorSettings.load(context).automaticXmlCompletion);
        } finally { context.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0).edit().clear().commit(); }
    }
    private static IdeCompletionSnapshot snapshot(String text, int offset) throws Exception {
        File project = new File("/project"), file = new File(project, "Demo.java"); IdeEditorSession session = new IdeEditorSession();
        session.documents.put(file.getPath(), new IdeEditorSession.Document(text, text)); return new IdeCompletionSnapshot(project, file, session, offset);
    }
    private static List<CompletionItem> items(IdeCompletionLanguage language, IdeCodeEditor editor) {
        CompletionPublisher publisher = new CompletionPublisher(new Handler(Looper.getMainLooper()), () -> {}, 0);
        language.requireAutoComplete(new ContentReference(editor.getText()), editor.getCursor().left(), publisher, new Bundle());
        publisher.updateList(true); Shadows.shadowOf(Looper.getMainLooper()).idle(); return publisher.getItems();
    }
    private static void ready(IdeCodeEditor editor) throws Exception {
        for (int i = 0; i < 300; i++) { Shadows.shadowOf(Looper.getMainLooper()).idle(); if (editor.isEditable()) return; Thread.sleep(10); }
        fail("Sora layout did not finish");
    }
}
