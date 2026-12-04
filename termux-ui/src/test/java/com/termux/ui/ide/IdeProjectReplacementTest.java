package com.termux.ui.ide;

import io.github.rosemoe.sora.text.Content;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class IdeProjectReplacementTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private IdeWorkspace workspace;
    private File project;
    @Before public void setup() throws Exception {
        workspace = new IdeWorkspace(temporary.newFolder("projects")); project = workspace.project("app"); assertTrue(project.mkdir());
    }
    private File write(String path, String text) throws Exception { File file = new File(project, path); workspace.write(file, text); return file; }
    private String text(File file) throws Exception { return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8); }
    private IdeEditorSession.Document open(IdeEditorSession session, File file, String draft, String saved) {
        IdeEditorSession.Document document = new IdeEditorSession.Document(draft, saved); document.buffer = new Content(draft);
        session.documents.put(file.getPath(), document); return document;
    }
    private IdeProjectReplacement.Plan prepare(IdeEditorSession session, String query, String value) throws Exception {
        return IdeProjectReplacement.prepare(project, query, true, false, false, value, session.replacementDrafts());
    }
    @Test public void previewIsReadOnlyAndApplyRetainsDraftObjectsUndoAndUnrelatedState() throws Exception {
        File a = write("A.txt", "needle"), b = write("B.txt", "needle\n"), c = write("Keep.txt", "keep");
        IdeEditorSession session = new IdeEditorSession();
        IdeEditorSession.Document first = open(session, a, "needle draft", "needle");
        first.buffer = new Content("needle"); first.buffer.insert(0, 6, " draft"); first.version = 2; first.cursor = 12; first.scroll = 50;
        Content original = first.buffer;
        IdeEditorSession.Document keep = open(session, c, "keep draft", "keep"); keep.cursor = 5; keep.scroll = 33;
        session.active = c.getPath();
        IdeProjectReplacement.Plan plan = prepare(session, "needle", "$1");
        assertEquals(2, plan.entries.size()); assertEquals(2, plan.matches);
        assertEquals("needle draft", first.text); assertEquals("needle", text(a)); assertEquals("needle\n", text(b));
        plan.validateFiles(); session.applyProjectReplacement(plan);
        assertSame(first, session.documents.get(a.getPath())); assertSame(original, first.buffer);
        assertEquals("$1 draft", first.text); assertEquals("needle", first.saved); assertEquals(3, first.version);
        assertEquals("$1\n", session.documents.get(b.getPath()).text); assertEquals("needle\n", session.documents.get(b.getPath()).saved);
        assertSame(keep, session.documents.get(c.getPath())); assertEquals("keep draft", keep.text); assertEquals(5, keep.cursor); assertEquals(33, keep.scroll);
        assertEquals(c.getPath(), session.active); assertEquals(50, first.scroll); assertTrue(first.cursor <= first.text.length());
        first.buffer.undo(); assertEquals("needle draft", first.buffer.toString());
        first.buffer.undo(); assertEquals("needle", first.buffer.toString());
        session.documents.get(b.getPath()).buffer.undo(); assertEquals("needle\n", session.documents.get(b.getPath()).buffer.toString());
        assertEquals("needle", text(a)); assertEquals("needle\n", text(b));
    }
    @Test public void changedOrDeletedDiskAndExternalEditsBehindDraftAreRejected() throws Exception {
        File a = write("A.txt", "needle"), b = write("B.txt", "needle");
        IdeEditorSession session = new IdeEditorSession(); IdeEditorSession.Document draft = open(session, a, "needle draft", "needle");
        IdeProjectReplacement.Plan plan = prepare(session, "needle", "X");
        workspace.write(b, "changed externally");
        try { plan.validateFiles(); fail(); } catch (IdeProjectReplacement.ChangedException expected) { }
        assertEquals("needle draft", draft.text); assertEquals(1, session.documents.size());
        workspace.write(a, "external edit behind draft");
        try { prepare(session, "needle", "X"); fail(); } catch (IdeProjectReplacement.ChangedException expected) { }
        workspace.write(a, "needle"); assertTrue(a.delete());
        try { plan.validateFiles(); fail(); } catch (IdeProjectReplacement.ChangedException expected) { }
    }
    @Test public void allDraftPreconditionsAreCheckedBeforeAnyBufferIsEdited() throws Exception {
        File a = write("A.txt", "needle"), b = write("B.txt", "needle");
        IdeEditorSession session = new IdeEditorSession(); IdeEditorSession.Document first = open(session, a, "needle", "needle");
        IdeEditorSession.Document last = open(session, b, "needle", "needle");
        IdeProjectReplacement.Plan plan = prepare(session, "needle", "X");
        last.version++;
        try { session.applyProjectReplacement(plan); fail(); } catch (IdeProjectReplacement.ChangedException expected) { }
        assertEquals("needle", first.text); assertEquals("needle", first.buffer.toString());
        last.version--; last.saved = "different saved baseline";
        try { session.applyProjectReplacement(plan); fail(); } catch (IdeProjectReplacement.ChangedException expected) { }
        assertEquals("needle", first.buffer.toString());
        last.saved = "needle"; last.buffer.insert(0, 0, "unreported edit ");
        try { session.applyProjectReplacement(plan); fail(); } catch (IdeProjectReplacement.ChangedException expected) { }
        assertEquals("needle", first.buffer.toString());
    }
    @Test public void openingAnExistingTargetInvalidatesPreviewButFullTabsDoNotBlockReplacement() throws Exception {
        File target = write("target.txt", "needle"); IdeEditorSession session = new IdeEditorSession();
        IdeProjectReplacement.Plan plan = prepare(session, "needle", "X");
        open(session, target, "needle", "needle");
        try { session.applyProjectReplacement(plan); fail(); } catch (IdeProjectReplacement.ChangedException expected) { }
        session.documents.clear();
        for (int i = 0; i < IdeEditorSession.MAX_DOCUMENTS; i++) open(session, new File(project, "other" + i), "draft", "");
        session.applyProjectReplacement(plan);
        assertEquals(IdeEditorSession.MAX_DOCUMENTS, session.tabCount());
        assertEquals(Collections.singletonList(target.getPath()), session.reviewPaths());
        IdeEditorSession.Document pending = session.documents.get(target.getPath());
        assertNull(pending.buffer);
        assertEquals("needle", text(target));
        assertEquals("X", pending.text);
        session.closeDocuments(Collections.singleton(new File(project, "other0").getPath()));
        session.selectDocument(target.getPath(), pending);
        assertEquals(IdeEditorSession.MAX_DOCUMENTS, session.tabCount());
        assertTrue(session.reviewPaths().isEmpty());
        pending.editorText();
        pending.buffer.undo();
        assertEquals("needle", pending.buffer.toString());
    }
    @Test public void incompleteSearchAndOversizedAggregateCannotProducePartialPlans() throws Exception {
        write("many.txt", "a".repeat(2000)); IdeEditorSession session = new IdeEditorSession();
        try { prepare(session, "a", "X"); fail(); } catch (IdeProjectReplacement.LimitException expected) { assertFalse(expected.drafts); }
        assertTrue(new File(project, "many.txt").delete());
        int files = IdeEditorSession.MAX_REPLACEMENT_CHARS / IdeEditorBuffer.MAX_LENGTH + 1;
        for (int i = 0; i < files; i++) write("file" + i, "needle");
        try { prepare(session, "needle", "x".repeat(IdeEditorBuffer.MAX_LENGTH)); fail(); }
        catch (IdeProjectReplacement.LimitException expected) { assertTrue(expected.drafts); }
        assertTrue(session.documents.isEmpty()); assertEquals("needle", text(new File(project, "file0")));
    }
    @Test public void multipleBatchesOverlayDeferredFilesAndRetainTheirUndoSteps() throws Exception {
        IdeEditorSession session = new IdeEditorSession();
        for (int i = 0; i < 18; i++) write(String.format(Locale.ROOT, "File%02d.txt", i), "needle");
        session.applyProjectReplacement(prepare(session, "needle", "middle"));
        session.applyProjectReplacement(prepare(session, "middle", "end"));
        assertEquals(18, session.documents.size());
        assertEquals(12, session.tabCount());
        assertEquals(6, session.reviewPaths().size());
        IdeEditorSession.Document pending = session.documents.get(session.reviewPaths().get(5));
        assertNull(pending.buffer);
        assertEquals("end", pending.text);
        assertEquals("needle", pending.saved);
        Content buffer = (Content)pending.editorText();
        buffer.undo();
        assertEquals("middle", buffer.toString());
        buffer.undo();
        assertEquals("needle", buffer.toString());
        assertEquals("needle", text(new File(project, "File17.txt")));
    }
    @Test public void wholeBatchUndoRestoresLoadedAndDeferredDraftsAndPerFileHistory() throws Exception {
        IdeEditorSession session = new IdeEditorSession();
        File first = write("File00.txt", "needle");
        IdeEditorSession.Document original = open(session, first, "needle prior", "needle");
        original.buffer = new IdeEditorBuffer("needle");
        original.buffer.beginBatchEdit();
        original.buffer.insert(0, 6, " prior");
        original.cursor = 2;
        original.selectionEnd = 6;
        for (int i = 1; i < 15; i++) write(String.format(Locale.ROOT, "File%02d.txt", i), "needle");
        session.applyProjectReplacement(prepare(session, "needle", ""));
        IdeEditorSession.Document unopened = session.documents.get(new File(project, "File14.txt").getPath());
        IdeEditorSession.Document reviewed = session.documents.get(new File(project, "File13.txt").getPath());
        Content reviewedBuffer = (Content) reviewed.editorText();
        assertTrue(session.hasProjectReplacementUndo());
        assertNull(unopened.buffer);
        assertEquals(15, session.undoProjectReplacement());

        assertFalse(session.hasProjectReplacementUndo());
        assertEquals("needle prior", original.text);
        assertEquals(2, original.cursor);
        assertEquals(6, original.selectionEnd);
        original.buffer.undo();
        assertEquals("needle", original.buffer.toString());
        assertEquals("needle", reviewedBuffer.toString());
        assertNull(unopened.buffer);
        assertEquals("needle", unopened.text);
        Content unopenedBuffer = (Content) unopened.editorText();
        assertTrue(unopenedBuffer.canRedo());
        unopenedBuffer.redo();
        assertEquals("", unopenedBuffer.toString());
        assertEquals("needle", text(first));
    }

    @Test public void unrelatedCompilerEditLeavesTheBatchAndLateTargetChangesRejectIt() throws Exception {
        IdeEditorSession session = new IdeEditorSession();
        File first = write("A.txt", "needle"), last = write("B.txt", "needle"), source = write("C.java", "class C {}");
        session.applyProjectReplacement(prepare(session, "needle", "draft"));
        IdeProjectReplacement.Plan compilerEdit = IdeProjectReplacement.prepareSourceEdit(
            project, source, "class C {}", "class C { int value; }", session.replacementDrafts());
        session.applySourceEdit(compilerEdit);
        IdeEditorSession.Document changed = session.documents.get(last.getPath());
        changed.buffer.insert(0, changed.buffer.length(), " edit");
        changed.buffer.undo();
        assertEquals("draft", changed.buffer.toString());
        assertThrows(IdeProjectReplacement.ChangedException.class, session::undoProjectReplacement);
        assertEquals("draft", session.documents.get(first.getPath()).text);
        assertEquals("draft", changed.text);
        assertEquals("class C { int value; }", session.documents.get(source.getPath()).text);
    }

    @Test public void savedBatchUndoKeepsDiskAndRequiresANewSaveForRestoredDrafts() throws Exception {
        IdeEditorSession session = new IdeEditorSession();
        File file = write("A.txt", "needle");
        session.applyProjectReplacement(prepare(session, "needle", "draft"));
        workspace.write(file, "draft");
        IdeEditorSession.Document document = session.documents.get(file.getPath());
        document.markSaved("draft");
        assertEquals(1, session.undoProjectReplacement());
        assertEquals("needle", document.text);
        assertEquals("draft", document.saved);
        assertTrue(document.dirty());
        assertTrue(document.wasReplaced());
        assertEquals("draft", text(file));
    }
    @Test public void regexCapturesArePreparedForAllFilesBeforeAnyDraftChanges() throws Exception {
        File a = write("A.txt", "a1 a2"), b = write("B.txt", "b3"); IdeEditorSession session = new IdeEditorSession();
        IdeProjectReplacement.Plan plan = IdeProjectReplacement.prepare(project, "(?<word>[ab])([0-9]+)", true, true, true,
            "${word}-$2", session.replacementDrafts());
        assertEquals(3, plan.matches); assertEquals("a1 a2", text(a)); plan.validateFiles(); session.applyProjectReplacement(plan);
        assertEquals("a-1 a-2", session.documents.get(a.getPath()).text); assertEquals("b-3", session.documents.get(b.getPath()).text);
        assertEquals("a1 a2", text(a)); assertEquals("b3", text(b));
    }
    @Test public void invalidTemplatesOverflowAndNoOpNeverAlterSessionOrDisk() throws Exception {
        File file = write("A.txt", "a".repeat(IdeEditorBuffer.MAX_LENGTH / 2 + 1)); IdeEditorSession session = new IdeEditorSession();
        try { IdeProjectReplacement.prepare(project, "(a+)", true, true, true, "$9", session.replacementDrafts()); fail(); }
        catch (IllegalArgumentException expected) { }
        try { IdeProjectReplacement.prepare(project, "(a+)", true, true, true, "$1$1", session.replacementDrafts()); fail(); }
        catch (IdeRegexReplacement.SizeLimitException expected) { }
        workspace.write(file, "needle"); assertTrue(prepare(session, "needle", "needle").entries.isEmpty());
        assertTrue(session.documents.isEmpty()); assertEquals("needle", text(file));
    }
    @Test public void symlinkRetargetAndCancellationNeverReadOrEditExternalFiles() throws Exception {
        File file = write("A.txt", "needle"); IdeEditorSession session = new IdeEditorSession();
        IdeProjectReplacement.Plan plan = prepare(session, "needle", "X");
        File external = temporary.newFile("external"); Files.write(external.toPath(), "outside".getBytes(StandardCharsets.UTF_8));
        assertTrue(file.delete()); Files.createSymbolicLink(file.toPath(), external.toPath());
        try { plan.validateFiles(); fail(); } catch (IdeProjectReplacement.ChangedException expected) { }
        assertEquals("outside", text(external)); assertTrue(session.documents.isEmpty());
        Thread.currentThread().interrupt();
        try { prepare(session, "needle", "X"); fail(); } catch (InterruptedIOException expected) { assertTrue(Thread.currentThread().isInterrupted()); }
        finally { Thread.interrupted(); }
    }
}
