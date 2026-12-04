package com.termux.ui.ide;

import android.content.Context;
import android.os.Looper;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=26)
public class IdeLayoutDesignerTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private static final String START="<?xml version=\"1.0\" encoding=\"utf-8\"?>\r\n<LinearLayout xmlns:a=\"http://schemas.android.com/apk/res/android\" xmlns:app=\"urn:test\" a:orientation=\"vertical\" a:layout_width=\"match_parent\" a:layout_height=\"match_parent\"><!-- keep 😀 --><TextView a:layout_width=\"wrap_content\" a:layout_height=\"wrap_content\" a:text=\"before\" app:custom=\"keep\"/><Button a:layout_width=\"wrap_content\" a:layout_height=\"wrap_content\" a:text=\"button\"/></LinearLayout>";
    @Test public void propertyMutationKeepsUnknownNamespacesCommentsAndEscapesWithExactUndo()throws Exception {
        IdeLayoutDocument model=new IdeLayoutDocument(START);model.setAttribute("0","a:text","Hello <&> 😀");
        assertEquals("Hello <&> 😀",model.element("0").getAttributeNS(IdeLayoutDocument.ANDROID,"text"));assertEquals("keep",model.element("0").getAttributeNS("urn:test","custom"));assertTrue(model.xml().contains("<!-- keep 😀 -->"));assertFalse(model.xml().replace("\r\n","").contains("\n"));
        String after=model.xml();model.undo();assertEquals(START,model.xml());model.redo();assertEquals(after,model.xml());
    }
    @Test public void adapterAttributesUseTheNearestAndroidPrefixAndFilterAssignedValues() throws Exception {
        String uri = IdeLayoutDocument.ANDROID;
        IdeLayoutDocument model = new IdeLayoutDocument("<LinearLayout xmlns:android='" + uri
            + "'><TextView xmlns:android='urn:custom' android:visibility='keep'/>"
            + "<TextView xmlns:a='" + uri + "' a:includeFontPadding='false'/></LinearLayout>");
        String[] adapter = {"includeFontPadding", "visibility", "not:a:name"};
        List<String> offered = model.availableAttributes("0", model.suggestedAttributes("0", adapter));
        assertTrue(offered.contains("android2:includeFontPadding"));
        assertTrue(offered.contains("android2:visibility"));
        assertFalse(offered.contains("android2:not:a:name"));
        assertFalse(offered.contains("android:visibility"));
        model.setAttribute("0", "android2:visibility", "gone");
        assertEquals("gone", model.element("0").getAttributeNS(uri, "visibility"));
        assertEquals("keep", model.element("0").getAttributeNS("urn:custom", "visibility"));
        List<String> existing = model.availableAttributes("1", model.suggestedAttributes("1", adapter));
        assertFalse(existing.contains("a:includeFontPadding"));
        assertFalse(existing.contains("android:includeFontPadding"));
    }

    @Test public void addingChildrenKeepsExistingAncestorNamespaceBindings() throws Exception {
        String uri = IdeLayoutDocument.ANDROID;
        IdeLayoutDocument model = new IdeLayoutDocument("<LinearLayout xmlns:a='urn:root'><LinearLayout xmlns:a='" + uri
            + "'/></LinearLayout>");
        model.add("0", "TextView");
        assertEquals("urn:root", model.element("").lookupNamespaceURI("a"));
        assertEquals("wrap_content", model.element("0/0").getAttributeNS(uri, "layout_width"));
    }
    @Test public void attributeProbeUsesSelectedTagAndRejectsExistingOrForeignAttributes() throws Exception {
        IdeLayoutDocument model = new IdeLayoutDocument(START);
        IdeLayoutDocument.AttributeProbe probe = model.attributeProbe("0");
        assertTrue(probe.text.lastIndexOf("<TextView", probe.offset) > probe.text.indexOf("<LinearLayout"));
        assertTrue(probe.offset < probe.text.indexOf("/>", probe.text.indexOf("<TextView")));
        assertTrue(Character.isWhitespace(probe.text.charAt(probe.offset - 1)));
        List<IdeCompletionSnapshot.Edit> edits = Arrays.asList(
            new IdeCompletionSnapshot.Edit(probe.offset, probe.offset, "a:autoSizeTextType", ""),
            new IdeCompletionSnapshot.Edit(probe.offset, probe.offset, "a:text", ""),
            new IdeCompletionSnapshot.Edit(probe.offset, probe.offset, "app:foreign", ""),
            new IdeCompletionSnapshot.Edit(probe.offset, probe.offset, "xmlns:bad", ""),
            new IdeCompletionSnapshot.Edit(probe.offset - 1, probe.offset, "a:visibility", ""));
        assertEquals(Collections.singletonList("a:autoSizeTextType"), model.attributeSuggestions("0", probe, edits));
        assertEquals(START, model.xml());
        assertFalse(model.canUndo());

        String unbound = "<TextView xmlns:android='urn:custom'/>";
        IdeLayoutDocument withoutAndroid = new IdeLayoutDocument(unbound);
        IdeLayoutDocument.AttributeProbe newPrefix = withoutAndroid.attributeProbe("");
        assertTrue(newPrefix.text.contains("xmlns:android2=\"" + IdeLayoutDocument.ANDROID + "\""));
        assertEquals(unbound, withoutAndroid.xml());
    }
    @Test public void valueSuggestionsCannotEditOtherAttributesOrChangeDesignerHistory() throws Exception {
        IdeLayoutDocument model = new IdeLayoutDocument(START);
        IdeLayoutDocument.ValueProbe probe = model.valueProbe("0", "a:text", "A & B|v");
        String encoded = probe.text.substring(probe.start, probe.offset);
        assertEquals("A &amp; B|v", encoded);
        List<IdeCompletionSnapshot.Edit> edits = Arrays.asList(
            new IdeCompletionSnapshot.Edit(probe.offset - 1, probe.offset, "visible", ""),
            new IdeCompletionSnapshot.Edit(probe.start - 1, probe.offset, "invalid", ""),
            new IdeCompletionSnapshot.Edit(probe.start, probe.offset + 1, "invalid", ""),
            new IdeCompletionSnapshot.Edit(probe.start, probe.offset, "invalid", "", 1, " xmlns:bad=\"x\""));
        assertEquals(Collections.singletonList("A & B|visible"), probe.values(edits));
        assertEquals(START, model.xml());
        assertFalse(model.canUndo());
    }
    @Test public void addRemoveMoveAndHistoryRetainOneRootAndRejectCyclesAtomically()throws Exception {
        IdeLayoutDocument model=new IdeLayoutDocument(START);model.add("","LinearLayout");assertEquals("2",model.selected());model.move("0","2",0);assertEquals("1/0",model.selected());assertEquals("TextView",model.element("1/0").getTagName());
        String before=model.xml();try{model.move("1","1/0",0);fail();}catch(IOException expected){}assertEquals(before,model.xml());
        model.remove("1");assertEquals(2,model.items().size());model.undo();assertEquals(before,model.xml());
        try{model.remove("");fail();}catch(IOException expected){}
    }
    @Test public void scrollCapacityAndUnsupportedParentsDoNotCommitPartialChanges()throws Exception {
        IdeLayoutDocument model=new IdeLayoutDocument("<ScrollView><LinearLayout/></ScrollView>");
        for(String tag:new String[]{"TextView","WebView"}){try{model.add("",tag);fail();}catch(IOException expected){}}
        assertEquals("<ScrollView><LinearLayout/></ScrollView>",model.xml());assertFalse(model.canUndo());
        model.add("0","TextView");try{model.add("0/0","Button");fail();}catch(IOException expected){}
    }
    @Test public void doctypeEntitiesMalformedDepthAndAttributeLimitsAreRejected()throws Exception {
        List<String> bad=new ArrayList<>(Arrays.asList("<!DOCTYPE View [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><View>&x;</View>","<View>","<View a:text='x'/>","<View text='"+"x".repeat(4097)+"'/>"," ".repeat(128*1024+1)));
        bad.add("<LinearLayout>".repeat(27)+"</LinearLayout>".repeat(27));
        for(String text:bad)try{new IdeLayoutDocument(text);fail("accepted invalid/oversized document");}catch(Exception expected){}
        IdeLayoutDocument model=new IdeLayoutDocument(START);try{model.setAttribute("0","missing:text","x");fail();}catch(Exception expected){}assertEquals(START,model.xml());
    }
    @Test public void historyIsBoundedAndNewEditDropsRedoWithoutChangingNoopText()throws Exception {
        IdeLayoutDocument model=new IdeLayoutDocument(START);model.setAttribute("0","a:text","before");assertFalse(model.changed());model.move("0","",0);assertFalse(model.canUndo());
        for(int i=0;i<40;i++)model.setAttribute("0","a:text","v"+i);int count=0;while(model.canUndo()){model.undo();count++;}assertEquals(30,count);assertTrue(model.canRedo());model.setAttribute("0","a:text","branch");assertFalse(model.canRedo());
    }
    @Test public void nativePreviewResolvesLocalValuesAndMarksUnsupportedDataWithoutExecutingIt()throws Exception {
        Context context=RuntimeEnvironment.getApplication();File project=temporary.newFolder(),res=new File(project,"res"),values=new File(res,"values"),layouts=new File(res,"layout");assertTrue(values.mkdirs());assertTrue(layouts.mkdir());
        Files.write(new File(values,"values.xml").toPath(),"<resources><string name='title'>Resolved</string><color name='bg'>#123456</color></resources>".getBytes(StandardCharsets.UTF_8));
        File file=new File(layouts,"main.xml");Map<String,String> resources=IdeLayoutPreview.readResources(project,file);
        IdeLayoutDocument model=new IdeLayoutDocument("<LinearLayout xmlns:android='http://schemas.android.com/apk/res/android' android:orientation='vertical'><TextView android:text='@string/title'/><com.example.DoesNotExist android:custom='x'/></LinearLayout>");
        IdeLayoutPreview preview=new IdeLayoutPreview(context,resources,p->{},(p,v)->{},(p,i)->{});android.view.View root=preview.render(model);assertTrue(root instanceof LinearLayout);assertEquals("Resolved",((TextView)((LinearLayout)root).getChildAt(0)).getText().toString());assertFalse(preview.warnings.isEmpty());assertEquals("com.example.DoesNotExist",model.element("1").getTagName());assertFalse(file.exists());
        assertEquals(LinearLayout.HORIZONTAL,((LinearLayout)preview.render(new IdeLayoutDocument("<LinearLayout/>"))).getOrientation());
    }
    @Test public void applyingDesignerOutputUsesOneEditorUndoAndReceiptRejectsOtherDraftChanges()throws Exception {
        Context context=RuntimeEnvironment.getApplication();File project=temporary.newFolder(),file=new File(project,"main.xml");IdeEditorSession session=new IdeEditorSession();IdeEditorSession.Document document=new IdeEditorSession.Document(START,START);session.documents.put(file.getAbsolutePath(),document);
        IdeDiagnosticsSnapshot receipt=new IdeDiagnosticsSnapshot(project,file,session);IdeLayoutDocument model=new IdeLayoutDocument(START);model.setAttribute("0","a:text","changed");IdeCodeEditor editor=new IdeCodeEditor(context,"main.xml");
        try{editor.setText(START);await(editor);editor.restoreSelection(0,1);editor.applyImportAction(IdeImportAction.plan(START,model.xml()));assertEquals(model.xml(),editor.getText().toString());editor.undo();assertEquals(START,editor.getText().toString());assertEquals(0,editor.getSelectionStart());
            session.documents.put(new File(project,"Other.java").getPath(),new IdeEditorSession.Document("other","other"));assertFalse(receipt.matches(file,session));
        }finally{editor.release();}
    }
    private static void await(IdeCodeEditor editor)throws Exception{for(int i=0;i<300;i++){Shadows.shadowOf(Looper.getMainLooper()).idle();if(editor.isEditable())return;Thread.sleep(10);}fail("Editor layout did not settle");}
}
