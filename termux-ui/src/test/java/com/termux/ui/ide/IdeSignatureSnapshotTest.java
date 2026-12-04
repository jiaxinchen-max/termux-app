package com.termux.ui.ide;

import java.io.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class IdeSignatureSnapshotTest {
    private final File project = new File("/project"), file = new File(project, "Demo.java");
    @Test public void pairedAndCommaTriggersDoNotTreatOrdinaryTypingOrPasteAsNewSessions() {
        assertTrue(IdeSignatureSnapshot.trigger("(")); assertTrue(IdeSignatureSnapshot.trigger("()"));
        assertTrue(IdeSignatureSnapshot.trigger(",")); assertTrue(IdeSignatureSnapshot.trigger(", "));
        for (String text : new String[]{"", "x", ")", "call(", "abc", "\n("}) assertFalse(IdeSignatureSnapshot.trigger(text));
    }
    @Test public void requestRejectsCursorSelectionAndOtherDraftVersionEvenWhenTextIsRestored() throws Exception {
        String text = "// 😀\nclass Demo{void run(){call(1, );}}"; int offset = text.indexOf(",") + 1;
        IdeEditorSession session = new IdeEditorSession(); session.documents.put(file.getPath(), new IdeEditorSession.Document(text, text));
        IdeEditorSession.Document peer = new IdeEditorSession.Document("class Helper{}", "");
        session.documents.put("/project/Helper.java", peer);
        IdeSignatureSnapshot receipt = new IdeSignatureSnapshot(project, file, session, offset);
        assertTrue(receipt.matches(file, session, offset, offset));
        assertFalse(receipt.matches(file, session, offset, offset + 1));
        assertFalse(receipt.matches(file, session, offset - 1, offset - 1));
        peer.version++; assertFalse(receipt.matches(file, session, offset, offset));
        try { new IdeSignatureSnapshot(project, file, session, text.indexOf("😀") + 1); fail("Split surrogate accepted"); }
        catch (IOException expected) { }
    }
}
