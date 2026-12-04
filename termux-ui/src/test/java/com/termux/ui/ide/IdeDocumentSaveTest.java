package com.termux.ui.ide;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 26)
public class IdeDocumentSaveTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void replacementSavePreflightsAllTargetsAndKeepsExternalChanges() throws Exception {
        IdeWorkspace workspace = new IdeWorkspace(temporary.newFolder());
        File project = workspace.project("app"), first = new File(project, "a.txt"), last = new File(project, "z.txt");
        workspace.write(first, "needle");
        workspace.write(last, "needle");
        IdeEditorSession session = new IdeEditorSession();
        session.applyProjectReplacement(IdeProjectReplacement.prepare(
            project, "needle", true, false, false, "new", session.replacementDrafts()));
        workspace.write(last, "external");
        IdeDocumentSave save = new IdeDocumentSave(project, session, new ArrayList<>(session.documents.keySet()));
        save.execute(workspace);
        save.applyTo(session);
        assertTrue(save.failure instanceof IdeProjectReplacement.ChangedException);
        assertEquals("needle", read(first));
        assertEquals("external", read(last));
        assertTrue(session.documents.values().stream().allMatch(IdeEditorSession.Document::dirty));
    }

    @Test public void laterIoFailureKeepsTheSuccessfulWriteAndItsSavedBaseline() throws Exception {
        IdeWorkspace workspace = new IdeWorkspace(temporary.newFolder());
        File project = workspace.project("app"), first = new File(project, "a.txt"), last = new File(project, "z.txt");
        workspace.write(first, "saved");
        File external = temporary.newFile("external");
        Files.write(external.toPath(), "external".getBytes(StandardCharsets.UTF_8));
        Files.createSymbolicLink(last.toPath(), external.toPath());
        IdeEditorSession session = new IdeEditorSession();
        session.documents.put(first.getPath(), new IdeEditorSession.Document("update", "saved"));
        session.documents.put(last.getPath(), new IdeEditorSession.Document("ignored", "saved"));
        IdeDocumentSave save = new IdeDocumentSave(project, session, new ArrayList<>(session.documents.keySet()));
        save.execute(workspace);
        save.applyTo(session);
        assertNotNull(save.failure);
        assertEquals("update", read(first));
        assertEquals("external", read(external));
        assertFalse(session.documents.get(first.getPath()).dirty());
        assertTrue(session.documents.get(last.getPath()).dirty());
    }

    @Test public void savedMultibyteReplacementCanBeUndoneAndSavedAgain() throws Exception {
        IdeWorkspace workspace = new IdeWorkspace(temporary.newFolder());
        File project = workspace.project("app"), file = new File(project, "a.txt");
        workspace.write(file, "needle");
        IdeEditorSession session = new IdeEditorSession();
        String replacement = "色".repeat(50000);
        session.applyProjectReplacement(IdeProjectReplacement.prepare(
            project, "needle", true, false, false, replacement, session.replacementDrafts()));
        IdeDocumentSave save = new IdeDocumentSave(project, session, new ArrayList<>(session.documents.keySet()));
        save.execute(workspace);
        assertNull(save.failure);
        save.applyTo(session);
        assertTrue(file.length() > IdeEditorBuffer.MAX_LENGTH);

        assertEquals(1, session.undoProjectReplacement());
        assertEquals(replacement, read(file));
        save = new IdeDocumentSave(project, session, new ArrayList<>(session.documents.keySet()));
        save.execute(workspace);
        assertNull(save.failure);
        save.applyTo(session);
        assertEquals("needle", read(file));
        assertFalse(session.dirty());
    }

    private static String read(File file) throws Exception {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }
}
