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
public class IdeManifestSourcesTest {
 @Rule public org.junit.rules.TemporaryFolder temp=new org.junit.rules.TemporaryFolder();
 static String xml(String label){return "<manifest><!--"+label+"--></manifest>";}
 static File write(File file,String text)throws Exception{file.getParentFile().mkdirs();Files.write(file.toPath(),text.getBytes(StandardCharsets.UTF_8));return file;}
 static void document(IdeEditorSession session,File file,String text)throws Exception{session.documents.put(file.getCanonicalPath(),new IdeEditorSession.Document(text,new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8)));}
 final class Fixture {
  final File project=temp.newFolder(),cache=temp.newFolder(),layout=write(new File(project,"app/res/layout/main.xml"),"<View/>"),appMain=write(new File(project,"app/AndroidManifest.xml"),xml("app-disk")),libMain=write(new File(project,"library/AndroidManifest.xml"),xml("lib-disk")),external=write(new File(cache,"artifact/AndroidManifest.xml"),xml("cache-disk")),built=write(new File(project,"library/build/release/AndroidManifest.xml"),xml("built-release")),high=write(new File(project,"app/src/debug/AndroidManifest.xml"),xml("high")),low=write(new File(project,"app/src/flavor/AndroidManifest.xml"),xml("low"));
  final JSONObject app=module(":app","app","app.code","APPLICATION",appMain),library=module(":library","library","library.code","LIBRARY",libMain),model=new JSONObject().put("configurationFingerprint","fixed").put("syncedAt",4).put("modules",new JSONArray().put(app).put(library));
  final IdeEditorSession session=new IdeEditorSession();
  Fixture()throws Exception{source(app).getJSONArray("overlays").put(high.getPath()).put(low.getPath());source(app).getJSONArray("libraries").put(new JSONObject().put("name","project-library").put("projectPath",":library").put("variant","debug").put("path",built.getPath())).put(new JSONObject().put("name","binary-library").put("path",external.getPath()));document(session,layout,"<View/>");}
  JSONObject module(String id,String dir,String namespace,String type,File main)throws Exception{File root=new File(project,dir);JSONObject source=new JSONObject().put("status","ok").put("engine",IdeManifestSources.ENGINE).put("schemaVersion",1).put("variant","debug").put("namespace",namespace).put("type",type).put("main",new JSONObject().put("path",main.getPath())).put("overlays",new JSONArray()).put("libraries",new JSONArray()).put("navigation",new JSONArray()).put("placeholders",new JSONObject().put("theme","@style/Theme")).put("options",new JSONObject().put("packageOverride",namespace));return new JSONObject().put("type","Android").put("variant","debug").put("metadata",new JSONObject().put("projectPath",id).put("projectDir",root.getPath()).put("namespace",namespace)).put("selectedSourceSets",new JSONArray().put(new JSONObject().put("resDirectories",new JSONArray().put(new File(root,"res").getPath())))).put("gradleResourceInputs",new JSONObject().put("status","ok").put("agp","8.6.1").put("variant","debug").put("manifestSources",source));}
  JSONObject source(JSONObject module)throws Exception{return module.getJSONObject("gradleResourceInputs").getJSONObject("manifestSources");}
  IdeDiagnosticsSnapshot receipt()throws Exception{return new IdeDiagnosticsSnapshot(project,layout.getCanonicalFile(),session);}
  IdeManifestSources inputs()throws Exception{return IdeManifestSources.fromModel(project,layout,model,cache);}
 }
 @Test public void immutableDraftsReachProjectLibraryWhileBinaryCacheStaysReadOnlyAndOrderStaysOriginal()throws Exception{
  Fixture f=new Fixture();document(f.session,f.appMain,xml("app-draft"));document(f.session,f.libMain,xml("lib-draft"));document(f.session,f.external,xml("cache-must-not-overlay"));IdeDiagnosticsSnapshot receipt=f.receipt();IdeManifestSources inputs=f.inputs();f.session.documents.get(f.appMain.getCanonicalPath()).text=xml("later");f.source(f.app).getJSONObject("placeholders").put("later","not-in-receipt");JSONObject graph=inputs.snapshot(receipt),all=graph.getJSONObject("modules"),app=all.getJSONObject(":app");assertEquals(2,all.length());assertEquals(xml("app-draft"),app.getJSONObject("main").getString("text"));assertEquals(xml("lib-draft"),all.getJSONObject(":library").getJSONObject("main").getString("text"));assertEquals(":library",app.getJSONArray("libraries").getJSONObject(0).getString("module"));assertEquals(xml("cache-disk"),app.getJSONArray("libraries").getJSONObject(1).getString("text"));assertEquals(xml("high"),app.getJSONArray("overlays").getJSONObject(0).getString("text"));assertEquals(xml("low"),app.getJSONArray("overlays").getJSONObject(1).getString("text"));assertFalse(app.getJSONObject("placeholders").has("later"));assertTrue(inputs.inputFiles().contains(f.external.getCanonicalFile()));try{inputs.inputFiles().clear();fail();}catch(UnsupportedOperationException expected){}assertEquals(xml("app-disk"),new String(Files.readAllBytes(f.appMain.toPath()),StandardCharsets.UTF_8));
 }
 @Test public void actualProducerVariantCannotBorrowAnotherVariantsDraft()throws Exception{
  Fixture f=new Fixture();f.source(f.app).getJSONArray("libraries").getJSONObject(0).put("variant","release");document(f.session,f.libMain,xml("lib-draft"));try{f.inputs().snapshot(f.receipt());fail();}catch(IOException expected){assertTrue(expected.getMessage().contains("dependency Manifest variant"));}
  document(f.session,f.libMain,xml("lib-disk"));JSONObject graph=f.inputs().snapshot(f.receipt());assertEquals(1,graph.getJSONObject("modules").length());assertEquals(xml("built-release"),graph.getJSONObject("modules").getJSONObject(":app").getJSONArray("libraries").getJSONObject(0).getString("text"));
 }
 @Test public void agp852ManifestSourcesKeepProducerDraftsAndRejectUnknownVersions()throws Exception{
  Fixture f=new Fixture();for(JSONObject module:new JSONObject[]{f.app,f.library})module.getJSONObject("gradleResourceInputs").put("agp","8.5.2");
  document(f.session,f.libMain,xml("852-library-draft"));JSONObject graph=f.inputs().snapshot(f.receipt());assertEquals(xml("852-library-draft"),graph.getJSONObject("modules").getJSONObject(":library").getJSONObject("main").getString("text"));
  f.library.getJSONObject("gradleResourceInputs").put("agp","8.5.3");try{f.inputs().snapshot(f.receipt());fail();}catch(IdeProjectModelStore.StaleModelException expected){}
 }
 @Test public void originalGeneratedLibraryMainIsWatchedAndReplacedWhenSourceIsCreated()throws Exception{
  Fixture f=new Fixture();assertTrue(f.libMain.delete());f.source(f.library).put("main",new JSONObject().put("generated",true).put("sourcePath",f.libMain.getPath()).put("text",xml("original-sdk-generated")));IdeManifestSources inputs=f.inputs();JSONObject first=inputs.snapshot(f.receipt());assertEquals(xml("original-sdk-generated"),first.getJSONObject("modules").getJSONObject(":library").getJSONObject("main").getString("text"));assertTrue(inputs.inputFiles().contains(f.libMain.getCanonicalFile()));write(f.libMain,xml("created-disk"));document(f.session,f.libMain,xml("created-draft"));JSONObject second=inputs.snapshot(f.receipt());assertEquals(xml("created-draft"),second.getJSONObject("modules").getJSONObject(":library").getJSONObject("main").getString("text"));
 }
 @Test public void absentNavigationOutputRequiresBuildOnlyWithActualNavigationSources()throws Exception {
  Fixture f=new Fixture();
  File output=new File(f.project,"app/build/navigation/navigation.json").getCanonicalFile();
  File folder=new File(f.project,"app/src/debug/res/navigation").getCanonicalFile();
  JSONObject app=f.source(f.app);
  app.getJSONArray("navigation").put(output.getPath());
  app.put("navigationSources",new JSONObject().put(output.getPath(),new JSONArray().put(folder.getPath())));
  IdeManifestSources inputs=f.inputs();
  JSONObject graph=inputs.snapshot(f.receipt());
  assertEquals("[]",graph.getJSONObject("modules").getJSONObject(":app").getJSONArray("navigation").getJSONObject(0).getString("text"));
  assertTrue(inputs.inputFiles().contains(output));
  assertTrue(inputs.inputFiles().contains(folder));

  write(new File(folder,"main.xml"),"<navigation/>");
  try { inputs.snapshot(f.receipt()); fail(); }
  catch(IOException expected) { assertTrue(expected.getMessage().contains("generate its Manifest navigation inputs")); }
  assertTrue(inputs.inputFiles().contains(output));
  assertTrue(inputs.inputFiles().contains(folder));
  write(output,"[{\"id\":\"main\"}]");
  graph=inputs.snapshot(f.receipt());
  assertEquals("[{\"id\":\"main\"}]",graph.getJSONObject("modules").getJSONObject(":app").getJSONArray("navigation").getJSONObject(0).getString("text"));
 }
 @Test public void finalManifestArtifactIsBoundToTheSelectedVariantAndProject()throws Exception {
  Fixture f=new Fixture();
  File original=new File(f.project,"app/build/main/AndroidManifest.xml").getCanonicalFile();
  File finalOutput=new File(f.project,"app/build/transformed/AndroidManifest.xml").getCanonicalFile();
  f.source(f.app).put("referencePath",original.getPath());
  JSONObject artifact=new JSONObject().put("status","ok").put("engine","AGP SingleArtifact.MERGED_MANIFEST")
   .put("variant","debug").put("path",original.getPath());
  f.app.getJSONObject("gradleResourceInputs").put("manifestInput",artifact);
  assertNull(f.inputs().transformedOutput());
  artifact.put("path",finalOutput.getPath());
  assertEquals(finalOutput,f.inputs().transformedOutput());
  artifact.put("variant","release");
  assertNull(f.inputs().transformedOutput());
  artifact.put("variant","debug").put("path",f.external.getPath());
  try { f.inputs().transformedOutput(); fail(); }
  catch(IOException expected) { assertTrue(expected.getMessage().contains("outside")); }
 }
 @Test public void roleAdmissionSymlinkAndUtf8BudgetsAreEnforcedBeforeRpc()throws Exception{
  Fixture f=new Fixture();f.source(f.app).getJSONObject("main").put("path",f.external.getPath());try{f.inputs().snapshot(f.receipt());fail();}catch(IOException expected){assertTrue(expected.getMessage().contains("outside project"));}f.source(f.app).getJSONObject("main").put("path",f.appMain.getPath());document(f.session,f.appMain,"\ud800");try{f.inputs().snapshot(f.receipt());fail();}catch(java.nio.charset.CharacterCodingException expected){}document(f.session,f.appMain,new String(new char[22000]).replace("\0","雪"));try{f.inputs().snapshot(f.receipt());fail();}catch(IOException expected){}document(f.session,f.appMain,xml("app-disk"));assertTrue(f.appMain.delete());Files.createSymbolicLink(f.appMain.toPath(),f.libMain.toPath());try{f.inputs().snapshot(f.receipt());fail();}catch(IOException expected){assertTrue(expected.getMessage().contains("symlink"));}
 }
}
