package com.termux.ui.ide;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.TreeSet;
import org.json.*;
import org.junit.*;
import static org.junit.Assert.*;

public class IdeLayoutSourceSetsTest {
    @Test public void legacyModelWithGeneratedFoldersRequiresResyncRatherThanPartialPreview()throws Exception{
        File project=temp.newFolder(),main=new File(project,"app/src/main/res"),generated=new File(project,"app/build/generated/res/values");File layout=file(main,"layout/main.xml","<View/>");
        JSONObject model=model(project,new JSONArray().put(provider(main)));
        model.getJSONArray("modules").getJSONObject(0).put("artifact",new JSONObject().put("mainArtifact",new JSONObject().put("generatedResourceFolders",new JSONArray().put(generated.getPath()))));
        try{IdeLayoutSourceSets.fromModel(project,layout,model);fail("Legacy cache silently dropped generated resources");}catch(IdeProjectModelStore.StaleModelException expected){}
        model.getJSONArray("modules").getJSONObject(0).getJSONArray("selectedSourceSets").put(provider(generated).put("ideGeneratedResources",true));
        assertNotNull(IdeLayoutSourceSets.fromModel(project,layout,model));
    }
    @Test public void generatedGroupKeepsEqualRootsBeforeDedicatedVariant()throws Exception{
        File project=temp.newFolder(),main=new File(project,"app/src/main/res"),generated=new File(project,"app/build/generated/res/values"),extra=new File(project,"app/build/generated/res/extra"),variant=new File(project,"app/src/freeDebug/res");
        File layout=file(main,"layout/main.xml","<TextView/>");file(generated,"values/generated.xml","<resources><string name='generated'>generated</string></resources>");file(extra,"values/extra.xml","<resources/>");file(variant,"values/variant.xml","<resources/>");
        JSONObject generatedProvider=provider(generated,extra).put("name","__ide_generated_resources").put("ideGeneratedResources",true);
        JSONObject model=model(project,new JSONArray().put(provider(main)).put(generatedProvider).put(provider(variant)));
        IdeLayoutSourceSets sets=IdeLayoutSourceSets.fromModel(project,layout,model);assertTrue(sets.needed);JSONArray groups=sets.snapshot();assertEquals(3,groups.length());
        assertEquals(2,groups.getJSONObject(1).getJSONArray("roots").length());assertTrue(groups.getJSONObject(1).getJSONArray("roots").getJSONObject(0).has("values/generated.xml"));
        assertTrue(groups.getJSONObject(2).getJSONArray("roots").getJSONObject(0).has("values/variant.xml"));
    }
    @Test public void generatedPathsStayDormantUntilOutputsExistWithoutStartingBuild()throws Exception{
        File project=temp.newFolder(),main=new File(project,"app/src/main/res"),generated=new File(project,"app/build/generated/res/values");File layout=file(main,"layout/main.xml","<View/>");
        JSONObject model=model(project,new JSONArray().put(provider(main)).put(provider(generated).put("ideGeneratedResources",true)));
        assertFalse(IdeLayoutSourceSets.fromModel(project,layout,model).needed);assertFalse(generated.exists());
        file(generated,"values/generated.xml","<resources/>");IdeLayoutSourceSets sets=IdeLayoutSourceSets.fromModel(project,layout,model);assertTrue(sets.needed);
        assertTrue(sets.snapshot().getJSONObject(1).getJSONArray("roots").getJSONObject(0).has("values/generated.xml"));
    }
    @Test public void localFontSnapshotsRetainBinaryXmlAndNativeInventory()throws Exception{
        File project=temp.newFolder(),res=new File(project,"app/src/main/res"),layout=file(res,"layout/main.xml","<TextView/>");
        File font=file(res,"font/body.ttf","");byte[] raw={0,1,0,0,(byte)255};Files.write(font.toPath(),raw);file(res,"font-v26/family.xml","<font-family/>");
        JSONObject snapshot=IdeLayoutSourceSets.singleRootSnapshot(project,layout);assertArrayEquals(raw,java.util.Base64.getDecoder().decode(snapshot.getJSONObject("font/body.ttf").getString("base64")));
        assertEquals("<font-family/>",snapshot.getString("font-v26/family.xml"));assertFalse(IdeLayoutSourceSets.fontPath("font/body.ttc"));assertFalse(IdeLayoutSourceSets.fontPath("font/../body.ttf"));assertTrue(IdeLayoutSourceSets.fontPath("font-v26/display.otf"));
        IdeLayoutResources resources=IdeLayoutResources.read(project,layout);assertEquals(new TreeSet<>(Arrays.asList("@font/body","@font/family")),resources.nativeFonts);assertTrue(resources.nativeImages.isEmpty());
    }
    @Rule public org.junit.rules.TemporaryFolder temp=new org.junit.rules.TemporaryFolder();
    @Test public void linkedIdArtifactCanAppearAfterSyncAndCannotFollowReplacedSymlinks() throws Exception {
        File project = temp.newFolder().getCanonicalFile();
        File root = new File(project, "app/src/main/res");
        File layout = file(root, "layout/main.xml", "<View/>");
        File output = new File(project, "app/build/debug/stableIds.txt");
        JSONObject artifact = new JSONObject().put("variant", "debug").put("applicationId", "app.installed")
            .put("path", output.getPath());
        JSONObject model = model(project, new JSONArray().put(provider(root)));
        JSONObject layer = new JSONObject().put("roots", new JSONArray().put(root.getPath())).put("dependency", false);
        JSONObject inputs = new JSONObject().put("status", "ok").put("agp", "8.6.1").put("variant", "debug")
            .put("linkedResourceIds", artifact).put("layers", new JSONArray().put(layer));
        model.getJSONArray("modules").getJSONObject(0).put("gradleResourceInputs", inputs);
        IdeLinkedResourceIds ids = IdeLayoutSourceSets.fromModel(project, layout, model).linkedIds;
        assertEquals("", ids.snapshot());
        String contents = "app.installed:layout/main = 0x7f010001\n";
        file(project, "app/build/debug/stableIds.txt", contents);
        assertEquals(contents, ids.snapshot());
        assertThrows(IOException.class, () -> ids.assertUnchanged(""));
        ids.assertUnchanged(contents);
        artifact.put("variant", "release");
        assertThrows(IOException.class, () -> IdeLayoutSourceSets.fromModel(project, layout, model));
        artifact.put("variant", "debug");
        Files.delete(output.toPath());
        Files.createSymbolicLink(output.toPath(), temp.newFile().toPath());
        assertThrows(IOException.class, ids::snapshot);
        assertThrows(IOException.class, () -> IdeLayoutSourceSets.fromModel(project, layout, model));
    }
    @Test public void binarySnapshotsKeepNonUtf8BytesAndEqualPriorityRootGroups()throws Exception{
        File project=temp.newFolder(),main=new File(project,"main/res"),shared=new File(project,"shared/res"),layout=file(main,"layout/main.xml","<View/>");byte[] image={(byte)137,(byte)255,0,1};File png=new File(main,"drawable-mdpi/tile.9.png");assertTrue(png.getParentFile().mkdirs());Files.write(png.toPath(),image);file(shared,"values/a.xml","<resources/>");
        JSONObject single=IdeLayoutSourceSets.singleRootSnapshot(project,layout);assertArrayEquals(image,java.util.Base64.getDecoder().decode(single.getJSONObject("drawable-mdpi/tile.9.png").getString("base64")));
        IdeLayoutSourceSets selected=IdeLayoutSourceSets.fromModel(project,layout,model(project,new JSONArray().put(provider(main,shared))));JSONArray roots=selected.snapshot().getJSONObject(0).getJSONArray("roots");assertEquals(2,roots.length());assertArrayEquals(image,java.util.Base64.getDecoder().decode(roots.getJSONObject(0).getJSONObject("drawable-mdpi/tile.9.png").getString("base64")));assertFalse(roots.getJSONObject(1).has("drawable-mdpi/tile.9.png"));assertArrayEquals(image,Files.readAllBytes(png.toPath()));
    }
    @Test public void binarySnapshotRejectsOversizedAndSymlinkedImages()throws Exception{
        File project=temp.newFolder(),res=new File(project,"res"),layout=file(res,"layout/main.xml","<View/>"),png=new File(res,"drawable/tile.png");assertTrue(png.getParentFile().mkdirs());Files.write(png.toPath(),new byte[1048577]);try{IdeLayoutSourceSets.singleRootSnapshot(project,layout);fail();}catch(IOException expected){}
        Files.delete(png.toPath());File secret=temp.newFile();Files.write(secret.toPath(),new byte[]{1,2,3});Files.createSymbolicLink(png.toPath(),secret.toPath());try{IdeLayoutSourceSets.singleRootSnapshot(project,layout);fail();}catch(IOException expected){}
    }
    @Test public void archiveAndSelectedSourceSetSnapshotsIncludeStateColors()throws Exception{
        File project=temp.newFolder(),res=new File(project,"app/src/main/res"),layout=file(res,"layout/main.xml","<TextView/>");file(res,"color/title.xml","<selector/>");
        JSONObject archive=IdeLayoutSourceSets.singleRootSnapshot(project,layout);assertEquals("<selector/>",archive.getString("color/title.xml"));
        IdeLayoutSourceSets selected=IdeLayoutSourceSets.fromModel(project,layout,model(project,new JSONArray().put(provider(res))));assertTrue(selected.snapshot().getJSONObject(0).getJSONArray("roots").getJSONObject(0).has("color/title.xml"));
    }
    @Test public void archiveSnapshotRejectsRootSymlinkAndExternalLayout()throws Exception{
        File project=temp.newFolder(),outside=temp.newFolder(),res=new File(outside,"res"),layout=file(res,"layout/main.xml","<TextView/>");
        try{IdeLayoutSourceSets.singleRootSnapshot(project,layout);fail();}catch(IOException expected){}
        File link=new File(project,"linked");Files.createSymbolicLink(link.toPath(),res.toPath());try{IdeLayoutSourceSets.singleRootSnapshot(project,new File(link,"layout/main.xml"));fail();}catch(IOException expected){}
    }
    private File file(File root,String name,String text)throws Exception{File file=new File(root,name);assertTrue(file.getParentFile().isDirectory()||file.getParentFile().mkdirs());Files.write(file.toPath(),text.getBytes(StandardCharsets.UTF_8));return file;}
    private JSONObject model(File project,JSONArray providers)throws Exception{return new JSONObject().put("configurationFingerprint","fixed").put("syncedAt",4).put("modules",new JSONArray().put(new JSONObject().put("type","Android").put("variant","debug").put("metadata",new JSONObject().put("projectPath",":app").put("projectDir",project.getPath())).put("selectedSourceSets",providers)));}
    private JSONObject provider(File... dirs)throws Exception{JSONArray roots=new JSONArray();for(File dir:dirs)roots.put(dir.getPath());return new JSONObject().put("resDirectories",roots);}
    @Test public void preservesModelOverlayOrderAndEqualPriorityRootGrouping()throws Exception{
        File project=temp.newFolder(),main=new File(project,"main/res"),extra=new File(project,"extra/res"),debug=new File(project,"debug/res");File layout=file(main,"layout/main.xml","<TextView/>");file(extra,"values/one.xml","<resources/>");file(debug,"layout/main.xml","<Button/>");
        IdeLayoutSourceSets selected=IdeLayoutSourceSets.fromModel(project,layout,model(project,new JSONArray().put(provider(main,extra)).put(provider(debug))));assertTrue(selected.needed);JSONArray snapshots=selected.snapshot();assertEquals(2,snapshots.length());assertEquals(2,snapshots.getJSONObject(0).getJSONArray("roots").length());assertEquals("<TextView/>",snapshots.getJSONObject(0).getJSONArray("roots").getJSONObject(0).getString("layout/main.xml"));assertEquals("<Button/>",snapshots.getJSONObject(1).getJSONArray("roots").getJSONObject(0).getString("layout/main.xml"));assertEquals("<TextView/>",new String(Files.readAllBytes(layout.toPath()),StandardCharsets.UTF_8));
    }
    @Test public void rejectsExternalRootsAndResourceSymlinks()throws Exception{
        File project=temp.newFolder(),main=new File(project,"main/res"),outside=temp.newFolder();File layout=file(main,"layout/main.xml","<TextView/>");
        try{IdeLayoutSourceSets.fromModel(project,layout,model(project,new JSONArray().put(provider(outside))));fail();}catch(IOException expected){}
        File values=new File(main,"values");assertTrue(values.mkdir());File secret=file(outside,"secret.xml","<resources/>");Files.createSymbolicLink(new File(values,"linked.xml").toPath(),secret.toPath());IdeLayoutSourceSets selected=IdeLayoutSourceSets.fromModel(project,layout,model(project,new JSONArray().put(provider(main))));try{selected.snapshot();fail();}catch(IOException expected){}
    }
    @Test public void oneSelectedRootNeedsNoEngineButExplicitOtherRootDoes()throws Exception{
        File project=temp.newFolder(),main=new File(project,"main/res"),release=new File(project,"release/res"),missing=new File(project,"debug/res");File layout=file(main,"layout/main.xml","<TextView/>"),other=file(release,"layout/main.xml","<Button/>");JSONObject model=model(project,new JSONArray().put(provider(main)).put(provider(missing)));assertFalse(IdeLayoutSourceSets.fromModel(project,layout,model).needed);assertTrue(IdeLayoutSourceSets.fromModel(project,other,model).needed);
    }
}
