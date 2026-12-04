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
public class IdeResourceOwnershipTest {
 @Rule public org.junit.rules.TemporaryFolder temp=new org.junit.rules.TemporaryFolder();
 private File file(File root,String path,String text)throws Exception{File f=new File(root,path);f.getParentFile().mkdirs();Files.write(f.toPath(),text.getBytes(StandardCharsets.UTF_8));return f;}
 private JSONObject module(File root,String path,String variant,File... resources)throws Exception{JSONArray dirs=new JSONArray();for(File res:resources)dirs.put(res.getPath());return new JSONObject().put("type","Android").put("variant",variant).put("metadata",new JSONObject().put("projectPath",path).put("projectDir",root.getPath())).put("selectedSourceSets",new JSONArray().put(new JSONObject().put("name","main").put("resDirectories",dirs)));}
 private JSONObject model(JSONObject... modules)throws Exception{JSONArray list=new JSONArray();for(JSONObject m:modules)list.put(m);return new JSONObject().put("configurationFingerprint","fixed").put("syncedAt",4).put("modules",list);}
 @Test public void declaredSharedRootSuppliesSameLibraryVariantResourcesAndMergedManifest()throws Exception{
  File project=temp.newFolder(),app=new File(project,"app"),library=new File(project,"library"),shared=new File(app,"shared/res"),own=new File(library,"src/main/res");File layout=file(shared,"layout/main.xml","<TextView/>"),manifest=file(library,"build/merged.xml","<manifest xmlns:android='http://schemas.android.com/apk/res/android'><application android:theme='@style/LibraryTheme'/></manifest>");file(own,"values/values.xml","<resources><string name='library'>yes</string></resources>");
  JSONObject dependency=module(library,":library","release",shared,own);JSONArray roots=new JSONArray().put(shared.getPath()).put(own.getPath());dependency.put("gradleResourceInputs",new JSONObject().put("status","ok").put("agp","8.6.1").put("variant","release").put("layers",new JSONArray().put(new JSONObject().put("dependency",false).put("roots",roots))).put("manifestInput",new JSONObject().put("status","ok").put("engine","AGP SingleArtifact.MERGED_MANIFEST").put("variant","release").put("path",manifest.getPath())));
  JSONObject input=model(module(app,":app","debug",new File(app,"src/main/res")),dependency);IdeModuleContexts contexts=new IdeModuleContexts(input);assertEquals(":app",contexts.forFile(layout).path);assertEquals(":library",contexts.forResourceFile(layout).path);IdeLayoutSourceSets selected=IdeLayoutSourceSets.fromModel(project,layout,input);assertEquals("release",selected.variant);assertTrue(selected.needed);assertEquals(2,selected.snapshot().getJSONObject(0).getJSONArray("roots").length());IdeLayoutManifest merged=IdeMergedManifest.fromModel(project,layout,input);assertEquals("@style/LibraryTheme",merged.applicationTheme);assertEquals("AGP :library · release",merged.source);
 }
 @Test public void transitiveDependencyRootsDoNotClaimLayoutAndGeneratedRootsRemainOwned()throws Exception{
  File project=temp.newFolder(),app=new File(project,"app"),library=new File(project,"library"),res=new File(project,"shared/res"),generated=new File(app,"build/generated/res");File layout=file(res,"layout/main.xml","<View/>"),generatedLayout=file(generated,"layout/other.xml","<View/>");JSONObject application=module(app,":app","debug",new File(app,"src/main/res"));application.put("libraries",new JSONObject().put("lib",new JSONObject().put("type","PROJECT").put("projectInfo",new JSONObject().put("projectPath",":library"))));application.put("artifact",new JSONObject().put("mainArtifact",new JSONObject().put("generatedResourceFolders",new JSONArray().put(generated.getPath()))));IdeModuleContexts contexts=new IdeModuleContexts(model(application,module(library,":library","debug",res)));assertTrue(contexts.modules.get(0).resources.contains(res.getCanonicalFile()));assertEquals(":library",contexts.forResourceFile(layout).path);assertEquals(":app",contexts.forResourceFile(generatedLayout).path);
 }
 @Test public void deepestDeclaredRootWinsAndEqualSharedClaimsAreExplicitlyRejected()throws Exception{
  File project=temp.newFolder(),broad=new File(project,"shared"),specific=new File(broad,"res");File layout=file(specific,"layout/main.xml","<View/>");JSONObject outer=module(new File(project,"outer"),":outer","debug",broad),inner=module(new File(project,"inner"),":inner","debug",specific);assertEquals(":inner",new IdeModuleContexts(model(outer,inner)).forResourceFile(layout).path);JSONObject other=module(new File(project,"other"),":other","debug",specific);try{new IdeModuleContexts(model(outer,inner,other)).forResourceFile(layout);fail();}catch(IOException expected){assertTrue(expected.getMessage().contains("multiple Gradle modules"));}
 }
}
