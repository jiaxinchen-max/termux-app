package com.termux.ui.ide;

import android.graphics.Color;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import com.termux.ide.plugin.api.DrawablePlugin;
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
@Config(sdk=28,qualifiers="mdpi")
public class IdeLayoutDrawablesTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private File project,res,layout;private IdeLayoutPreview preview;
    private static final String NS=" xmlns:android='"+IdeLayoutDocument.ANDROID+"'";
    private static final String VECTOR="<vector"+NS+" android:width='@dimen/icon' android:height='24dp' android:viewportWidth='24' android:viewportHeight='24'><!-- preserved source --><path android:fillColor='?attr/ink' android:pathData='M2,2h20v20H2z'/></vector>";
    @Before public void before()throws Exception{
        project=temporary.newFolder();res=new File(project,"res");layout=new File(res,"layout/main.xml");
        for(String name:Arrays.asList("layout","values","drawable"))assertTrue(new File(res,name).mkdirs());
        file("drawable/icon.xml",VECTOR);file("values/styles.xml","<resources><dimen name='icon'>24dp</dimen><color name='blue'>#2468ac</color><style name='Base'><item name='ink'>@color/blue</item></style><style name='Red'><item name='ink'>#ac3424</item></style></resources>");
    }
    private void file(String name,String text)throws Exception{Files.write(new File(res,name).toPath(),text.getBytes(StandardCharsets.UTF_8));}
    private ViewGroup render(String xml,IdeLayoutResources resources,DrawablePlugin plugin)throws Exception{
        preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),resources,"@style/Base",plugin,p->{},(p,v)->{},(p,i)->{});
        return(ViewGroup)preview.render(new IdeLayoutDocument(xml));
    }
    private static final class Probe implements DrawablePlugin {
        final List<String> normalized=new ArrayList<>();
        public int protocol(){return 1;}
        public Drawable vector(String xml)throws IOException{
            try{normalized.add(xml);String color=IdeLayoutDocument.parse(xml).getElementsByTagName("path").item(0).getAttributes().getNamedItemNS(IdeLayoutDocument.ANDROID,"fillColor").getNodeValue();return new ColorDrawable(Color.parseColor(color));}
            catch(Exception error){throw new IOException(error);}
        }
    }
    @Test public void widgetThemeForImageBackgroundAndMergeUsesFreshInstancesAndLeavesSource()throws Exception{
        file("layout/rows.xml","<merge"+NS+"><ImageView android:src='@drawable/icon' android:layout_width='24dp' android:layout_height='24dp'/></merge>");
        String xml="<LinearLayout"+NS+"><ImageView android:src='@drawable/icon' android:background='@drawable/icon' android:theme='@style/Red' android:scaleType='centerCrop' android:adjustViewBounds='true'/><include layout='@layout/rows' android:theme='@style/Red'/><ImageView android:src='@drawable/icon'/></LinearLayout>";
        IdeLayoutResources snapshot=IdeLayoutResources.read(project,layout);Probe plugin=new Probe();ViewGroup root=render(xml,snapshot,plugin);
        ImageView first=(ImageView)root.getChildAt(0),merged=(ImageView)root.getChildAt(1),last=(ImageView)root.getChildAt(2);
        assertEquals(0xffac3424,((ColorDrawable)first.getDrawable()).getColor());assertEquals(0xffac3424,((ColorDrawable)first.getBackground()).getColor());
        assertEquals(0xffac3424,((ColorDrawable)merged.getDrawable()).getColor());assertEquals(0xff2468ac,((ColorDrawable)last.getDrawable()).getColor());
        assertNotSame(first.getDrawable(),first.getBackground());assertNotSame(first.getDrawable(),merged.getDrawable());assertEquals(ImageView.ScaleType.CENTER_CROP,first.getScaleType());assertTrue(first.getAdjustViewBounds());
        assertEquals(4,plugin.normalized.size());for(String normalized:plugin.normalized){assertFalse(normalized.contains("?attr/ink"));assertFalse(normalized.contains("@dimen/icon"));}
        assertFalse(preview.requiresDrawablePlugin);assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());assertEquals(VECTOR,snapshot.drawables.get("@drawable/icon"));assertEquals(VECTOR,new String(Files.readAllBytes(new File(res,"drawable/icon.xml").toPath()),StandardCharsets.UTF_8));
    }
    @Test public void missingPluginIsRequiredOnlyForReferencedDefaultVectorsAndNullClears()throws Exception{
        IdeLayoutResources snapshot=IdeLayoutResources.read(project,layout);String prefix="<LinearLayout"+NS+">",suffix="</LinearLayout>";
        render(prefix+"<TextView android:text='No drawing'/>"+suffix,snapshot,null);assertFalse(preview.requiresDrawablePlugin);
        render(prefix+"<ImageView android:src='@drawable/icon'/>"+suffix,snapshot,null);assertTrue(preview.requiresDrawablePlugin);
        render(prefix+"<ImageView android:src='@drawable/missing'/>"+suffix,snapshot,null);assertFalse(preview.requiresDrawablePlugin);assertTrue(preview.warnings.toString().contains("missing default"));
        ViewGroup root=render(prefix+"<ImageView android:src='@null' android:background='@null'/><ImageView android:src='@color/blue'/>"+suffix,snapshot,null);
        assertNull(((ImageView)root.getChildAt(0)).getDrawable());assertNull(root.getChildAt(0).getBackground());assertEquals(0xff2468ac,((ColorDrawable)((ImageView)root.getChildAt(1)).getDrawable()).getColor());assertFalse(preview.requiresDrawablePlugin);
    }
    @Test public void shapeDispatchResolvesThemeAndXmlPaddingOverridesDrawableDefaults()throws Exception{
        file("drawable/shape.xml","<shape"+NS+"><solid android:color='?attr/ink'/></shape>");
        List<String> received=new ArrayList<>();
        DrawablePlugin plugin=new DrawablePlugin(){
            public int protocol(){return 1;}
            public Drawable vector(String xml)throws IOException{throw new IOException("shape must use context-aware dispatch");}
            public Drawable drawable(android.content.Context context,String xml){received.add(xml);assertNotNull(context.getResources());return new ColorDrawable(Color.RED){@Override public boolean getPadding(android.graphics.Rect out){out.set(4,5,6,7);return true;}};}
        };
        ViewGroup root=render("<LinearLayout"+NS+" android:background='@drawable/shape' android:paddingLeft='9px'><View android:background='@drawable/shape' android:padding='2px'/></LinearLayout>",IdeLayoutResources.read(project,layout),plugin);
        assertEquals(2,received.size());assertTrue(received.get(0).contains("#2468ac"));assertEquals(9,root.getPaddingLeft());assertEquals(5,root.getPaddingTop());assertEquals(6,root.getPaddingRight());assertEquals(7,root.getPaddingBottom());
        View child=root.getChildAt(0);assertEquals(2,child.getPaddingLeft());assertEquals(2,child.getPaddingTop());assertEquals(2,child.getPaddingRight());assertEquals(2,child.getPaddingBottom());assertFalse(preview.requiresDrawablePlugin);
    }
    @Test public void snapshotIsImmutableBoundedAndRejectsLinksAndMalformedBytes()throws Exception{
        File outside=temporary.newFile();Files.write(outside.toPath(),VECTOR.getBytes(StandardCharsets.UTF_8));
        Files.createSymbolicLink(new File(res,"drawable/link.xml").toPath(),outside.toPath());
        Files.write(new File(res,"drawable/bad.xml").toPath(),new byte[]{(byte)0xc3,0x28});
        Files.write(new File(res,"drawable/large.xml").toPath(),new byte[65537]);
        IdeLayoutResources snapshot=IdeLayoutResources.read(project,layout);assertEquals(Collections.singleton("@drawable/icon"),snapshot.drawables.keySet());
        file("drawable/icon.xml","<shape/>");assertEquals(VECTOR,snapshot.drawables.get("@drawable/icon"));
        try{snapshot.drawables.clear();fail();}catch(UnsupportedOperationException expected){}
        assertTrue(snapshot.warnings.toString().contains("symlink"));assertTrue(snapshot.warnings.toString().contains("file limit"));assertTrue(snapshot.warnings.toString().contains("unreadable XML"));
        for(File f:Objects.requireNonNull(new File(res,"drawable").listFiles()))assertTrue(f.delete());
        assertTrue(new File(res,"drawable").delete());Files.createSymbolicLink(new File(res,"drawable").toPath(),outside.getParentFile().toPath());
        assertTrue(IdeLayoutResources.read(project,layout).drawables.isEmpty());
    }
    @Test public void unsupportedRootAndEntitiesNeverReachPluginAndMissingLayoutDirectoryDoesNotHideDrawables()throws Exception{
        assertTrue(new File(res,"layout").delete());Probe plugin=new Probe();
        file("drawable/shape.xml","<level-list"+NS+"/>");file("drawable/entity.xml","<!DOCTYPE vector [<!ENTITY x SYSTEM 'file:///etc/passwd'>]>"+VECTOR);
        IdeLayoutResources snapshot=IdeLayoutResources.read(project,layout);assertEquals(3,snapshot.drawables.size());
        render("<LinearLayout"+NS+"><ImageView android:src='@drawable/shape'/><ImageView android:src='@drawable/entity'/></LinearLayout>",snapshot,plugin);
        assertEquals(0,plugin.normalized.size());assertFalse(preview.requiresDrawablePlugin);assertEquals(2,preview.warnings.size());
    }
    @Test public void compositeGraphResolvesEveryChildInWidgetThemeWithoutSharingOrChangingSources()throws Exception{
        String selector="<selector"+NS+"><item android:state_pressed='true' android:drawable='@drawable/icon'/><item android:drawable='?attr/ink'/></selector>";
        file("drawable/states.xml",selector);file("drawable/layers.xml","<layer-list"+NS+"><item android:drawable='@drawable/states'/><item android:drawable='@drawable/icon'/></layer-list>");
        IdeLayoutResources resources=IdeLayoutResources.read(project,layout);
        Map<String,String> received=new LinkedHashMap<>();
        DrawablePlugin plugin=new DrawablePlugin(){public int protocol(){return 1;}public Drawable vector(String xml){throw new AssertionError();}
            public Drawable drawable(android.content.Context c,String xml,Map<String,String> graph){assertEquals(3,graph.size());assertEquals(xml,graph.get("@drawable/layers"));received.putAll(graph);try{graph.clear();fail();}catch(UnsupportedOperationException expected){}return new ColorDrawable(Color.RED);}};
        render("<LinearLayout"+NS+"><View android:theme='@style/Red' android:background='@drawable/layers'/></LinearLayout>",resources,plugin);
        assertTrue(received.get("@drawable/states").contains("#ac3424"));assertTrue(received.get("@drawable/icon").contains("#ac3424"));assertFalse(received.get("@drawable/icon").contains("@dimen/icon"));assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());assertEquals(selector,resources.drawables.get("@drawable/states"));
    }
    @Test public void compositeCyclesMissingReferencesAndDeepGraphsFailBeforePlugin()throws Exception{
        file("drawable/a.xml","<inset"+NS+" android:drawable='@drawable/b'/>");file("drawable/b.xml","<inset"+NS+" android:drawable='@drawable/a'/>");
        Probe plugin=new Probe();String xml="<LinearLayout"+NS+"><View android:background='@drawable/a'/></LinearLayout>";
        render(xml,IdeLayoutResources.read(project,layout),plugin);assertTrue(preview.warnings.toString().contains("cyclic"));assertFalse(preview.requiresDrawablePlugin);assertTrue(plugin.normalized.isEmpty());
        file("drawable/b.xml","<inset"+NS+" android:drawable='@drawable/missing'/>");render(xml,IdeLayoutResources.read(project,layout),plugin);assertTrue(preview.warnings.toString().contains("missing default"));
        for(int i=0;i<9;i++)file("drawable/d"+i+".xml","<inset"+NS+" android:drawable='"+(i==8?"#abcdef":"@drawable/d"+(i+1))+"'/>");
        try{IdeLayoutDrawables.bundle(IdeLayoutResources.read(project,layout),"@drawable/d0",null);fail();}catch(IOException expected){assertTrue(expected.getMessage().contains("limits"));}
    }
}
