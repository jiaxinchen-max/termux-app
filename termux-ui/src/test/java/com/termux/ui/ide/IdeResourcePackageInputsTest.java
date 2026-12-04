package com.termux.ui.ide;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28,manifest=Config.NONE)
public class IdeResourcePackageInputsTest {
 @Rule public org.junit.rules.TemporaryFolder temp=new org.junit.rules.TemporaryFolder();
 private File write(File file,String text)throws Exception{file.getParentFile().mkdirs();Files.write(file.toPath(),text.getBytes(StandardCharsets.UTF_8));return file;}
 private final class Fixture {
  final File project=temp.newFolder().getCanonicalFile(),cache=temp.newFolder().getCanonicalFile(),appRes=new File(project,"app/res"),libRes=new File(project,"library/res"),aarRes=new File(cache,"transforms/aar/res");
  final File layout=write(new File(appRes,"layout/main.xml"),"<View/>"),source=write(new File(libRes,"values/source.xml"),"<resources><string name='value'>source disk</string></resources>"),external=write(new File(aarRes,"values/external.xml"),"<resources><string name='value'>cache disk</string></resources>"),manifest=write(new File(aarRes.getParentFile(),"AndroidManifest.xml"),"<manifest package='external.code'/>");
  final JSONObject app=module(":app","app","app.code",appRes),library=module(":library","library","library.code",libRes),model=new JSONObject().put("configurationFingerprint","fixed").put("syncedAt",1).put("modules",new JSONArray().put(app).put(library));
  Fixture()throws Exception {
   app.getJSONObject("libraries").put("project",new JSONObject().put("type",0).put("projectInfo",new JSONObject().put("projectPath",":library").put("buildType","debug")).put("dependencies",new JSONArray()));
   JSONObject aar=new JSONObject().put("type",1).put("androidLibraryData",new JSONObject().put("resFolder",aarRes.getPath()).put("manifest",manifest.getPath())).put("dependencies",new JSONArray());
   app.getJSONObject("libraries").put("external",aar);library.getJSONObject("libraries").put("same-external",new JSONObject(aar.toString()));
  }
  JSONObject module(String id,String dir,String ns,File res)throws Exception {
   return new JSONObject().put("type","Android").put("variant","debug").put("metadata",new JSONObject().put("projectPath",id).put("projectDir",new File(project,dir).getPath()).put("namespace",ns))
    .put("selectedSourceSets",new JSONArray().put(new JSONObject().put("name","debug").put("resDirectories",new JSONArray().put(res.getPath())))).put("libraries",new JSONObject())
    .put("gradleResourceInputs",new JSONObject().put("status","ok").put("agp","8.5.2").put("variant","debug").put("layers",new JSONArray().put(new JSONObject().put("dependency",false).put("roots",new JSONArray().put(res.getPath())))));
  }
  IdeDiagnosticsSnapshot receipt()throws Exception{IdeEditorSession session=new IdeEditorSession();session.documents.put(layout.getPath(),new IdeEditorSession.Document("<View/>","<View/>"));session.documents.put(source.getPath(),new IdeEditorSession.Document("<resources><string name='value'>source draft</string></resources>",new String(Files.readAllBytes(source.toPath()),StandardCharsets.UTF_8)));session.documents.put(external.getPath(),new IdeEditorSession.Document("cache must stay disk",new String(Files.readAllBytes(external.toPath()),StandardCharsets.UTF_8)));return new IdeDiagnosticsSnapshot(project,layout,session);}
 }
 @Test public void projectSourcesKeepDraftsAndNamespaceWhileAarIsReadOnlyDeduplicatedAndPathFree()throws Exception {
  Fixture f=new Fixture();IdeResourcePackageInputs inputs=IdeResourcePackageInputs.fromModel(f.project,f.layout,f.model,f.cache);assertEquals(2,inputs.scopes.size());assertTrue(inputs.watchRoots().contains(f.libRes));assertTrue(inputs.watchRoots().contains(f.aarRes));assertEquals(java.util.Collections.singletonList(f.manifest),inputs.watchManifests());JSONObject snapshot=inputs.snapshot(f.receipt());JSONArray packages=snapshot.getJSONArray("packages"),manifests=snapshot.getJSONArray("manifests");
  JSONObject source=packages.getJSONObject(0),aar=packages.getJSONObject(1);assertEquals("library.code",source.getString("namespace"));assertTrue(source.getBoolean("source"));assertTrue(source.getJSONArray("groups").toString().contains("source draft"));assertFalse(source.getJSONArray("groups").toString().contains("layout/"));
  assertFalse(aar.getBoolean("source"));assertEquals("",aar.getString("namespace"));assertTrue(aar.getJSONArray("groups").toString().contains("cache disk"));assertFalse(aar.toString().contains("cache must stay disk"));assertEquals(1,manifests.length());assertEquals(aar.getString("id"),manifests.getJSONObject(0).getString("id"));assertFalse(manifests.toString().contains(f.cache.getPath()));assertTrue(manifests.toString().contains("external.code"));
 }
 @Test public void unverifiedProfileAndReplacedManifestCannotReachNativeExtractor()throws Exception {
  Fixture f=new Fixture();f.app.getJSONObject("gradleResourceInputs").put("agp","8.5.3");try{IdeResourcePackageInputs.fromModel(f.project,f.layout,f.model,f.cache);fail();}catch(IdeProjectModelStore.StaleModelException expected){}
  f.app.getJSONObject("gradleResourceInputs").put("agp","8.5.2");IdeResourcePackageInputs inputs=IdeResourcePackageInputs.fromModel(f.project,f.layout,f.model,f.cache);File outside=temp.newFile();Files.delete(f.manifest.toPath());Files.createSymbolicLink(f.manifest.toPath(),outside.toPath());try{inputs.snapshot(f.receipt());fail();}catch(IOException expected){assertTrue(expected.getMessage().contains("outside")||expected.getMessage().contains("Symlinked"));}
 }
 @Test public void oldModelsWithoutPackageDependenciesRetainTheirExistingSingleModulePath()throws Exception {
  Fixture f=new Fixture();f.app.put("libraries",new JSONObject());f.app.getJSONObject("gradleResourceInputs").put("status","unavailable").put("agp","8.5.3");
  IdeResourcePackageInputs inputs=IdeResourcePackageInputs.fromModel(f.project,f.layout,f.model,f.cache);assertTrue(inputs.scopes.isEmpty());JSONObject snapshot=inputs.snapshot(f.receipt());assertEquals(0,snapshot.getJSONArray("packages").length());assertEquals(0,snapshot.getJSONArray("manifests").length());
 }
 @Test public void archiveTransportKeepsLibraryLayoutDraftAndAarDrawableBytes()throws Exception{
  Fixture f=new Fixture();
  File library=write(new File(f.libRes,"layout/card.xml"),"<TextView/>");
  File external=write(new File(f.aarRes,"drawable/badge.xml"),"<shape/>");
  IdeEditorSession session=new IdeEditorSession();
  session.documents.put(f.layout.getPath(),new IdeEditorSession.Document("<View/>","<View/>"));
  session.documents.put(library.getPath(),new IdeEditorSession.Document("<LinearLayout/>","<TextView/>"));
  session.documents.put(external.getPath(),new IdeEditorSession.Document("<vector/>","<shape/>"));
  IdeDiagnosticsSnapshot receipt=new IdeDiagnosticsSnapshot(f.project,f.layout,session);
  IdeResourcePackageInputs input=IdeResourcePackageInputs.fromModel(f.project,f.layout,f.model,f.cache);
  JSONArray scopes=input.snapshot(receipt,true).getJSONArray("packages");
  assertEquals("<LinearLayout/>",groupFiles(scopes.getJSONObject(0)).getString("layout/card.xml"));
  assertEquals("<shape/>",groupFiles(scopes.getJSONObject(1)).getString("drawable/badge.xml"));
  assertFalse(groupFiles(input.snapshot(receipt).getJSONArray("packages").getJSONObject(0)).has("layout/card.xml"));
 }
 @Test public void xmlPackageOwnershipFollowsReachableModelRootsWithoutDesignerMetadata() throws Exception {
  Fixture f = new Fixture();
  f.app.remove("gradleResourceInputs");
  File unrelatedRes = new File(f.project, "unrelated/res");
  f.model.getJSONArray("modules").put(f.module(":unrelated", "unrelated", "unrelated.code", unrelatedRes));
  IdeModuleContexts contexts = new IdeModuleContexts(f.model);
  IdeModuleContexts.Module owner = contexts.forResourceFile(f.layout);
  JSONObject result = IdeResourcePackageInputs.completionNamespaces(f.project, f.cache, contexts, owner, f.model);
  JSONObject sourceRoots = result.getJSONObject("sourceRoots");
  assertEquals("app.code", sourceRoots.getString(f.appRes.getPath()));
  assertEquals("library.code", sourceRoots.getString(f.libRes.getPath()));
  assertFalse(sourceRoots.has(unrelatedRes.getPath()));
  JSONArray manifests = result.getJSONArray("manifests");
  assertEquals(1, manifests.length());
  JSONObject manifest = manifests.getJSONObject(0);
  assertEquals(manifest.getString("id"), result.getJSONObject("aarRoots").getString(f.aarRes.getPath()));
  assertTrue(manifest.getString("text").contains("external.code"));
  assertFalse(manifests.toString().contains(f.cache.getPath()));

  Files.delete(f.manifest.toPath());
  Files.createSymbolicLink(f.manifest.toPath(), temp.newFile().toPath());
  result = IdeResourcePackageInputs.completionNamespaces(f.project, f.cache, contexts, owner, f.model);
  assertEquals(0, result.getJSONObject("aarRoots").length());
  assertEquals(0, result.getJSONArray("manifests").length());
  assertEquals("library.code", result.getJSONObject("sourceRoots").getString(f.libRes.getPath()));

  assertFalse(IdeResourcePackageInputs.hasExplicitPackage("xmlns:a='http://schemas.android.com/apk/res/android'"));
  assertFalse(IdeResourcePackageInputs.hasExplicitPackage("xmlns:x='http://schemas.android.com/apk/res-auto'"));
  assertTrue(IdeResourcePackageInputs.hasExplicitPackage("xmlns:x='http://schemas.android.com/apk/res/library.code'"));
  assertTrue(IdeResourcePackageInputs.hasExplicitPackage("x='@external.code:string/title'"));
  String value = "<View x='@external.coSuffix'/>";
  assertTrue(IdeResourcePackageInputs.hasPartialReference(value, value.indexOf("Suffix")));
  String ordinary = "<View x='hello @external.co";
  assertFalse(IdeResourcePackageInputs.hasPartialReference(ordinary, ordinary.length()));
  String entry = "<View x='@string/entry";
  assertFalse(IdeResourcePackageInputs.hasPartialReference(entry, entry.length()));
 }
 private static JSONObject groupFiles(JSONObject scope)throws Exception{
  return scope.getJSONArray("groups").getJSONObject(0).getJSONArray("roots").getJSONObject(0);
 }
}
