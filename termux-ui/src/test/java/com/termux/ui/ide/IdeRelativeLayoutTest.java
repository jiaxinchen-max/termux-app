package com.termux.ui.ide;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.view.View;
import android.widget.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, manifest=Config.NONE, qualifiers="mdpi")
public class IdeRelativeLayoutTest {
    private Context context;
    private IdeLayoutPreview preview;
    @Before public void setUp() {
        context=RuntimeEnvironment.getApplication();
        context.getApplicationInfo().targetSdkVersion=28;
        context.getApplicationInfo().flags&=~ApplicationInfo.FLAG_SUPPORTS_RTL;
        preview=new IdeLayoutPreview(context,Collections.emptyMap(),p->{},(p,v)->{},(p,i)->{});
    }
    private static String xml(String attributes,String children) {
        return "<RelativeLayout xmlns:a='"+IdeLayoutDocument.ANDROID+"' "+attributes+">"+children+"</RelativeLayout>";
    }
    private static String child(String name,String attributes) {
        return "<TextView a:id='@+id/"+name+"' a:layout_width='40dp' a:layout_height='20dp' "+attributes+"/>";
    }
    private RelativeLayout render(String text)throws Exception {
        return (RelativeLayout)preview.render(new IdeLayoutDocument(text));
    }
    private static void layout(View root) {
        root.measure(View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(200,View.MeasureSpec.EXACTLY));
        root.layout(0,0,300,200);
    }
    @Test public void relativeAttributeChoicesUseUniqueDirectSiblingsWithoutChangingXml()throws Exception {
        String source=xml("",child("self","")+child("anchor","")
            +"<View a:id='@id/forward'/><View a:id='@+id/duplicate'/><View a:id='@id/duplicate'/><View a:id='@id/self'/>"
            +"<View a:id='@android:id/content'/><RelativeLayout a:id='@+id/group'><View a:id='@+id/deep'/></RelativeLayout>");
        IdeLayoutDocument document=new IdeLayoutDocument(source);
        assertEquals(Arrays.asList("@id/anchor","@id/forward","@id/group"),document.attributeChoices("0","a:layout_below"));
        assertEquals(source,document.xml());assertFalse(document.canUndo());
    }
    @Test public void relativeAttributeChoicesRespectNamespaceParentAndValueKind()throws Exception {
        IdeLayoutDocument document=new IdeLayoutDocument(xml("xmlns:x='urn:other'",child("self","")+child("anchor","")));
        assertEquals(Arrays.asList("true","false"),document.attributeChoices("0","a:layout_alignParentEnd"));
        assertEquals(Arrays.asList("inherit","ltr","rtl","locale"),document.attributeChoices("","a:layoutDirection"));
        assertNull(document.attributeChoices("0","x:layout_below"));assertNull(document.attributeChoices("0","layout_below"));
        assertNull(document.attributeChoices("0","a:text"));assertNull(document.attributeChoices("","a:layout_below"));
        assertTrue(new IdeLayoutDocument(xml("","<View/>")).attributeChoices("0","a:layout_below").isEmpty());
    }
    @Test public void relativeAttributeChoicesRefreshAfterIdEditsMovesAndUndo()throws Exception {
        IdeLayoutDocument document=new IdeLayoutDocument(xml("",child("self","")+child("anchor","")+"<RelativeLayout a:id='@+id/group'/>"));
        document.setAttribute("1","a:id","@+id/renamed");
        assertEquals(Arrays.asList("@id/renamed","@id/group"),document.attributeChoices("0","a:layout_toEndOf"));
        document.undo();assertEquals(Arrays.asList("@id/anchor","@id/group"),document.attributeChoices("0","a:layout_toEndOf"));
        document.move("1","2",0);assertEquals(Arrays.asList("@id/group"),document.attributeChoices("0","a:layout_toEndOf"));
        document.undo();assertEquals(Arrays.asList("@id/anchor","@id/group"),document.attributeChoices("0","a:layout_toEndOf"));
    }
    @Test public void forwardSiblingAnchorsFollowIdsAfterDocumentReorder()throws Exception {
        String source=xml("",child("follower","a:layout_below='@id/anchor' a:layout_alignLeft='@id/anchor'")
            +child("anchor","a:layout_alignParentRight='true' a:layout_alignParentTop='true' a:layout_marginRight='11dp' a:layout_marginTop='7dp'"));
        IdeLayoutDocument document=new IdeLayoutDocument(source);
        RelativeLayout root=(RelativeLayout)preview.render(document);layout(root);
        View follower=root.getChildAt(0),anchor=root.getChildAt(1);
        assertEquals(249,anchor.getLeft());assertEquals(7,anchor.getTop());
        assertEquals(anchor.getBottom(),follower.getTop());assertEquals(anchor.getLeft(),follower.getLeft());
        assertNotEquals(View.NO_ID,anchor.getId());assertNotEquals(anchor.getId(),follower.getId());
        assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());assertEquals(source,document.xml());
        document.move("1","",0);
        root=(RelativeLayout)preview.render(document);layout(root);
        assertEquals(root.getChildAt(0).getBottom(),root.getChildAt(1).getTop());
        assertEquals(249,root.getChildAt(1).getLeft());
        document.undo();assertEquals(source,document.xml());
    }
    @Test public void parentAlignmentCenteringAndFalseFlagsUseAndroidGeometry()throws Exception {
        RelativeLayout root=render(xml("",child("center","a:layout_centerInParent='true'")
            +child("corner","a:layout_alignParentRight='true' a:layout_alignParentBottom='true' a:layout_marginRight='5dp' a:layout_marginBottom='9dp'")
            +child("falseFlag","a:layout_centerInParent='false' a:layout_alignParentRight='false'")));
        layout(root);
        assertEquals(130,root.getChildAt(0).getLeft());assertEquals(90,root.getChildAt(0).getTop());
        assertEquals(255,root.getChildAt(1).getLeft());assertEquals(171,root.getChildAt(1).getTop());
        assertEquals(0,root.getChildAt(2).getLeft());assertEquals(0,root.getChildAt(2).getTop());
        assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());
    }
    @Test public void logicalRulesAndMarginsResolveInRtl()throws Exception {
        RelativeLayout root=render(xml("a:layoutDirection='rtl'",child("anchor","a:layout_alignParentStart='true' a:layout_marginStart='8dp'")
            +child("after","a:layout_toEndOf='@id/anchor'")
            +child("end","a:layout_alignParentEnd='true' a:layout_marginEnd='13dp'")));
        layout(root);
        assertEquals(View.LAYOUT_DIRECTION_RTL,root.getLayoutDirection());
        assertEquals(0,context.getApplicationInfo().flags & ApplicationInfo.FLAG_SUPPORTS_RTL);
        assertEquals(292,root.getChildAt(0).getRight());
        assertEquals(root.getChildAt(0).getLeft(),root.getChildAt(1).getRight());
        assertEquals(13,root.getChildAt(2).getLeft());
        assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());
    }
    @Test public void sameAxisCyclesAndSelfReferencesAreOmittedWithoutLosingOtherRules()throws Exception {
        String source=xml("",child("first","a:layout_toRightOf='@id/second' a:layout_alignParentTop='true'")
            +child("second","a:layout_toRightOf='@id/first' a:layout_below='@id/second'")
            +child("third","a:layout_below='@id/first' a:layout_alignParentRight='true'"));
        IdeLayoutDocument document=new IdeLayoutDocument(source);
        RelativeLayout root=(RelativeLayout)preview.render(document);layout(root);
        for(int i=0;i<2;i++)assertEquals(0,((RelativeLayout.LayoutParams)root.getChildAt(i).getLayoutParams()).getRules()[RelativeLayout.RIGHT_OF]);
        assertEquals(root.getChildAt(0).getBottom(),root.getChildAt(2).getTop());
        assertEquals(260,root.getChildAt(2).getLeft());
        assertTrue(preview.warnings.toString().contains("(cycle)"));assertTrue(preview.warnings.toString().contains("(self)"));
        assertEquals(source,document.xml());assertFalse(document.canUndo());
    }
    @Test public void dependenciesAcrossDifferentAxesRemainValid()throws Exception {
        RelativeLayout root=render(xml("",child("first","a:layout_toRightOf='@id/second'")
            +child("second","a:layout_below='@id/first'")));
        layout(root);
        assertEquals(root.getChildAt(1).getRight(),root.getChildAt(0).getLeft());
        assertEquals(root.getChildAt(0).getBottom(),root.getChildAt(1).getTop());
        assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());
    }
    @Test public void nestedScopesReuseNamesAndDoNotBindMissingOuterAnchorsToDescendants()throws Exception {
        String nested="<RelativeLayout a:id='@+id/nested' a:layout_width='100dp' a:layout_height='80dp'>"
            +child("anchor","a:layout_alignParentRight='true'")+child("inside","a:layout_below='@id/anchor'")+"</RelativeLayout>";
        RelativeLayout root=render(xml("",nested+child("outside","a:layout_below='@id/anchor' a:layout_alignWithParentIfMissing='true'")));
        layout(root);
        RelativeLayout inner=(RelativeLayout)root.getChildAt(0);
        assertEquals(inner.getChildAt(0).getBottom(),inner.getChildAt(1).getTop());
        assertEquals(0,root.getChildAt(1).getTop());
        assertTrue(preview.warnings.toString().contains("(missing sibling)"));
        assertFalse(preview.warnings.toString().contains("(duplicate)"));
        root=render(xml("",child("anchor","")+nested));layout(root);
        assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());
        assertNotEquals(root.getChildAt(0).getId(),((RelativeLayout)root.getChildAt(1)).getChildAt(0).getId());
    }
    @Test public void duplicateIdsAndUnsupportedReferencesAreReportedWithoutArbitraryBinding()throws Exception {
        String source=xml("",child("same","")+child("same","")
            +child("follower","a:layout_below='@id/same' a:layout_toRightOf='@android:id/content' a:layout_centerHorizontal='maybe'"));
        IdeLayoutDocument document=new IdeLayoutDocument(source);
        RelativeLayout root=(RelativeLayout)preview.render(document);layout(root);
        RelativeLayout.LayoutParams params=(RelativeLayout.LayoutParams)root.getChildAt(2).getLayoutParams();
        assertEquals(0,params.getRules()[RelativeLayout.BELOW]);assertEquals(0,params.getRules()[RelativeLayout.RIGHT_OF]);
        assertNotEquals(root.getChildAt(0).getId(),root.getChildAt(1).getId());
        assertTrue(preview.warnings.toString().contains("(duplicate)"));
        assertTrue(preview.warnings.toString().contains("@android:id/content"));
        assertTrue(preview.warnings.toString().contains("maybe"));assertEquals(source,document.xml());
    }
    @Test public void missingAnchorKeepsNativeAlignWithParentFallback()throws Exception {
        RelativeLayout root=render(xml("",child("fallback","a:layout_toLeftOf='@id/absent' a:layout_above='@id/absent' a:layout_alignWithParentIfMissing='true'")));
        layout(root);
        assertEquals(300,root.getChildAt(0).getRight());assertEquals(200,root.getChildAt(0).getBottom());
        RelativeLayout.LayoutParams params=(RelativeLayout.LayoutParams)root.getChildAt(0).getLayoutParams();
        assertTrue(params.alignWithParent);assertTrue(params.getRules()[RelativeLayout.LEFT_OF]>0);
        assertTrue(preview.warnings.toString().contains("(missing sibling)"));
    }
    @Test public void palettePropertiesAndHistoryPreserveNamespacesAndUnknownXml()throws Exception {
        String source="<android.widget.RelativeLayout xmlns:a='"+IdeLayoutDocument.ANDROID+"' xmlns:x='urn:keep'>\r\n<!--😀--><TextView x:untouched='yes'/>\r\n</android.widget.RelativeLayout>";
        IdeLayoutDocument document=new IdeLayoutDocument(source);
        assertTrue(IdeLayoutDocument.WIDGETS.contains("RelativeLayout"));assertTrue(IdeLayoutDocument.container("android.widget.RelativeLayout"));
        assertTrue(document.suggestedAttributes("0").contains("a:layout_below"));
        assertTrue(document.suggestedAttributes("0").contains("a:layout_alignParentEnd"));
        assertFalse(document.suggestedAttributes("").contains("a:layout_below"));
        assertTrue(document.suggestedAttributes("0").contains("x:untouched"));
        document.add("","RelativeLayout");String added=document.xml();
        assertEquals("RelativeLayout",document.element("1").getTagName());
        document.move("0","1",0);String moved=document.xml();
        document.setAttribute("0/0","a:layout_alignParentEnd","true");
        assertEquals("yes",document.element("0/0").getAttributeNS("urn:keep","untouched"));
        assertTrue(document.xml().contains("<!--😀-->"));assertFalse(document.xml().replace("\r\n","").contains("\n"));
        document.undo();assertEquals(moved,document.xml());document.undo();assertEquals(added,document.xml());document.undo();assertEquals(source,document.xml());
        document.redo();assertEquals(added,document.xml());
    }
}
