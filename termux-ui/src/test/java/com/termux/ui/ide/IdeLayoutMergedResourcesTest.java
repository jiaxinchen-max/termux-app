package com.termux.ui.ide;

import android.content.res.Configuration;
import com.termux.ide.plugin.api.ResourcePlugin;
import java.io.IOException;
import java.util.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28,qualifiers="mdpi")
public class IdeLayoutMergedResourcesTest {
    @Test public void mergedFontsKeepNativeOnlyInventoryAndInputBytes()throws Exception{
        JSONObject files=new JSONObject().put("font/body.ttf",new JSONObject().put("base64","AAECAw==")).put("font-v26/display.otf",new JSONObject().put("base64","AAECAw==")).put("font/family.xml","<font-family/>");String before=files.toString();
        IdeLayoutResources merged=IdeLayoutResources.merged(base(),files,land,new Configuration());assertEquals(new TreeSet<>(Arrays.asList("@font/body","@font/display","@font/family")),merged.nativeFonts);assertTrue(merged.nativeImages.isEmpty());assertTrue(merged.drawables.isEmpty());assertEquals(before,files.toString());
        try{merged.nativeFonts.add("@font/other");fail();}catch(UnsupportedOperationException expected){}
    }
    private final ResourcePlugin land=(configuration,qualifiers)->{List<String> names=Arrays.asList(qualifiers);List<Integer> indexes=new ArrayList<>();for(String q:new String[]{"land",""})if(names.contains(q))indexes.add(names.indexOf(q));int[] order=new int[indexes.size()];for(int i=0;i<order.length;i++)order[i]=indexes.get(i);return new ResourcePlugin.Selection(order,new int[0]);};
    private IdeLayoutResources base(){return new IdeLayoutResources(Collections.emptyMap(),Collections.emptyMap(),"@layout/main");}
    @Test public void imageInventoryKeepsIdentifiersWithoutPretendingToRenderBinary()throws Exception{
        JSONObject files=new JSONObject().put("drawable-mdpi/tile.9.png",new JSONObject().put("base64","AAECAw==")).put("mipmap-hdpi/icon.webp",new JSONObject().put("base64","AAECAw==")).put("mipmap/launcher.xml","<adaptive-icon/>");String before=files.toString();IdeLayoutResources merged=IdeLayoutResources.merged(base(),files,land,new Configuration());assertEquals(new TreeSet<>(Arrays.asList("@drawable/tile","@mipmap/icon","@mipmap/launcher")),merged.nativeImages);assertTrue(merged.drawables.isEmpty());assertEquals(before,files.toString());
        try{IdeLayoutResources.merged(base(),new JSONObject().put("font/data.png",new JSONObject().put("base64","AA==")),land,new Configuration());fail();}catch(IOException expected){}
    }
    @Test public void colorChoicesUseTheSelectedConfigurationAndExcludeOtherValueTypes()throws Exception{
        JSONObject files=new JSONObject()
            .put("values/merged.xml","<resources><color name='solid'>#abcdef</color><string name='label'>Title</string></resources>")
            .put("color/palette.xml","<selector/>")
            .put("color-land/detail.xml","<selector/>")
            .put("color-night/night_only.xml","<selector/>")
            .put("drawable/icon.xml","<shape/>");
        IdeLayoutResources selected=IdeLayoutResources.merged(base(),files,land,new Configuration());
        assertEquals(Arrays.asList("@color/detail","@color/palette","@color/solid","@null"),selected.colorChoices(false));
        assertEquals(Arrays.asList("@drawable/icon","@color/detail","@color/palette","@color/solid","@null"),selected.colorChoices(true));
        assertFalse(selected.values.containsKey("@color/palette"));
    }
    @Test public void originalMergedVirtualFilesReuseQualifiedStyleAndIncludeResolution()throws Exception{
        JSONObject files=new JSONObject().put("values/merged.xml","<resources><string name='title'>debug</string><style name='Card'><item name='android:textColor'>#0000ff</item></style></resources>")
            .put("values-land/merged.xml","<resources><string name='title'>land</string><style name='Card'><item name='android:textColor'>#00ff00</item></style></resources>")
            .put("layout/part.xml","<TextView/>").put("layout-land/part.xml","<Button/>").put("layout/main.xml","<FrameLayout/>")
            .put("drawable/panel.xml","<shape/>").put("drawable-land/panel.xml","<selector/>")
            .put("color/title.xml","<selector/>").put("color-land/title.xml","<selector/>");
        String before=files.toString();Configuration requested=new Configuration();requested.orientation=Configuration.ORIENTATION_LANDSCAPE;IdeLayoutResources merged=IdeLayoutResources.merged(base(),files,land,requested);requested.orientation=Configuration.ORIENTATION_PORTRAIT;
        assertEquals("land",merged.values.get("@string/title"));assertEquals("<Button/>",merged.layouts.get("@layout/part"));assertEquals("<selector/>",merged.drawables.get("@drawable/panel"));assertFalse(merged.values.containsKey("@color/title"));assertFalse(merged.layouts.containsKey("@layout/main"));assertEquals(Configuration.ORIENTATION_LANDSCAPE,merged.configuration().orientation);assertFalse(merged.requiresResourcePlugin);assertTrue(merged.warnings.toString(),merged.warnings.isEmpty());Map<String,String> style=new IdeLayoutStyles.Resolver(merged.styles,v->fail(v)).items("@style/Card");assertEquals("#00ff00",style.get("android:textColor"));assertFalse(style.containsKey("android:textSize"));assertEquals(before,files.toString());
    }
    @Test public void rejectsEscapingNonTextOversizedAndInvalidEngineOutput()throws Exception{
        for(JSONObject files:Arrays.asList(new JSONObject().put("../outside.xml","<resources/>"),new JSONObject().put("values/a.xml",123),new JSONObject().put("layout/Upper.xml","<View/>"),new JSONObject().put("values/a.xml",String.join("",Collections.nCopies(65537,"x"))))){try{IdeLayoutResources.merged(base(),files,land,new Configuration());fail();}catch(IOException expected){}}
        try{IdeLayoutResources.merged(base(),new JSONObject().put("values/a.xml","<resources/>"),(c,q)->new ResourcePlugin.Selection(new int[]{999},new int[0]),new Configuration());fail();}catch(IOException expected){}
    }
    @Test public void ownershipUsesOnlySelectedParentLayoutConfiguration() throws Exception {
        JSONObject files = new JSONObject()
            .put("layout/activity.xml", "<FrameLayout><include layout='@layout/main'/></FrameLayout>")
            .put("layout-land/activity.xml", "<FrameLayout><include layout='@layout/other'/></FrameLayout>");
        ResourcePlugin select = (configuration, qualifiers) -> {
            if (configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) return land.order(configuration, qualifiers);
            int unqualified = Arrays.asList(qualifiers).indexOf("");
            return new ResourcePlugin.Selection(unqualified < 0 ? new int[0] : new int[]{unqualified}, new int[0]);
        };
        Configuration requested = new Configuration();
        requested.orientation = Configuration.ORIENTATION_PORTRAIT;
        IdeLayoutResources portrait = IdeLayoutResources.merged(base(), files, select, requested, "app.code");
        requested.orientation = Configuration.ORIENTATION_LANDSCAPE;
        IdeLayoutResources landscape = IdeLayoutResources.merged(base(), files, select, requested, "app.code");
        assertTrue(new IdeLayoutOwnership(portrait, "app.code").layouts.contains("@app.code:layout/activity"));
        assertFalse(new IdeLayoutOwnership(landscape, "app.code").layouts.contains("@app.code:layout/activity"));
    }
    @Test public void refusesPartialOversizedSnapshotsWithoutChangingPreviousPreview()throws Exception{
        IdeLayoutResources previous=base();JSONObject files=new JSONObject();for(int i=0;i<33;i++)files.put("layout/part_"+i+".xml","<View/>");try{IdeLayoutResources.merged(previous,files,land,new Configuration());fail();}catch(IOException expected){}assertTrue(previous.layouts.isEmpty());assertTrue(previous.values.isEmpty());
    }
}
