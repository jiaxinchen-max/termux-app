package com.termux.ui.ide;

import java.io.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class IdeCompletionSnapshotTest {
    private final File project = new File("/project"), file = new File(project, "Demo.java");
    private IdeEditorSession session(String text) {
        IdeEditorSession session = new IdeEditorSession();
        session.documents.put(file.getPath(), new IdeEditorSession.Document(text, text)); return session;
    }
    @Test public void clangdCompletionUsesUtf16AndOnlyReplacesTheCurrentIdentifier() throws Exception {
        File cpp = new File(project, "main.cpp");
        String source = "// \uD83D\uDE00\r\nobj->vaTail";
        IdeEditorSession session = new IdeEditorSession();
        session.documents.put(cpp.getPath(), new IdeEditorSession.Document(source, source));
        assertTrue(IdeCompletionSnapshot.canComplete(cpp, source, source.indexOf("->") + 2));
        int caret = source.indexOf("vaTail") + 2;
        IdeCompletionSnapshot input = new IdeCompletionSnapshot(project, cpp, session, caret);
        JSONObject start = new JSONObject().put("line", 1).put("character", 5);
        JSONObject end = new JSONObject().put("line", 1).put("character", 7);
        JSONObject range = new JSONObject().put("start", start).put("end", end);
        JSONObject item = new JSONObject().put("label", " value()").put("detail", "int")
            .put("textEdit", new JSONObject().put("range", range).put("newText", "value()"));
        JSONObject escaped = new JSONObject().put("insertText", "value\nint injected;");
        JSONArray items = new JSONArray().put(item).put(escaped);
        java.util.List<IdeCompletionSnapshot.Edit> edits = input.edits(
            IdeClangdNavigation.completionItems(input, new JSONObject().put("items", items)));
        assertEquals(1, edits.size());
        IdeCompletionSnapshot.Edit edit = edits.get(0);
        assertEquals("value", edit.name);
        assertNotNull(edit.call);
        assertTrue(edit.call.arguments.isEmpty());
        assertEquals(source.indexOf("vaTail"), edit.start);
        assertEquals(source.length(), edit.end);
        start.put("character", 3);
        assertTrue(input.edits(IdeClangdNavigation.completionItems(input, items)).isEmpty());
    }
    @Test public void clangdPreservesOverloadsAndUsesOnlyLiteralParameterLabels() throws Exception {
        File cpp = new File(project, "main.cpp");
        String source = "object.se";
        IdeEditorSession session = new IdeEditorSession();
        session.documents.put(cpp.getPath(), new IdeEditorSession.Document(source, source));
        IdeCompletionSnapshot input = new IdeCompletionSnapshot(project, cpp, session, source.length());
        JSONArray items = new JSONArray()
            .put(new JSONObject().put("label", " send(int count, const char *message)").put("insertTextFormat", 2)
                .put("insertText", "send(${1:int count}, ${2:const char *message})"))
            .put(new JSONObject().put("label", " send()").put("insertTextFormat", 2).put("insertText", "send()"))
            .put(new JSONObject().put("label", " send(T value)").put("insertTextFormat", 2)
                .put("insertText", "send<${1:typename T}>(${2:T value})"))
            .put(new JSONObject().put("insertText", "sequence"))
            .put(new JSONObject().put("insertTextFormat", 2).put("insertText", "send(${1:${TM_FILENAME}})"))
            .put(new JSONObject().put("insertTextFormat", 2).put("insertText", "send(${1:value}); otherCode()"));
        java.util.List<IdeCompletionSnapshot.Edit> edits = input.edits(IdeClangdNavigation.completionItems(input, items));
        assertEquals(4, edits.size());
        assertEquals(java.util.Arrays.asList("count", "message"), edits.get(0).call.arguments);
        assertTrue(edits.get(1).call.arguments.isEmpty());
        assertEquals(java.util.Collections.singletonList("T"), edits.get(2).call.typeArguments);
        assertEquals(java.util.Collections.singletonList("value"), edits.get(2).call.arguments);
        assertNull(edits.get(3).call);
    }
    @Test public void javaUsesSignatureArityAndSkipsReferencesAndExistingCalls() throws Exception {
        JSONObject item = new JSONObject().put("name", "send").put("kind", "METHOD")
            .put("detail", "<T>(java.util.Map<T,java.util.List<T>>,int)void");
        JSONObject result = new JSONObject().put("completions", new JSONArray().put(item));
        for (String source : new String[]{"object.se", "object.se /* existing */ (value, 2)", "object::<User>se", "object::se"}) {
            int offset = source.lastIndexOf("se") + 2;
            IdeCompletionSnapshot input = new IdeCompletionSnapshot(project, file, session(source), offset);
            IdeCompletionCall call = input.edits(result).get(0).call;
            if (source.equals("object.se")) assertEquals(java.util.Arrays.asList("arg1", "arg2"), call.arguments);
            else assertNull(call);
        }
        item.put("detail", "()void");
        assertTrue(new IdeCompletionSnapshot(project, file, session("object.se"), 9).edits(result).get(0).call.arguments.isEmpty());
    }
    @Test public void staticImportIsLimitedToOneMatchingMemberDeclaration() throws Exception {
        String source = "package demo;\r\nclass Demo { int n = max(1, 2); }";
        IdeCompletionSnapshot snapshot = new IdeCompletionSnapshot(project, file, session(source), source.indexOf("max") + 3);
        String statement = "\r\nimport static java.lang.Math.max;\r\n\r\n";
        JSONObject imported = new JSONObject().put("name", "java.lang.Math.max").put("offset", 13)
            .put("staticImport", true).put("text", statement);
        JSONObject item = new JSONObject().put("name", "max").put("detail", "static java.lang.Math.max")
            .put("kind", "METHOD").put("importEdit", imported);
        JSONObject result = new JSONObject().put("completions", new JSONArray().put(item));
        assertEquals(statement, snapshot.edits(result).get(0).importText);
        for (String invalid : new String[]{"import java.lang.Math.max;\r\n", statement + "class Extra {}"}) {
            imported.put("text", invalid);
            try { snapshot.edits(result); fail("Malformed static import accepted"); } catch (IOException expected) {}
        }
    }
    @Test public void themeAttributeValueReplacementKeepsTheValueInsideItsQuotes() throws Exception {
        File xml = new File(project, "res/layout/main.xml");
        String source = "<TextView style='?attr/theTail'/>";
        int start = source.indexOf('?'), end = source.indexOf('\'', start);
        IdeEditorSession session = new IdeEditorSession();
        session.documents.put(xml.getPath(), new IdeEditorSession.Document(source, source));
        IdeCompletionSnapshot snapshot = new IdeCompletionSnapshot(project, xml, session, start + "?attr/the".length());
        JSONObject item = new JSONObject().put("name", "?attr/themeTitle").put("detail", "Theme attribute")
            .put("start", start).put("end", end).put("xmlStructuredValue", true);
        JSONObject result = new JSONObject().put("completions", new JSONArray().put(item));
        IdeCompletionSnapshot.Edit edit = snapshot.edits(result).get(0);
        assertEquals("<TextView style='?attr/themeTitle'/>", source.substring(0, edit.start) + edit.name + source.substring(edit.end));
        item.put("end", end + 1);
        try { snapshot.edits(result); fail("Edit crossed closing quote"); } catch (IOException expected) {}
    }
    @Test public void typeAndApiMetadataAreOptionalBoundedAndDoNotChangeEdit()throws Exception {
        IdeCompletionSnapshot input=new IdeCompletionSnapshot(project,file,session("view.setF"),9);
        JSONObject item=new JSONObject().put("name","setForeground").put("detail","(Drawable)void").put("kind","METHOD")
            .put("api",new JSONObject().put("since",23).put("deprecated",28).put("removed",34));
        JSONObject response=new JSONObject().put("completions",new JSONArray().put(item));
        IdeCompletionSnapshot.Edit edit=input.edits(response).get(0);assertEquals("METHOD",edit.kind);assertEquals(23,edit.api.since);assertEquals(28,edit.api.deprecated);assertEquals(34,edit.api.removed);
        assertEquals(5,edit.start);assertEquals(9,edit.end);assertEquals("setForeground",edit.name);
        item.remove("api");item.remove("kind");edit=input.edits(response).get(0);assertNull(edit.api);assertEquals("",edit.kind);
        for(Object malformed:new Object[]{"23",23.5,-1,256,JSONObject.NULL}){
            item.put("api",new JSONObject().put("since",malformed));try{input.edits(response);fail("Invalid API metadata accepted");}catch(IOException expected){}
        }
        item.remove("api");item.put("kind","METHOD\nCLASS");try{input.edits(response);fail();}catch(IOException expected){}
    }
    @Test public void midTokenEditUsesWholeIdentifierAndUtf16OffsetsAfterEmoji() throws Exception {
        String text = "// 😀\nclass Demo { Object x = helper.draTail; }";
        int offset = text.indexOf("draTail") + 3;
        IdeCompletionSnapshot input = new IdeCompletionSnapshot(project, file, session(text), offset);
        IdeCompletionSnapshot.Edit edit = input.edits(new JSONObject().put("completions", new JSONArray()
            .put(new JSONObject().put("name", "draftOnly").put("detail", "int")))).get(0);
        assertEquals(text.indexOf("draTail"), edit.start); assertEquals(text.indexOf("draTail") + 7, edit.end);
        assertTrue((text.substring(0, edit.start) + edit.name + text.substring(edit.end)).contains("helper.draftOnly;"));
    }
    @Test public void insertionAfterDotHasEmptyRangeAndRejectsNavigationAndSelection() throws Exception {
        String text = "helper."; IdeEditorSession session = session(text);
        IdeCompletionSnapshot input = new IdeCompletionSnapshot(project, file, session, text.length());
        assertEquals(text.length(), input.start); assertEquals(input.start, input.end);
        assertTrue(input.matches(file, session, text.length(), text.length()));
        assertFalse(input.matches(file, session, text.length() - 1, text.length() - 1));
        assertFalse(input.matches(file, session, text.length(), text.length() + 1));
        session.documents.put("/project/Other.java", new IdeEditorSession.Document("class Other {}", ""));
        assertFalse(input.matches(file, session, text.length(), text.length()));
    }
    @Test public void otherDraftVersionChangesInvalidateEvenWhenTextIsRestored() throws Exception {
        String text = "helper.dra"; IdeEditorSession session = session(text);
        IdeEditorSession.Document other = new IdeEditorSession.Document("class Other {}", "");
        session.documents.put("/project/Other.java", other);
        IdeCompletionSnapshot input = new IdeCompletionSnapshot(project, file, session, text.length());
        other.version++;
        assertFalse(input.matches(file, session, text.length(), text.length()));
    }
    @Test public void separatorsAndInvalidPositionsDoNotTriggerRequests() {
        assertFalse(IdeCompletionSnapshot.canComplete("", 0)); assertFalse(IdeCompletionSnapshot.canComplete("x;", 2));
        assertFalse(IdeCompletionSnapshot.canComplete("x ", 2)); assertFalse(IdeCompletionSnapshot.canComplete("x", 2));
        assertTrue(IdeCompletionSnapshot.canComplete("helper.", 7)); assertTrue(IdeCompletionSnapshot.canComplete("helper.val", 10));
    }
    @Test public void memberReferenceSeparatorTriggersAndKeywordReplacesOnlyItsToken()throws Exception {
        assertFalse(IdeCompletionSnapshot.canComplete("String:",7));assertTrue(IdeCompletionSnapshot.canComplete("String::",8));
        String text="String::neTail";IdeCompletionSnapshot snapshot=new IdeCompletionSnapshot(project,file,session(text),10);
        IdeCompletionSnapshot.Edit edit=snapshot.edits(new JSONObject().put("completions",new JSONArray().put(new JSONObject().put("name","new").put("detail","constructor reference").put("kind","KEYWORD")))).get(0);
        assertEquals(8,edit.start);assertEquals(text.length(),edit.end);assertEquals("new",edit.name);assertEquals(-1,edit.importOffset);
        IdeCompletionSnapshot empty=new IdeCompletionSnapshot(project,file,session("String::"),8);assertEquals(8,empty.start);assertEquals(8,empty.end);
    }
    @Test public void optionalClassMatchUsesCapturedIdentifierAndRejectsReceiverOrDisabledLowercase() throws Exception {
        String text = "// 😀\nclass Demo { rainbowWTail value; }";
        int start = text.indexOf("rainbowW");
        IdeCompletionSnapshot receipt = new IdeCompletionSnapshot(project, file, session(text), start + 8);
        JSONObject candidate = new JSONObject().put("name", "RainbowWidget").put("detail", "lib.RainbowWidget")
            .put("kind", "CLASS").put("identifierClassMatch", "CASE_INSENSITIVE_PREFIX")
            .put("importEdit", new JSONObject().put("name", "lib.RainbowWidget").put("offset", 6)
                .put("text", "import lib.RainbowWidget;\n\n"));
        JSONObject result = new JSONObject().put("completions", new JSONArray().put(candidate));
        assertTrue(receipt.edits(result).isEmpty());
        result.put("identifierClassMatchPreference", false);
        assertTrue(receipt.edits(result).isEmpty());
        result.put("identifierClassMatchPreference", true);
        IdeCompletionSnapshot.Edit edit = receipt.edits(result).get(0);
        assertEquals(start, edit.start);
        assertEquals(start + "rainbowWTail".length(), edit.end);
        assertEquals("RainbowWidget", edit.name);
        assertEquals(6, edit.importOffset);

        String receiver = "view. rainbowW";
        assertTrue(new IdeCompletionSnapshot(project, file, session(receiver), receiver.length()).edits(result).isEmpty());
        String typo = "RainbowWidgt";
        IdeCompletionSnapshot fuzzy = new IdeCompletionSnapshot(project, file, session(typo), typo.length());
        result.put("identifierClassMatchPreference", false);
        candidate.put("identifierClassMatch", "PARTIAL_MATCH").remove("importEdit");
        assertEquals("RainbowWidget", fuzzy.edits(result).get(0).name);
        candidate.put("kind", "METHOD");
        assertTrue(fuzzy.edits(result).isEmpty());
    }
    @Test(expected = IOException.class) public void malformedSemanticEditCannotInsertNewlinesOrStatements() throws Exception {
        new IdeCompletionSnapshot(project, file, session("x.y"), 3).edits(new JSONObject().put("completions", new JSONArray()
            .put(new JSONObject().put("name", "y;\nthrow x").put("detail", "invalid"))));
    }
    @Test public void importEditIsBoundedAndCannotInjectStatementsOrReplaceSource() throws Exception {
        String text="package app;\nclass Demo { Arr value; }"; int offset=text.indexOf("Arr")+3;
        IdeCompletionSnapshot input=new IdeCompletionSnapshot(project,file,session(text),offset);
        JSONObject header=new JSONObject().put("offset",12).put("name","java.util.ArrayList").put("text","\nimport java.util.ArrayList;\n\n");
        JSONObject candidate=new JSONObject().put("name","ArrayList").put("detail","java.util.ArrayList").put("importEdit",header);
        JSONObject response=new JSONObject().put("completions",new JSONArray().put(candidate));
        IdeCompletionSnapshot.Edit edit=input.edits(response).get(0); assertEquals(12,edit.importOffset);assertEquals(header.getString("text"),edit.importText);
        for(String invalid:new String[]{"\nimport java.util.ArrayList; System.exit(0);\n","\nimport static java.util.ArrayList;\n","import java.util.ArrayList;"}) {
            header.put("text",invalid);try{input.edits(response);fail("Accepted injected import");}catch(IOException expected){}
        }
        header.put("text","\nimport java.util.ArrayList;\n").put("offset",offset);
        try{input.edits(response);fail("Accepted overlapping import");}catch(IOException expected){}
        header.put("offset",0).put("name","java.util.Other");
        try{input.edits(response);fail("Accepted unrelated import");}catch(IOException expected){}
    }
    @Test public void manualCompletionCanCaptureEmptyImportPrefixWithoutAutomaticTrigger() throws Exception {
        String text="import "; assertFalse(IdeCompletionSnapshot.canComplete(file,text,text.length()));
        IdeEditorSession state=session(text);
        IdeCompletionSnapshot input=new IdeCompletionSnapshot(project,file,state,text.length(),false);
        assertEquals(text.length(),input.start);assertTrue(input.matches(file,state,text.length(),text.length()));
    }
    @Test public void supplementaryIdentifierIsNeverSplitAndUnrelatedCandidatesAreFiltered() throws Exception {
        String text = "obj.\uD801\uDC00Tail"; int offset = "obj.\uD801\uDC00".length();
        assertFalse(IdeCompletionSnapshot.canComplete(text, offset - 1));
        IdeCompletionSnapshot input = new IdeCompletionSnapshot(project, file, session(text), offset);
        assertEquals(4, input.start); assertEquals(text.length(), input.end);
        java.util.List<IdeCompletionSnapshot.Edit> edits = input.edits(new JSONObject().put("completions", new JSONArray()
            .put(new JSONObject().put("name", "\uD801\uDC00Value").put("detail", "int"))
            .put(new JSONObject().put("name", "unrelated").put("detail", "int"))));
        assertEquals(1, edits.size()); assertEquals("\uD801\uDC00Value", edits.get(0).name);
    }
}
