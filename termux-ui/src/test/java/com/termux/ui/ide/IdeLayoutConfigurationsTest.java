package com.termux.ui.ide;

import android.content.res.Configuration;
import com.termux.ide.plugin.api.ResourcePlugin;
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

@RunWith(RobolectricTestRunner.class) @Config(sdk=28,qualifiers="mdpi")
public class IdeLayoutConfigurationsTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private File project,res,layout;
    @Before public void setup()throws Exception{project=temporary.newFolder();res=new File(project,"res");layout=new File(res,"layout/main.xml");file("layout/main.xml","<FrameLayout/>");}
    private void file(String name,String text)throws Exception{File target=new File(res,name);assertTrue(target.getParentFile().isDirectory()||target.getParentFile().mkdirs());Files.write(target.toPath(),text.getBytes(StandardCharsets.UTF_8));}
    private final ResourcePlugin land=(config,qualifiers)->{List<String> names=Arrays.asList(qualifiers);List<Integer> order=new ArrayList<>();for(String q:new String[]{"land",""})if(names.contains(q))order.add(names.indexOf(q));int[] result=new int[order.size()];for(int i=0;i<result.length;i++)result[i]=order.get(i);return new ResourcePlugin.Selection(result,new int[0]);};
    @Test public void selectedDirectoriesOverlayScalarsStylesAndPerNameXmlWithoutFlatteningSource()throws Exception{
        String base="<resources><string name='title'>base</string><style name='Card'><item name='android:textColor'>#ff0000</item><item name='android:textSize'>40sp</item></style></resources>",override="<resources><string name='title'>land</string><style name='Card'><item name='android:textColor'>#0000ff</item></style></resources>";
        file("values/base.xml",base);file("values-land/override.xml",override);file("layout/part.xml","<TextView/>");file("layout-land/part.xml","<Button/>");file("drawable/panel.xml","<shape/>");file("drawable-land/panel.xml","<selector/>");
        IdeLayoutResources selected=IdeLayoutResources.read(project,layout,land,new Configuration());assertEquals("land",selected.values.get("@string/title"));assertEquals("<Button/>",selected.layouts.get("@layout/part"));assertEquals("<selector/>",selected.drawables.get("@drawable/panel"));assertFalse(selected.requiresResourcePlugin);assertTrue(selected.warnings.toString(),selected.warnings.isEmpty());Map<String,String> items=new IdeLayoutStyles.Resolver(selected.styles,v->fail(v)).items("@style/Card");assertEquals("#0000ff",items.get("android:textColor"));assertFalse(items.containsKey("android:textSize"));assertEquals(base,new String(Files.readAllBytes(new File(res,"values/base.xml").toPath()),StandardCharsets.UTF_8));assertEquals(override,new String(Files.readAllBytes(new File(res,"values-land/override.xml").toPath()),StandardCharsets.UTF_8));
    }
    @Test public void offlineSnapshotOffersPluginAndRetainsDuplicateRejectionWithinAConfiguration()throws Exception{
        file("values/base.xml","<resources><string name='title'>base</string></resources>");file("values-land/a.xml","<resources><style name='Bad'><item name='android:textColor'>#f00</item></style></resources>");file("values-land/b.xml","<resources><style name='Bad'><item name='android:textColor'>#00f</item></style></resources>");
        IdeLayoutResources offline=IdeLayoutResources.read(project,layout);assertTrue(offline.requiresResourcePlugin);assertEquals("base",offline.values.get("@string/title"));IdeLayoutPreview preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),offline,p->{},(p,v)->{},(p,i)->{});preview.render(new IdeLayoutDocument("<FrameLayout/>"));assertTrue(preview.requiresDrawablePlugin);
        IdeLayoutResources selected=IdeLayoutResources.read(project,layout,land,new Configuration());assertFalse(selected.styles.names.contains("@style/Bad"));assertTrue(selected.warnings.toString(),selected.warnings.toString().contains("duplicate"));
    }
    @Test public void rejectsBrokenPluginIndicesAndSkipsLinkedQualifiedDirectories()throws Exception{
        file("values/base.xml","<resources/>");try{IdeLayoutResources.read(project,layout,(c,q)->new ResourcePlugin.Selection(new int[]{999},new int[0]),new Configuration());fail();}catch(IOException expected){}
        File outside=temporary.newFolder();Files.write(new File(outside,"private.xml").toPath(),"<resources><string name='secret'>outside</string></resources>".getBytes(StandardCharsets.UTF_8));Files.createSymbolicLink(new File(res,"values-land").toPath(),outside.toPath());IdeLayoutResources selected=IdeLayoutResources.read(project,layout,land,new Configuration());assertFalse(selected.values.containsKey("@string/secret"));assertTrue(selected.warnings.toString(),selected.warnings.toString().contains("symlink"));
    }
    @Test public void profileMatchesExistingFixedLightPhoneCanvas(){Configuration cfg=IdeLayoutConfigurations.profile(RuntimeEnvironment.getApplication());assertEquals(360,cfg.screenWidthDp);assertEquals(640,cfg.screenHeightDp);assertEquals(360,cfg.smallestScreenWidthDp);assertEquals(Configuration.ORIENTATION_PORTRAIT,cfg.orientation);assertEquals(Configuration.UI_MODE_NIGHT_NO,cfg.uiMode&Configuration.UI_MODE_NIGHT_MASK);}
    @Test public void nightAndDirectionAreIndependentOfTheEditorAndOfEachOther() {
        Configuration ide = new Configuration(RuntimeEnvironment.getApplication().getResources().getConfiguration());
        ide.uiMode = Configuration.UI_MODE_TYPE_NORMAL | Configuration.UI_MODE_NIGHT_YES;
        ide.setLayoutDirection(Locale.ENGLISH);
        android.content.Context context = RuntimeEnvironment.getApplication().createConfigurationContext(ide);
        Configuration darkRtl = IdeLayoutConfigurations.profile(context,
            IdeLayoutConfigurations.Appearance.DARK, IdeLayoutConfigurations.Direction.RTL);
        Configuration lightLocale = IdeLayoutConfigurations.profile(context,
            IdeLayoutConfigurations.Appearance.LIGHT, IdeLayoutConfigurations.Direction.LOCALE);
        Configuration followIde = IdeLayoutConfigurations.profile(context,
            IdeLayoutConfigurations.Appearance.IDE, IdeLayoutConfigurations.Direction.LTR);
        assertEquals(Configuration.UI_MODE_NIGHT_YES, darkRtl.uiMode & Configuration.UI_MODE_NIGHT_MASK);
        assertEquals(android.view.View.LAYOUT_DIRECTION_RTL, darkRtl.getLayoutDirection());
        assertEquals(Configuration.UI_MODE_NIGHT_NO, lightLocale.uiMode & Configuration.UI_MODE_NIGHT_MASK);
        assertEquals(android.view.View.LAYOUT_DIRECTION_LTR, lightLocale.getLayoutDirection());
        assertEquals(Configuration.UI_MODE_NIGHT_YES, followIde.uiMode & Configuration.UI_MODE_NIGHT_MASK);
        assertEquals(android.view.View.LAYOUT_DIRECTION_LTR, followIde.getLayoutDirection());
        assertEquals(ide.getLocales(), darkRtl.getLocales());
    }

}
