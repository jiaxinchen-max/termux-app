package com.termux.ui.ide;

import java.io.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class IdeXmlCompletionSnapshotTest {
    private final File project = new File("/project"), file = new File(project, "app/src/main/AndroidManifest.xml");
    private IdeCompletionSnapshot snapshot(String text, int offset) throws Exception {
        IdeEditorSession session = new IdeEditorSession();
        session.documents.put(file.getPath(), new IdeEditorSession.Document(text, text));
        return new IdeCompletionSnapshot(project, file, session, offset);
    }
    private JSONObject item(String name, long start, long end) throws Exception {
        return new JSONObject().put("completions", new JSONArray().put(new JSONObject().put("name", name)
            .put("detail", "SDK resource").put("start", start).put("end", end)));
    }
    @Test public void manifestAndRecognizedResourceFilesAreEligible() {
        assertTrue(IdeCompletionSnapshot.supports(file));
        for (String folder : new String[]{"layout-land", "anim", "animator-v21", "drawable-night", "menu", "transition", "xml"}) {
            assertTrue(folder, IdeCompletionSnapshot.supports(new File(project, "res/" + folder + "/example.xml")));
        }
        assertFalse(IdeCompletionSnapshot.supports(new File(project, "res/values/strings.xml")));
        assertFalse(IdeCompletionSnapshot.supports(new File(project, "res/layouts/wrong.xml")));
        assertFalse(IdeCompletionSnapshot.supports(new File(project, "layout/Demo.txt")));
    }
    @Test public void xmlDelimitersCanTriggerEmptyCandidatesWithoutChangingJavaTriggers() {
        for (String text : new String[]{"<", "</", "<View ", "<View a:", "<View a=\"", "<View a='", "<View a=\"@", "<View a=\"top|"})
            assertTrue(text, IdeCompletionSnapshot.canComplete(file, text, text.length()));
        assertFalse(IdeCompletionSnapshot.canComplete(file, "<View/>", 7));
        assertFalse(IdeCompletionSnapshot.canComplete(file, "\n", 1));
        assertFalse(IdeCompletionSnapshot.canComplete(new File(project, "Demo.java"), "x=\"", 3));
    }
    @Test public void booleanEditUsesServerRangeAndPreservesQuoteAndUtf16Prefix() throws Exception {
        String text = "<!-- 😀 --><activity a:exported='trSuffix'/>"; int from = text.indexOf("trSuffix"), to = from + 8;
        IdeCompletionSnapshot input = snapshot(text, from + 2); assertTrue(input.xml);
        IdeCompletionSnapshot.Edit edit = input.edits(item("true", from, to)).get(0);
        assertEquals("<!-- 😀 --><activity a:exported='true'/>", text.substring(0, edit.start) + edit.name + text.substring(edit.end));
    }
    @Test public void manifestLiteralMayReplaceShortOrFuzzyInputOnlyInsideItsQuotedValue() throws Exception {
        String text = "<uses-permission a:name='CAMRA'/>";
        int from = text.indexOf("CAMRA"), to = from + "CAMRA".length();
        IdeCompletionSnapshot snapshot = snapshot(text, to);
        JSONObject result = item("android.permission.CAMERA", from, to);
        assertTrue(snapshot.edits(result).isEmpty());
        JSONObject candidate = result.getJSONArray("completions").getJSONObject(0);
        candidate.put("xmlManifestLiteral", true);
        IdeCompletionSnapshot.Edit edit = snapshot.edits(result).get(0);
        assertEquals("<uses-permission a:name='android.permission.CAMERA'/>",
            text.substring(0, edit.start) + edit.name + text.substring(edit.end));
        candidate.put("name", "android.permission.CAMERA' extra='");
        assertThrows(IOException.class, () -> snapshot.edits(result));
        candidate.put("name", "android.permission.CAMERA").put("start", from - 1);
        assertThrows(IOException.class, () -> snapshot.edits(result));
    }

    @Test public void structuredResourceReplacementMustKeepTheQuotedXmlBoundary() throws Exception {
        String text = "<TextView a:text='probeTail'/>";
        int from = text.indexOf("probe"), offset = text.indexOf("Tail"), to = text.indexOf("'", offset);
        IdeCompletionSnapshot input = snapshot(text, offset);
        JSONObject response = item("@source.code:string/probe_title", from, to);
        JSONObject row = response.getJSONArray("completions").getJSONObject(0);
        assertTrue(input.edits(response).isEmpty());
        row.put("xmlStructuredValue", true);
        IdeCompletionSnapshot.Edit edit = input.edits(response).get(0);
        assertEquals("<TextView a:text='@source.code:string/probe_title'/>",
            text.substring(0, edit.start) + edit.name + text.substring(edit.end));
        row.put("end", to + 1);
        assertThrows(IOException.class, () -> input.edits(response));
        row.put("end", to).put("name", "@string/probe' extra='");
        assertThrows(IOException.class, () -> input.edits(response));
    }

    @Test public void projectLayoutTagCanReplaceOnlyTheOpeningTagName() throws Exception {
        File layout = new File(project, "res/layout-land/test.xml");
        String text = "<!-- 😀 --><library.widgets.PanleTail android:id='@+id/card'/>";
        int from = text.indexOf("library"), offset = text.indexOf("Tail"), to = text.indexOf(" android");
        IdeEditorSession session = new IdeEditorSession();
        session.documents.put(layout.getPath(), new IdeEditorSession.Document(text, text));
        IdeCompletionSnapshot snapshot = new IdeCompletionSnapshot(project, layout, session, offset);
        assertEquals("library.widgets.Panle", IdeCompletionSnapshot.layoutTagPrefix(layout, text, offset));
        assertNull(IdeCompletionSnapshot.layoutTagPrefix(layout, "</library.widgets.Panle", 23));
        JSONObject result = item("library.widgets.Panel", from, to);
        JSONObject candidate = result.getJSONArray("completions").getJSONObject(0);
        candidate.put("xmlLayoutClass", true);
        IdeCompletionSnapshot.Edit edit = snapshot.edits(result).get(0);
        assertEquals("<!-- 😀 --><library.widgets.Panel android:id='@+id/card'/>",
            text.substring(0, edit.start) + edit.name + text.substring(edit.end));
        candidate.put("start", from + 2);
        assertThrows(IOException.class, () -> snapshot.edits(result));
        candidate.put("start", from).put("name", "library.widgets.Panel/><Other");
        assertThrows(IOException.class, () -> snapshot.edits(result));
    }
    @Test public void flagSegmentAndResourceReferenceRangesPreserveAdjacentValues() throws Exception {
        String text = "<View a:gravity=\"top|stSuffix|bottom\"/>"; int start = text.indexOf("stSuffix"), end = start + 8;
        IdeCompletionSnapshot input = snapshot(text, start + 2); IdeCompletionSnapshot.Edit edit = input.edits(item("start", start, end)).get(0);
        assertEquals("<View a:gravity=\"top|start|bottom\"/>", text.substring(0, edit.start) + edit.name + text.substring(edit.end));
        text = "<View a:text=\"@string/drSuffix\"/>"; start = text.indexOf("@string"); end = text.indexOf('"', start);
        input = snapshot(text, start + "@string/dr".length()); edit = input.edits(item("@string/draft_value", start, end)).get(0);
        assertTrue((text.substring(0, edit.start) + edit.name + text.substring(edit.end)).contains("\"@string/draft_value\""));
    }
    @Test public void emptyAttributePrefixAcceptsNamespacedNamesAndRejectsUnrelatedCandidates() throws Exception {
        String text = "<View a:"; IdeCompletionSnapshot input = snapshot(text, text.length());
        assertEquals("a:layout_width", input.edits(item("a:layout_width", 6, 8)).get(0).name);
        assertTrue(input.edits(item("b:layout_width", 6, 8)).isEmpty());
        input = snapshot("<View a=\"", 9); assertEquals(1, input.edits(item("true", 9, 9)).size());
    }
    @Test public void invalidOverflowingOrSurrogateSplittingRangesCannotApply() throws Exception {
        String text = "<!-- 😀 --><activity a:exported=\"tr\"/>"; int offset = text.indexOf("tr\"") + 2;
        IdeCompletionSnapshot input = snapshot(text, offset);
        for (long[] bounds : new long[][]{{-1, offset}, {offset + 1, offset + 1}, {0, Long.MAX_VALUE}, {0, 1L << 32}, {6, offset}}) {
            try { input.edits(item("true", bounds[0], bounds[1])); fail("Accepted invalid edit " + bounds[0] + ":" + bounds[1]); }
            catch (IOException expected) { }
        }
    }
    @Test(expected = IOException.class) public void xmlCandidateControlCharactersAreRejected() throws Exception {
        String text = "<activity a:exported=\"tr"; IdeCompletionSnapshot input = snapshot(text, text.length());
        input.edits(item("true\n", text.length() - 2, text.length()));
    }

    @Test public void rootNamespaceAndAttributeUseTheSameReceiptAndAdjustedCaret() throws Exception {
        String text = "<!-- 😀 -->\r\n<manifest package='test.app'><application labTail='value'/></manifest>";
        int from = text.indexOf("labTail"), root = text.indexOf(" package");
        IdeCompletionSnapshot input = snapshot(text, from + 3);
        JSONObject result = item("android:label", from, from + "labTail".length());
        JSONObject row = result.getJSONArray("completions").getJSONObject(0);
        row.put("xmlAttribute", true).put("namespaceEdit", new JSONObject().put("offset", root).put("prefix", "android")
            .put("uri", "http://schemas.android.com/apk/res/android"));
        IdeCompletionSnapshot.Edit edit = input.edits(result).get(0);
        assertEquals(root, edit.importOffset);
        assertEquals(" xmlns:android=\"http://schemas.android.com/apk/res/android\"", edit.importText);
        assertEquals(from + edit.name.length() + edit.importText.length(), edit.caret());
        JSONObject declaration = row.getJSONObject("namespaceEdit");
        declaration.put("uri", "https://other.invalid");
        assertThrows(IOException.class, () -> input.edits(result));
        declaration.put("uri", "http://schemas.android.com/apk/res/android").put("offset", from + 1);
        assertThrows(IOException.class, () -> input.edits(result));
        declaration.put("offset", root).put("prefix", "app");
        assertThrows(IOException.class, () -> input.edits(result));
    }
}
