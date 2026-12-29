package com.termux.ui.ide;

import org.junit.Test;
import static org.junit.Assert.*;

public class IdeEditorSessionTest {
    @Test public void virtualAgentTabDoesNotConsumeFileCapacityOrLoseDrafts(){
        IdeEditorSession session=new IdeEditorSession();
        for(int i=0;i<IdeEditorSession.MAX_DOCUMENTS;i++)session.selectDocument("file"+i,new IdeEditorSession.Document("draft"+i,"saved"));
        String active=session.active;session.selectAgentTab();assertEquals(12,session.tabCount());assertTrue(session.agentTabSelected);assertEquals(active,session.active);
        session.closeDocuments(new java.util.ArrayList<>(session.documents.keySet()));assertEquals(0,session.tabCount());assertTrue(session.agentTabSelected);assertTrue(session.agentTabOpen);
        session.closeAgentTab();assertFalse(session.agentTabSelected);assertFalse(session.agentTabOpen);
    }
    @Test public void discardingAllDraftsLeavesOriginalBuffersAndCursorsIndependent() {
        IdeEditorSession session = new IdeEditorSession();
        IdeEditorSession.Document java = new IdeEditorSession.Document("new Java", "old Java");
        IdeEditorSession.Document xml = new IdeEditorSession.Document("new XML", "old XML");
        java.cursor = 3; xml.cursor = 6;
        session.documents.put("A.java", java); session.documents.put("screen.xml", xml);
        session.active = "screen.xml";
        assertTrue(session.dirty());
        session.discard();
        assertFalse(session.dirty());
        assertEquals("old Java", java.text); assertEquals("old XML", xml.text);
        assertEquals(3, java.cursor); assertEquals(6, xml.cursor);
    }
    @Test public void savingOneDocumentDoesNotClearAnotherDocumentsUnsavedWarning() {
        IdeEditorSession session = new IdeEditorSession();
        IdeEditorSession.Document first = new IdeEditorSession.Document("changed", "original");
        IdeEditorSession.Document second = new IdeEditorSession.Document("changed too", "other");
        session.documents.put("A.java", first); session.documents.put("B.java", second);
        first.saved = first.text;
        assertTrue(session.dirty()); assertTrue(second.dirty()); assertFalse(first.dirty());
        session.documents.remove("B.java"); assertFalse(session.dirty());
    }
    @Test public void closingOthersRetainsActiveDraftBufferUndoCursorAndSearch() {
        IdeEditorSession session = new IdeEditorSession();
        IdeEditorSession.Document keep = new IdeEditorSession.Document("before", "before");
        keep.buffer = new IdeEditorBuffer("before"); keep.buffer.replace(0, 6, "after😀");
        keep.text = keep.buffer.toString(); keep.cursor = 5; keep.scroll = 42; keep.search.query = "after";
        session.documents.put("keep.txt", keep);
        session.documents.put("close.txt", new IdeEditorSession.Document("discard", "disk"));
        session.active = "keep.txt";
        session.closeDocuments(java.util.Arrays.asList("close.txt", "absent.txt"));
        assertEquals(1, session.documents.size()); assertSame(keep, session.documents.get(session.active));
        assertEquals(5, keep.cursor); assertEquals(42, keep.scroll); assertEquals("after", keep.search.query);
        assertTrue(keep.dirty()); assertTrue(keep.buffer.canUndo()); keep.buffer.undo();
        assertEquals("before", keep.buffer.toString());
    }
    @Test public void closingActiveChoosesRemainingTabAndClosingAllDropsSessionNavigation() {
        IdeEditorSession session = new IdeEditorSession();
        session.documents.put("a", new IdeEditorSession.Document("a", "a"));
        session.documents.put("b", new IdeEditorSession.Document("b", "b")); session.active = "b";
        session.navigation.recordJump(new IdeNavigationHistory.Location("a", 1, 0), new IdeNavigationHistory.Location("b", 1, 0));
        session.closeDocuments(java.util.Collections.singletonList("b"));
        assertEquals("a", session.active); assertNotNull(session.navigation.peekBack());
        session.closeDocuments(new java.util.ArrayList<>(session.documents.keySet()));
        assertNull(session.active); assertTrue(session.documents.isEmpty()); assertNull(session.navigation.peekBack());
        assertNull(session.navigation.peekForward()); assertFalse(session.dirty());
    }
}
