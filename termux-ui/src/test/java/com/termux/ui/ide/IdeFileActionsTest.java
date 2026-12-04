package com.termux.ui.ide;

import io.github.rosemoe.sora.text.Content;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class IdeFileActionsTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private IdeWorkspace workspace;
    private File project;
    @Before public void setup() throws Exception {
        workspace = new IdeWorkspace(temporary.newFolder("projects"));
        project = workspace.project("app"); assertTrue(project.mkdir());
    }
    private File write(String path, String text) throws Exception {
        File file = new File(project, path); workspace.write(file, text); return file;
    }
    private static String text(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8);
    }
    private IdeFileActions.Plan plan(File source) throws Exception { return IdeFileActions.inspect(workspace, project, source); }
    @Test public void folderRenamePreservesDraftBufferUndoTabsSelectionAndBothHistoryStacks() throws Exception {
        File a = write("src/A.java", "one"), b = write("src/B.java", "two"), outside = write("src2/C.java", "three");
        IdeEditorSession session = new IdeEditorSession();
        IdeEditorSession.Document draft = new IdeEditorSession.Document("one two", "one");
        draft.buffer = new Content("one"); draft.buffer.insert(0, 3, " two"); draft.cursor = 4; draft.scroll = 70; draft.version = 3;
        session.documents.put(a.getPath(), draft); session.documents.put(b.getPath(), new IdeEditorSession.Document("two", "two"));
        session.documents.put(outside.getPath(), new IdeEditorSession.Document("three", "three")); session.active = a.getPath();
        session.expanded.add(project.getPath()); session.expanded.add(a.getParent());
        IdeNavigationHistory.Location old = new IdeNavigationHistory.Location(a.getPath(), 2, 50);
        IdeNavigationHistory.Location keep = new IdeNavigationHistory.Location(outside.getPath(), 1, 10);
        IdeNavigationHistory.Location next = new IdeNavigationHistory.Location(b.getPath(), 1, 20);
        session.navigation.recordJump(old, keep); session.navigation.recordJump(keep, next);
        session.navigation.commitBack(keep, next);
        IdeFileActions.Plan plan = plan(a.getParentFile()); session.requireRenameAvailable(plan, "renamed😀");
        IdeFileActions.Result result = IdeFileActions.rename(plan, "renamed😀"); session.applyFileMutation(result);
        File moved = new File(project, "renamed😀/A.java");
        assertFalse(a.exists()); assertEquals("one", text(moved));
        assertSame(draft, session.documents.get(moved.getPath())); assertEquals(moved.getPath(), session.active);
        assertEquals(4, draft.cursor); assertEquals(70, draft.scroll); assertEquals(4, draft.version); assertTrue(draft.dirty());
        draft.buffer.undo(); assertEquals("one", draft.buffer.toString());
        assertEquals(moved.getPath(), session.navigation.peekBack().path);
        assertEquals(new File(project, "renamed😀/B.java").getPath(), session.navigation.peekForward().path);
        assertEquals(50, session.navigation.peekBack().scroll);
        assertTrue(session.expanded.contains(new File(project, "renamed😀").getPath()));
        assertTrue(session.documents.containsKey(outside.getPath()));
    }
    @Test public void existingSiblingAndOrphanDraftDestinationsAreNotOverwritten() throws Exception {
        File a = write("a", "a"), b = write("b", "b");
        try { IdeFileActions.rename(plan(a), "b"); fail(); } catch (FileAlreadyExistsException expected) { }
        assertEquals("a", text(a)); assertEquals("b", text(b));
        IdeEditorSession session = new IdeEditorSession();
        session.documents.put(a.getPath(), new IdeEditorSession.Document("draft", "a"));
        session.documents.put(new File(project, "missing").getPath(), new IdeEditorSession.Document("orphan", ""));
        try { session.requireRenameAvailable(plan(a), "missing"); fail(); } catch (IOException expected) { }
        assertTrue(a.exists());
        File link = new File(project, "dangling"); Files.createSymbolicLink(link.toPath(), new File(project, "no-target").toPath());
        try { IdeFileActions.rename(plan(a), "dangling"); fail(); } catch (FileAlreadyExistsException expected) { }
        assertTrue(Files.isSymbolicLink(link.toPath()));
    }
    @Test public void changedAndReplacedEntriesAreRejectedAfterConfirmationSnapshot() throws Exception {
        File source = write("file", "old"); IdeFileActions.Plan before = plan(source);
        workspace.write(source, "longer update");
        try { IdeFileActions.rename(before, "new"); fail(); } catch (IOException expected) { }
        before = plan(source);
        Files.move(source.toPath(), new File(project, "saved-original").toPath()); workspace.write(source, "replacement");
        try { IdeFileActions.delete(workspace, before); fail(); } catch (IOException expected) { }
        assertEquals("replacement", text(source));
    }
    @Test public void deletionRemovesOnlyAffectedDraftsAndNeverTraversesLinks() throws Exception {
        File source = write("src/A", "a"), outside = write("src2/B", "b");
        File other = workspace.project("other"); assertTrue(other.mkdir()); workspace.write(new File(other, "keep"), "keep");
        File external = temporary.newFile("external");
        Files.createSymbolicLink(new File(source.getParentFile(), "external").toPath(), external.toPath());
        Files.createSymbolicLink(new File(source.getParentFile(), "other").toPath(), other.toPath());
        IdeEditorSession session = new IdeEditorSession(); session.documents.put(source.getPath(), new IdeEditorSession.Document("dirty", "a"));
        session.documents.put(outside.getPath(), new IdeEditorSession.Document("b", "b")); session.active = source.getPath();
        session.expanded.add(source.getParent());
        session.navigation.recordJump(new IdeNavigationHistory.Location(source.getPath(), 0, 0), new IdeNavigationHistory.Location(outside.getPath(), 0, 0));
        IdeFileActions.Plan plan = plan(source.getParentFile()); assertEquals(1, session.dirtyWithin(plan));
        IdeFileActions.Result result = IdeFileActions.delete(workspace, plan); session.applyFileMutation(result);
        assertNull(result.cleanupFailure); assertFalse(source.getParentFile().exists()); assertTrue(external.exists());
        assertEquals("keep", text(new File(other, "keep")));
        assertEquals(Collections.singleton(outside.getPath()), session.documents.keySet());
        assertEquals(outside.getPath(), session.active); assertNull(session.navigation.peekBack()); assertTrue(session.expanded.isEmpty());
    }
    @Test public void renamingAndDeletingALeafLinkMutatesTheLinkInsteadOfItsTarget() throws Exception {
        File target = temporary.newFile("target"); Files.write(target.toPath(), "keep".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        File link = new File(project, "link"); Files.createSymbolicLink(link.toPath(), target.toPath());
        IdeFileActions.Result moved = IdeFileActions.rename(plan(link), "renamed-link");
        assertTrue(Files.isSymbolicLink(moved.target.toPath())); assertTrue(target.exists());
        IdeFileActions.Result deleted = IdeFileActions.delete(workspace, plan(moved.target));
        assertNull(deleted.cleanupFailure); assertEquals("keep", text(target));
    }
    @Test public void rootsCrossProjectPathsTraversalAndInvalidNamesAreRejected() throws Exception {
        File source = write("file", "data"), other = workspace.project("other"); assertTrue(other.mkdir());
        for (File bad : new File[] {workspace.root, project, new File(other, "file")}) {
            try { plan(bad); fail(); } catch (IOException expected) { }
        }
        for (String name : new String[] {"", ".", "..", "../escape", "/absolute", "a\\b", "a\n", " a", "a\u0000", "\ud800", "界".repeat(86)}) {
            try { IdeFileActions.rename(plan(source), name); fail(name); } catch (IOException expected) { }
        }
        try { IdeFileActions.cleanup(workspace, project); fail(); } catch (IOException expected) { }
        assertTrue(source.exists());
    }
    @Test public void detachedWorkerPublishesReceiptWithoutApplyingOrLosingSessionDrafts() throws Exception {
        File source = write("old", "disk"); IdeEditorSession session = new IdeEditorSession();
        IdeEditorSession.Document doc = new IdeEditorSession.Document("draft", "disk"); session.documents.put(source.getPath(), doc); session.active = source.getPath();
        IdeFileMutation operation = new IdeFileMutation(plan(source), project, "new"); session.fileMutation = operation;
        CountDownLatch started = new CountDownLatch(1), resume = new CountDownLatch(1);
        Thread worker = new Thread(() -> operation.execute(workspace, () -> {
            started.countDown(); try { if (!resume.await(5, TimeUnit.SECONDS)) throw new IOException("timeout"); }
            catch (InterruptedException e) { throw new IOException(e); }
        }));
        worker.start(); assertTrue(started.await(5, TimeUnit.SECONDS));
        IdeEditorSession retained = session; resume.countDown(); worker.join(5000); assertTrue(operation.done); assertNull(operation.failure);
        assertTrue(retained.documents.containsKey(source.getPath())); // UI can be detached during IO.
        retained.applyFileMutation(operation.result); retained.applyFileMutation(operation.result);
        assertSame(doc, retained.documents.get(new File(project, "new").getPath())); assertEquals("draft", doc.text); assertEquals(1, doc.version);
    }
    @Test public void activeTaskGuardLeavesFilesystemAndDraftsUntouched() throws Exception {
        File source = write("file", "disk"); IdeFileMutation operation = new IdeFileMutation(plan(source), project, null);
        operation.execute(workspace, () -> { throw new IOException("active task"); });
        assertTrue(operation.done); assertNotNull(operation.failure); assertNull(operation.result); assertTrue(source.exists());
    }
    @Test public void cleanupLimitStillReportsRemovalAndRetainsAnExplicitRetryLocation() throws Exception {
        File tree = new File(project, "deep"), leaf = tree;
        for (int i = 0; i < 130; i++) leaf = new File(leaf, "d");
        assertTrue(leaf.mkdirs());
        IdeFileActions.Result result = IdeFileActions.delete(workspace, plan(tree));
        assertFalse(tree.exists()); assertNotNull(result.cleanupFailure); assertNotNull(result.cleanup);
        assertTrue(result.cleanup.isDirectory()); assertEquals(workspace.root, result.cleanup.getParentFile());
        assertNull(result.map(new File(tree, "draft").getPath()));
    }
}
