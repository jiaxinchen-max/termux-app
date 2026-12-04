package com.termux.ui.ide;

import java.io.File;
import org.junit.Test;
import static org.junit.Assert.*;

public class IdeDiagnosticsSnapshotTest {
    private final File project = new File("/project"), file = new File(project, "A.java"), other = new File(project, "B.java");
    private IdeEditorSession session() {
        IdeEditorSession result = new IdeEditorSession();
        result.documents.put(file.getPath(), new IdeEditorSession.Document("class A {}", "class A {}"));
        result.documents.put(other.getPath(), new IdeEditorSession.Document("class B {}", "class B {}")); return result;
    }
    @Test public void immutableInputRejectsChangedVersionsEvenWhenTextIsUndone() throws Exception {
        IdeEditorSession session = session(); IdeDiagnosticsSnapshot input = new IdeDiagnosticsSnapshot(project, file, session);
        assertTrue(input.matches(file, session)); session.documents.get(file.getPath()).version++;
        assertFalse(input.matches(file, session)); assertEquals("class A {}", input.text);
        session.documents.get(file.getPath()).text = "changed";
        assertEquals("class A {}", input.documents().getJSONObject(0).getString("text"));
    }
    @Test public void otherDraftsAndOpenDocumentSetArePartOfTheReceipt() throws Exception {
        IdeEditorSession session = session(); IdeDiagnosticsSnapshot input = new IdeDiagnosticsSnapshot(project, file, session);
        assertFalse(input.matches(other, session));
        session.documents.get(other.getPath()).text = "unsaved B"; assertFalse(input.matches(file, session));
        session = session(); input = new IdeDiagnosticsSnapshot(project, file, session);
        session.documents.remove(other.getPath()); session.documents.put("/project/C.java", new IdeEditorSession.Document("class B {}", "class B {}"));
        assertFalse(input.matches(file, session));
    }
    @Test public void unsignalledRetainedBufferChangesAreRejected() throws Exception {
        IdeEditorSession session = session(); session.documents.get(other.getPath()).buffer = new IdeEditorBuffer("class B {}");
        IdeDiagnosticsSnapshot input = new IdeDiagnosticsSnapshot(project, file, session);
        session.documents.get(other.getPath()).buffer.insert(0, 0, "//changed\n"); assertFalse(input.matches(file, session));
    }
}
