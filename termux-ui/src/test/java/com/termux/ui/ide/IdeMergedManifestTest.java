package com.termux.ui.ide;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,manifest=Config.NONE)
public class IdeMergedManifestTest {
    @Rule public org.junit.rules.TemporaryFolder temp=new org.junit.rules.TemporaryFolder();
    private File file(File root,String path,String text)throws Exception{File f=new File(root,path);f.getParentFile().mkdirs();Files.write(f.toPath(),text.getBytes(StandardCharsets.UTF_8));return f;}
    private JSONObject model(File project,File manifest)throws Exception{
        return new JSONObject().put("modules",new JSONArray().put(new JSONObject().put("type","Android").put("variant","freeDebug")
            .put("metadata",new JSONObject().put("projectPath",":app").put("projectDir",project.getPath()))
            .put("selectedSourceSets",new JSONArray().put(new JSONObject()))
            .put("gradleResourceInputs",new JSONObject().put("status","ok").put("agp","8.6.1").put("variant","freeDebug")
                .put("manifestInput",new JSONObject().put("status","ok").put("engine","AGP SingleArtifact.MERGED_MANIFEST").put("variant","freeDebug").put("path",manifest.getPath())))));
    }
    @Test public void selectedArtifactSuppliesResolvedApplicationAndActivityThemes()throws Exception{
        File project=temp.newFolder(),layout=file(project,"app/src/main/res/layout/main.xml","<View/>"),manifest=file(project,"app/build/merged/AndroidManifest.xml","<manifest xmlns:android='http://schemas.android.com/apk/res/android' package='test.merged'><application android:theme='@style/Variant'><activity android:name='.Main' android:theme='@style/Dependency'/><activity android:name='.Other'/></application></manifest>");
        file(project,"app/src/main/AndroidManifest.xml","<manifest xmlns:android='http://schemas.android.com/apk/res/android'><application android:theme='@style/MainMustLose'/></manifest>");
        IdeLayoutManifest result=IdeMergedManifest.fromModel(project,layout,model(project,manifest));assertEquals(result.warnings.toString(),"@style/Variant",result.applicationTheme);assertEquals("@style/Dependency",result.activityThemes.get("test.merged.Main"));assertEquals("@style/Variant",result.activityThemes.get("test.merged.Other"));assertTrue(result.warnings.toString(),result.warnings.isEmpty());assertEquals("AGP :app · freeDebug",result.source);
    }
    @Test public void missingOutputDoesNotFallBackToWrongMainThemeOrStartBuild()throws Exception{
        File project=temp.newFolder(),layout=file(project,"app/res/layout/main.xml","<View/>"),missing=new File(project,"build/merged/AndroidManifest.xml");
        IdeLayoutManifest result=IdeMergedManifest.fromModel(project,layout,model(project,missing));assertEquals("",result.applicationTheme);assertTrue(result.activityThemes.isEmpty());assertTrue(result.warnings.toString(),result.warnings.get(0).contains("Build the selected variant"));assertFalse(missing.exists());
    }
    @Test public void agp852MergedThemeUsesTheSelectedArtifactAndStillRejectsUnverifiedVersions()throws Exception{
        File project=temp.newFolder(),layout=file(project,"app/res/layout/main.xml","<View/>"),manifest=file(project,"app/build/AndroidManifest.xml","<manifest xmlns:android='http://schemas.android.com/apk/res/android'><application android:theme='@style/Profile852'/></manifest>");
        JSONObject model=model(project,manifest),inputs=model.getJSONArray("modules").getJSONObject(0).getJSONObject("gradleResourceInputs");inputs.put("agp","8.5.2");
        assertEquals("@style/Profile852",IdeMergedManifest.fromModel(project,layout,model).applicationTheme);
        inputs.put("agp","8.5.3");assertFalse(IdeMergedManifest.fromModel(project,layout,model).warnings.isEmpty());
    }
    @Test public void oldModelsWithoutMergedArtifactKeepTheirExistingSourceManifestPath()throws Exception{
        File project=temp.newFolder(),layout=file(project,"app/res/layout/main.xml","<View/>");JSONObject model=model(project,new File(project,"unused"));model.getJSONArray("modules").getJSONObject(0).getJSONObject("gradleResourceInputs").remove("manifestInput");assertNull(IdeMergedManifest.fromModel(project,layout,model));
    }
    @Test public void mismatchedVariantsAndForeignOrLinkedFilesCannotSupplyThemes()throws Exception{
        File project=temp.newFolder(),layout=file(project,"app/res/layout/main.xml","<View/>"),outside=file(temp.newFolder(),"AndroidManifest.xml","<manifest><application/></manifest>");
        JSONObject model=model(project,outside);assertFalse(IdeMergedManifest.fromModel(project,layout,model).warnings.isEmpty());
        File link=new File(project,"linked.xml");Files.createSymbolicLink(link.toPath(),outside.toPath());assertFalse(IdeMergedManifest.fromModel(project,layout,model(project,link)).warnings.isEmpty());
        model.getJSONArray("modules").getJSONObject(0).getJSONObject("gradleResourceInputs").getJSONObject("manifestInput").put("variant","paidRelease");assertTrue(IdeMergedManifest.fromModel(project,layout,model).activityThemes.isEmpty());
    }
    @Test public void replacingManifestPreservesResourceSelectionAndDropsPreviousWarnings()throws Exception{
        File project=temp.newFolder(),layout=file(project,"app/res/layout/main.xml","<View/>"),manifest=file(project,"app/build/AndroidManifest.xml","<manifest><application/></manifest>");
        IdeLayoutResources base=IdeLayoutResources.read(project,layout);IdeLayoutManifest selected=IdeMergedManifest.fromModel(project,layout,model(project,manifest));IdeLayoutResources next=base.withManifest(selected);assertSame(selected,next.manifest);assertEquals(base.values,next.values);assertEquals(base.layouts,next.layouts);assertEquals(base.currentLayout,next.currentLayout);
    }
}
