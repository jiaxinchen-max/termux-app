package com.termux.ui.ide;

import org.junit.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.Assert.*;

public class IdeLinuxUiDocumentTest {
    static String fixture(String framework)throws Exception {
        try(InputStream input=IdeLinuxUiDocumentTest.class.getClassLoader().getResourceAsStream("ide/linux/"+framework+"/main.ui")){
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buffer=new byte[2048];int n;
            while((n=input.read(buffer))!=-1)bytes.write(buffer,0,n);return new String(bytes.toByteArray(),StandardCharsets.UTF_8);
        }
    }
    static String path(IdeLinuxUiDocument document,String name){for(IdeLinuxUiDocument.Item item:document.items())if(item.name.equals(name))return item.path;throw new AssertionError(name);}
    @Test public void exactNoOpAndFrameworkDetection()throws Exception {
        for(String framework:Arrays.asList("qt6","gtk3")){
            String xml=fixture(framework);IdeLinuxUiDocument d=new IdeLinuxUiDocument(xml);
            d.properties("",d.properties(""));assertEquals(xml,d.xml());assertFalse(d.changed());assertEquals(4,d.items().size());
            assertEquals(framework.equals("qt6")?IdeLinuxUiDocument.Framework.QT:IdeLinuxUiDocument.Framework.GTK,d.framework);
            assertEquals("Click me",d.properties(path(d,"button")).get("text"));
        }
    }
    @Test public void editsEscapeXmlAndKeepTranslationMetadataCommentsAndConnections()throws Exception {
        String xml=fixture("qt6").replace("<string>Click me</string>","<string notr=\"true\" comment=\"keep\">Click me</string>")
            .replace("<resources/>","<!-- keep-comment --><resources><include location=\"images.qrc\"/></resources>")
            .replace("<connections/>","<connections><connection><sender>button</sender><signal>clicked()</signal><receiver>window</receiver><slot>close()</slot></connection></connections>");
        IdeLinuxUiDocument d=new IdeLinuxUiDocument(xml);d.properties(path(d,"button"),Collections.singletonMap("text","你好 < & \" world "));
        String output=d.xml();assertTrue(output.contains("keep-comment"));assertTrue(output.contains("notr=\"true\""));assertTrue(output.contains("comment=\"keep\""));assertTrue(output.contains("images.qrc"));assertTrue(output.contains("<sender>button</sender>"));
        IdeLinuxUiDocument reloaded=new IdeLinuxUiDocument(output);assertEquals("你好 < & \" world ",reloaded.properties(path(reloaded,"button")).get("text"));
    }
    @Test public void allPaletteControlsRoundTripInBothFormats()throws Exception {
        for(String framework:Arrays.asList("qt6","gtk3")){
            IdeLinuxUiDocument d=new IdeLinuxUiDocument(fixture(framework));
            for(String kind:IdeLinuxUiDocument.PALETTE)d.add(path(d,"layout"),kind,Integer.MAX_VALUE);
            IdeLinuxUiDocument parsed=new IdeLinuxUiDocument(d.xml());assertEquals(14,parsed.items().size());
            Set<String> ids=new HashSet<>();for(IdeLinuxUiDocument.Item item:parsed.items()){assertTrue(item.supported);assertTrue(ids.add(item.name));}
        }
    }
    @Test public void reparentReorderAndUndoRedoPreserveSelection()throws Exception {
        for(String framework:Arrays.asList("qt6","gtk3")){
            IdeLinuxUiDocument d=new IdeLinuxUiDocument(fixture(framework));String original=d.xml();
            d.add(path(d,"layout"),"HBox",Integer.MAX_VALUE);String box=d.name(d.selected());
            d.move(path(d,"button"),path(d,box),0);assertEquals(path(d,box)+"/0",path(d,"button"));
            d.select(path(d,"label"));d.reorder(d.selected(),1);String moved=d.xml();assertEquals("label",d.name(d.selected()));
            d.undo();d.redo();assertEquals(moved,d.xml());assertEquals("label",d.name(d.selected()));
            while(d.canUndo())d.undo();assertEquals(original,d.xml());assertFalse(d.changed());
            d.add(path(d,"layout"),"Entry",0);assertFalse(d.canRedo());
        }
    }
    @Test public void invalidOperationsAreAtomicAndDoNotChangeHistory()throws Exception {
        for(String framework:Arrays.asList("qt6","gtk3")){
            IdeLinuxUiDocument d=new IdeLinuxUiDocument(fixture(framework));String before=d.xml();
            Map<String,String> mixed=new LinkedHashMap<>();mixed.put("text","Temporary");mixed.put("width","-99");
            assertThrows(Exception.class,()->d.properties(path(d,"button"),mixed));assertEquals(before,d.xml());assertFalse(d.canUndo());
            assertThrows(Exception.class,()->d.properties(path(d,"button"),Collections.singletonMap("name","window")));assertEquals(before,d.xml());
            assertThrows(Exception.class,()->d.move(path(d,"layout"),path(d,"layout"),0));assertEquals(before,d.xml());
            assertThrows(Exception.class,()->d.remove(""));assertEquals(before,d.xml());
        }
    }
    @Test public void referencesProtectDeletionAndRename()throws Exception {
        String qt=fixture("qt6").replace("<connections/>","<connections><connection><sender>button</sender><receiver>window</receiver><signal>clicked()</signal><slot>close()</slot></connection></connections>");
        String gtk=fixture("gtk3").replace("<property name=\"label\">Design", "<signal name=\"notify\" handler=\"handler\" object=\"button\"/><property name=\"label\">Design");
        for(String xml:Arrays.asList(qt,gtk)){
            IdeLinuxUiDocument d=new IdeLinuxUiDocument(xml);assertThrows(IOException.class,()->d.remove(path(d,"button")));
            assertThrows(IOException.class,()->d.properties(path(d,"button"),Collections.singletonMap("name","renamed")));assertEquals(xml,d.xml());
        }
    }
    @Test public void unknownControlsAndTheirMetadataSurviveAndCannotBeRemovedAsASubtree()throws Exception {
        for(String framework:Arrays.asList("qt6","gtk3")){
            String xml=fixture(framework).replace(framework.equals("qt6")?"QLabel":"GtkLabel","CustomLabel");
            IdeLinuxUiDocument d=new IdeLinuxUiDocument(xml);assertFalse(d.supported(path(d,"label")));
            assertThrows(IOException.class,()->d.remove(path(d,"layout")));assertThrows(IOException.class,()->d.move(path(d,"label"),path(d,"layout"),0));
            d.properties(path(d,"button"),Collections.singletonMap("text","safe"));assertTrue(d.xml().contains("CustomLabel"));
        }
    }
    @Test public void specialGtkChildrenAndQtGridStructureAreProtected()throws Exception {
        String gtk=fixture("gtk3").replace("<child><object class=\"GtkLabel\"","<child internal-child=\"content_area\"><object class=\"GtkLabel\"");
        IdeLinuxUiDocument g=new IdeLinuxUiDocument(gtk);assertThrows(IOException.class,()->g.add(path(g,"layout"),"Button",0));assertThrows(IOException.class,()->g.remove(path(g,"layout")));assertEquals(gtk,g.xml());
        String qt=fixture("qt6").replace("QVBoxLayout","QGridLayout");IdeLinuxUiDocument q=new IdeLinuxUiDocument(qt);assertThrows(IOException.class,()->q.add(path(q,"layout"),"Button",0));assertEquals(qt,q.xml());
    }
    @Test public void sourceErrorsAndFrameworkChangesLeaveTheDraftIntact()throws Exception {
        IdeLinuxUiDocument d=new IdeLinuxUiDocument(fixture("qt6"));String before=d.xml();
        assertThrows(Exception.class,()->d.replace("<ui>"));assertThrows(Exception.class,()->d.replace(fixture("gtk3")));assertEquals(before,d.xml());
        d.replace(before.replace("Click me","From source"));assertEquals("From source",d.properties(path(d,"button")).get("text"));d.undo();assertEquals(before,d.xml());
    }
    @Test public void refusesEntitiesDuplicateNamesAndResourceExhaustion()throws Exception {
        assertThrows(Exception.class,()->new IdeLinuxUiDocument("<!DOCTYPE ui [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><ui><widget class='QWidget' name='a'/></ui>"));
        assertThrows(Exception.class,()->new IdeLinuxUiDocument(fixture("qt6").replace("name=\"button\"","name=\"label\"")));
        assertThrows(Exception.class,()->new IdeLinuxUiDocument("<ui><widget class='QWidget' name='window'/>"+String.join("",Collections.nCopies(IdeLinuxUiDocument.LIMIT+1," "))+"</ui>"));
        String deep="<ui>"+String.join("",Collections.nCopies(70,"<widget class='QWidget'>"))+String.join("",Collections.nCopies(70,"</widget>"))+"</ui>";
        assertThrows(Exception.class,()->new IdeLinuxUiDocument(deep));
        String wide="<ui><widget class='QWidget' name='window'/>"+String.join("",Collections.nCopies(1801,"<x/>"))+"</ui>";assertThrows(Exception.class,()->new IdeLinuxUiDocument(wide));
    }
    @Test public void deletingOneControlDoesNotEraseTopLevelGtkObjects()throws Exception {
        String xml=fixture("gtk3").replace("</interface>","<object class=\"GtkAdjustment\" id=\"adjustment\"><property name=\"upper\">100</property></object></interface>");
        IdeLinuxUiDocument d=new IdeLinuxUiDocument(xml);d.remove(path(d,"label"));assertEquals(3,d.items().size());assertTrue(d.xml().contains("GtkAdjustment"));assertTrue(d.xml().contains("id=\"adjustment\""));
    }
    @Test public void historyIsBoundedButRemainsUsable()throws Exception {
        IdeLinuxUiDocument d=new IdeLinuxUiDocument(fixture("gtk3"));for(int i=0;i<60;i++)d.properties(path(d,"button"),Collections.singletonMap("text","step"+i));
        int undone=0;while(d.canUndo()){d.undo();undone++;}assertEquals(39,undone);while(d.canRedo())d.redo();assertEquals("step59",d.properties(path(d,"button")).get("text"));
    }
    @Test public void dimensionsOrientationAndTypedPropertiesRoundTrip()throws Exception {
        for(String framework:Arrays.asList("qt6","gtk3")){
            IdeLinuxUiDocument d=new IdeLinuxUiDocument(fixture(framework));
            Map<String,String> props=new LinkedHashMap<>();props.put("width","720");props.put("height","540");d.properties("",props);
            d.properties(path(d,"layout"),Collections.singletonMap("orientation","horizontal"));
            d.add(path(d,"layout"),"CheckBox",0);String check=d.name(d.selected());d.properties(d.selected(),Collections.singletonMap("checked","true"));
            IdeLinuxUiDocument reload=new IdeLinuxUiDocument(d.xml());assertTrue(reload.horizontal(path(reload,"layout")));assertEquals("720",reload.properties("").get("width"));assertEquals("540",reload.properties("").get("height"));assertEquals("true",reload.properties(path(reload,check)).get("checked"));
        }
    }
    @Test public void gtkExplicitPackingPositionsFollowTheEditedOrder()throws Exception {
        String xml=fixture("gtk3").replace("<child><object class=\"GtkButton\"", "<child><packing><property name=\"position\">1</property></packing><object class=\"GtkButton\"");
        IdeLinuxUiDocument d=new IdeLinuxUiDocument(xml);d.reorder(path(d,"button"),-1);
        assertEquals("0/0",path(d,"button"));assertEquals("0",((org.w3c.dom.Element)d.element(path(d,"button")).getParentNode()).getElementsByTagName("packing").item(0).getTextContent());
        assertTrue(d.xml().contains("name=\"position\">0</property>"));
    }
    @Test public void malformedWrappersCannotDeleteAdditionalControls()throws Exception {
        for(String xml:Arrays.asList(
            "<ui><widget class='QWidget' name='root'><layout class='QVBoxLayout' name='layout'><item><widget class='QLabel' name='first'/><widget class='QLabel' name='second'/></item></layout></widget></ui>",
            "<interface><object class='GtkWindow' id='root'><child><object class='GtkBox' id='layout'><child><object class='GtkLabel' id='first'/><object class='GtkLabel' id='second'/></child></object></child></object></interface>")){
            IdeLinuxUiDocument d=new IdeLinuxUiDocument(xml);assertThrows(IOException.class,()->d.remove(path(d,"first")));assertEquals(xml,d.xml());assertEquals(4,d.items().size());
        }
    }
    @Test public void scalarEditsPreserveInnerCommentsAndRefuseUnknownGtkValues()throws Exception {
        for(String framework:Arrays.asList("qt6","gtk3")){
            String xml=fixture(framework).replace("Click me","<!-- value-comment -->Click me");IdeLinuxUiDocument d=new IdeLinuxUiDocument(xml);
            d.properties(path(d,"button"),Collections.singletonMap("text","Changed"));assertTrue(d.xml().contains("value-comment"));assertEquals("Changed",d.properties(path(d,"button")).get("text"));
        }
        String xml=fixture("gtk3").replace("Click me","<unknown>keep me</unknown>");IdeLinuxUiDocument d=new IdeLinuxUiDocument(xml);assertThrows(IOException.class,()->d.properties(path(d,"button"),Collections.singletonMap("text","Changed")));assertEquals(xml,d.xml());
    }
    @Test public void customPropertyTypesAndStructuredTranslationsArePreservedOnRefusal()throws Exception {
        for(String replacement:Arrays.asList("<cstring>Click me</cstring>","<string numerus='yes'><numerusform>Click</numerusform></string>")){
            String xml=fixture("qt6").replace("<string>Click me</string>",replacement);IdeLinuxUiDocument d=new IdeLinuxUiDocument(xml);
            assertThrows(IOException.class,()->d.properties(path(d,"button"),Collections.singletonMap("text","New text")));assertEquals(xml,d.xml());assertFalse(d.canUndo());
        }
    }
    @Test public void gtkFourIsRejectedAndGtkPackingIsRemovedOnlyForCrossContainerMoves()throws Exception {
        assertThrows(IOException.class,()->new IdeLinuxUiDocument(fixture("gtk3").replace("lib=\"gtk+\" version=\"3.20\"","lib=\"gtk\" version=\"4.0\"")));
        String xml=fixture("gtk3").replace("<child><object class=\"GtkButton\"", "<child><packing><property name=\"expand\">True</property></packing><object class=\"GtkButton\"");
        IdeLinuxUiDocument d=new IdeLinuxUiDocument(xml);d.reorder(path(d,"button"),-1);assertTrue(d.xml().contains("<packing>"));d.add(path(d,"layout"),"HBox",Integer.MAX_VALUE);String box=d.name(d.selected());d.move(path(d,"button"),path(d,box),0);assertFalse(d.xml().contains("<packing>"));
    }
    @Test public void combosUseStandardItemsAndKeepEditedValues()throws Exception {
        for(String framework:Arrays.asList("qt6","gtk3")){
            IdeLinuxUiDocument d=new IdeLinuxUiDocument(fixture(framework));d.add(path(d,"layout"),"ComboBox",0);String combo=d.name(d.selected());
            d.properties(d.selected(),Collections.singletonMap("items","One\nTwo"));
            IdeLinuxUiDocument reload=new IdeLinuxUiDocument(d.xml());assertEquals("One\nTwo",reload.properties(path(reload,combo)).get("items"));
            reload.properties(path(reload,combo),Collections.singletonMap("items","One\nTwo\nThree"));assertEquals("One\nTwo\nThree",reload.properties(path(reload,combo)).get("items"));
            reload.properties(path(reload,combo),Collections.singletonMap("items","Only"));assertEquals("Only",reload.properties(path(reload,combo)).get("items"));
            reload.properties(path(reload,combo),Collections.singletonMap("items","\nTwo"));assertEquals("\nTwo",reload.properties(path(reload,combo)).get("items"));
        }
    }
}
