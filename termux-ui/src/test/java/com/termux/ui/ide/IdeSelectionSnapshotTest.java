package com.termux.ui.ide;

import java.io.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class IdeSelectionSnapshotTest {
    private IdeEditorSession session(File file){IdeEditorSession s=new IdeEditorSession();s.documents.put(file.getPath(),new IdeEditorSession.Document("class Demo {int x;}","class Demo {}"));s.active=file.getPath();return s;}
    @Test public void sourceCursorAndTabChangesInvalidateTheCapturedSelection()throws Exception {
        File file=new File("/project/Demo.java");IdeEditorSession session=session(file);
        IdeSelectionSnapshot snapshot=new IdeSelectionSnapshot(new IdeDiagnosticsSnapshot(file.getParentFile(),file,session),16,17);
        assertTrue(snapshot.matches(file,session,16,17));assertFalse(snapshot.matches(file,session,15,17));assertFalse(snapshot.matches(new File("/project/Other.java"),session,16,17));
        session.documents.get(file.getPath()).version++;assertFalse(snapshot.matches(file,session,16,17));
    }
    @Test public void rejectsShrinkingOutsideAndSurrogateSplitResultsWithoutChangingBuffer()throws Exception {
        File file=new File("/project/Demo.java");IdeEditorSession session=session(file);String text="/*😀*/ class Demo {int x;}";session.documents.get(file.getPath()).text=text;
        IdeSelectionSnapshot snapshot=new IdeSelectionSnapshot(new IdeDiagnosticsSnapshot(file.getParentFile(),file,session),22,23);
        assertArrayEquals(new int[]{0,text.length()},snapshot.expanded(new JSONObject().put("selection",new JSONObject().put("start",0).put("end",text.length()))));
        for(int[] range:new int[][]{{23,23},{0,text.length()+1},{-1,23},{3,23}})
            try{snapshot.expanded(new JSONObject().put("selection",new JSONObject().put("start",range[0]).put("end",range[1])));fail();}catch(IOException expected){}
        assertEquals(text,session.documents.get(file.getPath()).text);
    }
}
