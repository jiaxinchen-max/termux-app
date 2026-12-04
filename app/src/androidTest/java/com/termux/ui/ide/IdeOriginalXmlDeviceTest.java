package com.termux.ui.ide;

import android.content.Context;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ide.plugin.api.*;
import com.termux.ui.components.DownloadControl;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.w3c.dom.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeOriginalXmlDeviceTest {
    private static final String NS="http://schemas.android.com/apk/res/android";
    @Test(timeout=120000) public void originalProcessorRunsOnArtAndDrivesMainAndIncludedPreview()throws Exception {
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});
        LayoutXmlPlugin parser=plugin.xml();assertNotNull(parser);
        assertSame(parser.getClass().getClassLoader(),parser.getClass().getClassLoader().loadClass("com.android.aaptcompiler.XmlProcessor").getClassLoader());
        long started=SystemClock.elapsedRealtime();
        String xml="<?xml version=\"1.0\"?><LinearLayout xmlns:a=\""+NS+"\" xmlns:x=\"urn:unrelated\" a:layout_width=\"match_parent\" a:layout_height=\"wrap_content\" a:orientation=\"vertical\"><!--preview comment--><TextView a:id=\"@+id/title\" a:text=\"A &amp; B &#x1f40d;\" x:alpha=\"wrong\" a:alpha=\"0.5\" a:layout_width=\"wrap_content\" a:layout_height=\"wrap_content\"/><include layout=\"@layout/detail\"/></LinearLayout>";
        Document document=parser.parse("/private/project/app/src/main/res/layout/main.xml",xml);Element root=document.getDocumentElement(),text=IdeLayoutDocument.children(root).get(0);
        assertEquals("LinearLayout",root.getTagName());assertEquals(NS,root.lookupNamespaceURI("a"));assertEquals("@+id/title",text.getAttributeNS(NS,"id"));assertEquals("A & B 🐍",text.getAttributeNS(NS,"text"));assertEquals("wrong",text.getAttributeNS("urn:unrelated","alpha"));assertEquals("0.5",text.getAttributeNS(NS,"alpha"));
        Document another=parser.parse("layout/main.xml",xml);assertNotSame(document,another);text.setAttributeNS(NS,"a:text","changed");assertEquals("A & B 🐍",IdeLayoutDocument.children(another.getDocumentElement()).get(0).getAttributeNS(NS,"text"));
        for(String bad:Arrays.asList("", "<View><View></View>","<View/><View/>","<!DOCTYPE View [<!ENTITY secret SYSTEM 'file:///data/data/com.termux/files/home/.ssh/id_rsa'>]><View>&secret;</View>","<!DOCTYPE View SYSTEM 'https://127.0.0.1/probe'><View/>","<View xmlns:a='urn:x' xmlns:b='urn:x' a:p='1' b:p='2'/>","<View unbound:p='1'/>",repeat("<View>",65)+repeat("</View>",65),"<View>"+repeat("<View/>",4096)+"</View>",repeat(" ",1048577))){
            try{parser.parse("layout/bad.xml",bad);fail("Invalid XML accepted: "+bad.substring(0,Math.min(100,bad.length())));}catch(IOException expected){}
        }
        Thread.currentThread().interrupt();try{parser.parse("layout/main.xml",xml);fail("Cancelled parse accepted");}catch(InterruptedIOException expected){}finally{Thread.interrupted();}
        String detail="<TextView xmlns:q=\""+NS+"\" q:layout_width=\"wrap_content\" q:layout_height=\"wrap_content\" q:text=\"Included original parser\"/>";
        Map<String,String> layouts=new HashMap<>();layouts.put("@layout/detail",detail);
        IdeLayoutResources resources=new IdeLayoutResources(Collections.emptyMap(),layouts,"@layout/main");
        AtomicReference<Throwable> failure=new AtomicReference<>();
        final int[] parses={0};LayoutXmlPlugin observed=(path,input)->{parses[0]++;return parser.parse(path,input);};
        DrawablePlugin observedPlugin=new DrawablePlugin(){public int protocol(){return 1;}public WidgetPlugin widgets(){return plugin.widgets();}public LayoutXmlPlugin xml(){return observed;}public android.graphics.drawable.Drawable vector(String input)throws IOException{return plugin.vector(input);}};
        InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
            Context context=new android.view.ContextThemeWrapper(app,android.R.style.Theme_Material_Light_NoActionBar);
            IdeLayoutDocument model=new IdeLayoutDocument(xml,"/project/res/layout/main.xml");IdeLayoutPreview preview=new IdeLayoutPreview(context,resources,"",observedPlugin,path->{},(path,v)->{},(path,index)->{});
            android.view.View view=preview.render(model);assertEquals(2,parses[0]);assertEquals(2,((android.view.ViewGroup)view).getChildCount());assertEquals("Included original parser",((android.widget.TextView)((android.view.ViewGroup)view).getChildAt(1)).getText().toString());assertEquals(0.5f,((android.view.ViewGroup)view).getChildAt(0).getAlpha(),0f);plugin.widgets().release(view);assertEquals(xml,model.xml());
        }catch(Throwable error){failure.set(error);}});
        if(failure.get()!=null)throw new AssertionError(failure.get());
        Files.write(new File(app.getCacheDir(),"ide-original-xml.json").toPath(),new JSONObject().put("status","passed").put("engine","original AndroidIDE/AAPT XmlProcessor + XmlNode on ART").put("production_preview_parse_calls",parses[0]).put("aliases_and_foreign_namespace",true).put("fresh_document",true).put("invalid_entity_size_depth_node_and_cancel_rejected",true).put("editor_xml_unchanged",true).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2).getBytes(StandardCharsets.UTF_8));
    }
    private static String repeat(String value,int count){StringBuilder text=new StringBuilder();for(int i=0;i<count;i++)text.append(value);return text.toString();}
}
