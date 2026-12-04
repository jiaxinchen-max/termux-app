package com.termux.ui.ide;

import android.content.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.platform.IdePreference;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static com.termux.ui.ide.IdeOriginalModelUiTest.*;
import static com.termux.ui.ide.IdeManifestSourcesUiTest.*;

@RunWith(AndroidJUnit4.class)
public class IdeResourcePackagesUiTest {
 @Test(timeout=180000) public void xmlAttributesCompleteReferenceStagesBareResourcesAndDimensions() throws Exception {
  Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
  IdeWorkspace workspace = new IdeWorkspace(new File(app.getFilesDir(), "home/projects"));
  IdeJobStore jobs = new IdeJobStore(app);
  Properties before = jobs.read();
  assertFalse(IdeJobStore.active(before));
  File project;
  try (InputStream wrapper = app.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");
       InputStream license = app.getAssets().open("ide/GRADLE-LICENSE.txt")) {
   project = IdeTemplate.create(workspace, "ui-xml-attribute-values-" + UUID.randomUUID(), "app.code", wrapper, license);
  }
  File layout = new File(project, "app/src/main/res/layout/activity_main.xml");
  String original = read(layout);
  JSONArray matches = new JSONArray();
  try {
   writePackageFixture(workspace, project, new File(project, "library/src/main/res/values/source.xml"),
       "<resources><string name='library_title'>Library</string></resources>", false, false, "");
   workspace.write(new File(project, "app/src/main/res/values/probe.xml"),
       "<resources><string name='probe_title'>Hello</string></resources>");
   restoreXmlPackageFixtureModel(app, workspace, project, new IdeProjectModelStore(app.getFilesDir()), new IdeToolchain(app));
   String[][] examples = {
    {"text", "@external.co|Suffix", "@external.code:"},
    {"text", "@external.code:co|", "@external.code:color/"},
    {"text", "@external.code:color/ac|", "@external.code:color/accent"},
    {"text", "@source.code:string/lib|", "@source.code:string/library_title"},
    {"text", "probe_|Tail", "@string/probe_title"},
    {"layout_width", "-12.5d|", "-12.5dp"}
   };
   String opening = "<TextView xmlns:a='http://schemas.android.com/apk/res/android' a:";
   try (IdeNativeLanguageClient.LanguageSession session = new IdeNativeLanguageClient.LanguageSession()) {
    IdeNativeLanguageClient worker = new IdeNativeLanguageClient(session);
    for (String[] example : examples) {
     String marked = opening + example[0] + "='" + example[1] + "'/>";
     int offset = marked.indexOf('|');
     String text = marked.replace("|", "");
     JSONObject response = worker.request(app, project, layout, text, 1, offset, new JSONArray(), "xml-complete");
     IdeEditorSession editor = new IdeEditorSession();
     editor.documents.put(layout.getCanonicalPath(), new IdeEditorSession.Document(text, original));
     IdeCompletionSnapshot.Edit found = new IdeCompletionSnapshot(project, layout, editor, offset).edits(response)
         .stream().filter(edit -> edit.name.equals(example[2])).findFirst().orElse(null);
     assertNotNull(response.toString(), found);
     assertEquals(opening + example[0] + "='" + example[2] + "'/>",
         text.substring(0, found.start) + found.name + text.substring(found.end));
     matches.put(example[2]);
    }
   }
   assertEquals(original, read(layout));
   assertEquals(before, jobs.read());
   cache(app, "ide-xml-attribute-values.json", new JSONObject().put("status", "passed")
       .put("captured_real_model", true).put("actual_sdk_and_aar_resource_candidates", matches)
       .put("quoted_ranges_and_suffixes_verified", true).put("gradle_jobs", 0).put("disk_layout_unchanged", true).toString(2));
  } finally {
   deleteModel(app, project);
   workspace.deleteProject(project);
  }
 }

 @Test(timeout=210000) public void xmlLayoutTagCompletionUsesSourcesDraftsAndDependencyArchives() throws Exception {
  Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
  IdeWorkspace workspace = new IdeWorkspace(new File(app.getFilesDir(), "home/projects"));
  IdeJobStore jobs = new IdeJobStore(app);
  Properties before = jobs.read();
  assertFalse(IdeJobStore.active(before));
  SharedPreferences prefs = app.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0);
  SharedPreferences recent = app.getSharedPreferences("termux_ide_recent_projects", 0);
  Map<String, ?> old = prefs.getAll(), oldRecent = recent.getAll();
  boolean enabled = IdePreference.isEnabled(app);
  File project;
  try (InputStream wrapper = app.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");
       InputStream license = app.getAssets().open("ide/GRADLE-LICENSE.txt")) {
   project = IdeTemplate.create(workspace, "ui-xml-layout-tags-" + UUID.randomUUID(), "app.code", wrapper, license);
  }
  File layout = new File(project, "app/src/main/res/layout/activity_main.xml");
  File source = new File(project, "library/src/main/java/source/code/CustomPanel.java");
  String layoutDisk = read(layout), sourceDisk = "package source.code; public class CustomPanel {}\n";
  String marked = "<!-- 😀 --><source.code.CustomPanle|Tail xmlns:android='http://schemas.android.com/apk/res/android'/>";
  String draft = marked.replace("|", ""), applied = draft.replace("CustomPanleTail", "CustomPanel");
  int caret = marked.indexOf('|');
  try {
   writePackageFixture(workspace, project, new File(project, "library/src/main/res/values/source.xml"),
       "<resources/>", false, false, "");
   workspace.write(source, sourceDisk);
   IdeProjectModelStore models = new IdeProjectModelStore(app.getFilesDir());
   IdeToolchain tools = new IdeToolchain(app);
   restoreXmlPackageFixtureModel(app, workspace, project, models, tools);
   JSONObject model = models.readForLanguage(project, tools.identity());
   JSONObject appModule = module(model, ":app"), libraries = appModule.getJSONObject("libraries");
   String jarPath = appModule.getJSONArray("bootClasspaths").getString(0);
   try (ZipFile jar = new ZipFile(jarPath)) {
    assertNotNull(jar.getEntry("dalvik/system/DexClassLoader.class"));
   }
   int binaryDependencies = 0;
   for (Iterator<String> keys = libraries.keys(); keys.hasNext();) {
    JSONObject library = libraries.getJSONObject(keys.next());
    if (!"ANDROID_LIBRARY".equals(IdeModuleContexts.libraryType(library.get("type")))) continue;
    library.getJSONObject("androidLibraryData").put("compileJarFiles", new JSONArray().put(jarPath));
    binaryDependencies++;
   }
   assertEquals(1, binaryDependencies);
   models.write(project, model);

   try (IdeNativeLanguageClient.LanguageSession session = new IdeNativeLanguageClient.LanguageSession()) {
    IdeNativeLanguageClient service = new IdeNativeLanguageClient(session);
    assertLayoutTag(service, app, project, layout, "<source.co|/>", "source.code", new JSONArray());
    JSONArray draftSources = new JSONArray().put(new JSONObject().put("file", source.getCanonicalPath())
        .put("text", sourceDisk.replace("source.code", "draft.widgets")));
    assertLayoutTag(service, app, project, layout, "<draft.widgets.CustomPa|/>", "draft.widgets.CustomPanel", draftSources);
    assertLayoutTag(service, app, project, layout, "<dalvik.system.DexClassLo|/>", "dalvik.system.DexClassLoader", new JSONArray());
   }

   IdePreference.setEnabled(app, true);
   assertTrue(prefs.edit().putBoolean("treeSitter", false).putBoolean("automaticXmlCompletion", false).commit());
   try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app, IdeActivity.class))) {
    openProject(scenario, project);
    openPath(scenario, layout, layoutDisk);
    scenario.onActivity(activity -> {
     IdeCodeEditor editor = editor(activity.findViewById(android.R.id.content));
     editor.getText().replace(0, editor.length(), draft);
     editor.setSelection(caret);
    });
    menu(scenario, app, R.string.ide_xml_complete);
    await(scenario, activity -> android.view.inspector.WindowInspector.getGlobalWindowViews().stream()
        .anyMatch(view -> hasCompletion(view, "source.code.CustomPanel")));
    onData(org.hamcrest.Matchers.startsWith("source.code.CustomPanel\n")).inRoot(isDialog()).perform(click());
    await(scenario, activity -> applied.contentEquals(editor(activity.findViewById(android.R.id.content)).getText()));
    scenario.onActivity(activity -> editor(activity.findViewById(android.R.id.content)).undo());
    await(scenario, activity -> draft.contentEquals(editor(activity.findViewById(android.R.id.content)).getText()));
   }
   assertEquals(layoutDisk, read(layout));
   assertEquals(sourceDisk, read(source));
   assertEquals(before, jobs.read());
   cache(app, "ide-xml-layout-class-tags.json", new JSONObject().put("status", "passed")
       .put("captured_real_model", true).put("sdk_bytecode_fixture_as_binary_dependency", true)
       .put("project_source_package_and_draft_candidates", true).put("dependency_class_candidate", true)
       .put("fuzzy_tag_acceptance_utf16_and_undo", true).put("disk_sources_unchanged", true).put("gradle_jobs", 0).toString(2));
  } finally {
   try {
    deleteModel(app, project);
    workspace.deleteProject(project);
   } finally {
    restore(prefs, old);
    restore(recent, oldRecent);
    IdePreference.setEnabled(app, enabled);
   }
  }
 }

 private static void assertLayoutTag(IdeNativeLanguageClient client, Context app, File project,
       File layout, String marked, String name, JSONArray drafts) throws Exception {
  JSONObject result = client.request(app, project, layout, marked.replace("|", ""), 1,
      marked.indexOf('|'), drafts, "xml-complete");
  JSONArray choices = result.getJSONArray("completions");
  for (int i = 0; i < choices.length(); i++) {
   JSONObject choice = choices.getJSONObject(i);
   if (name.equals(choice.getString("name")) && choice.optBoolean("xmlLayoutClass")) return;
  }
  fail("Missing layout tag " + name + " in " + result);
 }

 @Test(timeout=240000) public void xmlCompletionSelectsOnlyTheExplicitProjectOrAarPackage() throws Exception {
  Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
  IdeWorkspace workspace = new IdeWorkspace(new File(app.getFilesDir(), "home/projects"));
  IdeBuildService.recover(app);
  IdeJobStore jobs = new IdeJobStore(app);
  Properties before = jobs.read();
  assertFalse(IdeJobStore.active(before));
  SharedPreferences prefs = app.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0);
  SharedPreferences recent = app.getSharedPreferences("termux_ide_recent_projects", 0);
  Map<String, ?> old = prefs.getAll(), oldRecent = recent.getAll();
  boolean enabled = IdePreference.isEnabled(app);
  File project;
  try (InputStream wrapper = app.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");
       InputStream license = app.getAssets().open("ide/GRADLE-LICENSE.txt")) {
   project = IdeTemplate.create(workspace, "ui-xml-package-" + UUID.randomUUID(), "app.code", wrapper, license);
  }
  File layout = new File(project, "app/src/main/res/layout/activity_main.xml");
  File source = new File(project, "library/src/main/res/values/source.xml");
  String appLayout = read(layout);
  String sourceDisk = "<resources>" + enumStyleable("fromSource") + "</resources>";
  String declarations = "xmlns:s='http://schemas.android.com/apk/res/source.code' "
      + "xmlns:e='http://schemas.android.com/apk/res/external.code'";
  String sourceValue = "<Badge " + declarations + " s:tone='from'/>";
  String externalValue = "<Badge " + declarations + " e:tone='from'/>";
  boolean capturedModel = Boolean.parseBoolean(InstrumentationRegistry.getArguments().getString("ideXmlCapturedResourceModel", "false"));
  Properties synced = null;
  try {
   writePackageFixture(workspace, project, source, sourceDisk, false, false, enumStyleable("fromExternal"));
   File settingsFile = new File(project, "settings.gradle");
   workspace.write(settingsFile, read(settingsFile) + "\ngradle.startParameter.offline = true\n");
   IdePreference.setEnabled(app, true);
   IdeEditorSettings settings = IdeEditorSettings.load(app);
   settings.treeSitter = false;
   settings.automaticXmlCompletion = false;
   settings.save(app);
   IdeProjectModelStore models = new IdeProjectModelStore(app.getFilesDir());
   IdeToolchain tools = new IdeToolchain(app);
   if (capturedModel) {
    restoreXmlPackageFixtureModel(app, workspace, project, models, tools);
   } else {
    IdeBuildService.start(app, "sync", project.getName());
    synced = waitJob(jobs, before.getProperty("id"));
   }
   long modelVersion = models.readForLanguage(project, tools.identity()).getLong("syncedAt");
   int cursor = sourceValue.indexOf("='from'") + "='from".length();
   List<String> candidates = new ArrayList<>();
   JSONArray drafts = new JSONArray().put(new JSONObject().put("file", source.getCanonicalPath())
       .put("text", sourceDisk.replace("fromSource", "fromDraft")));
   try (IdeNativeLanguageClient.LanguageSession session = new IdeNativeLanguageClient.LanguageSession()) {
    IdeNativeLanguageClient worker = new IdeNativeLanguageClient(session);
    for (String value : Arrays.asList(sourceValue, externalValue, externalValue.replace("/external.code", "/unknown.code"))) {
     int valueCursor = value.indexOf("='from'") + "='from".length();
     JSONObject result = worker.request(app, project, layout, value, 1, valueCursor, drafts, "xml-complete");
     JSONArray values = result.getJSONArray("completions");
     assertTrue(values.toString(), values.length() <= 1);
     candidates.add(values.length() == 0 ? "" : values.getJSONObject(0).getString("name"));
    }
   }
   assertEquals(Arrays.asList("fromDraft", "fromExternal", ""), candidates);

   try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app, IdeActivity.class))) {
    openProject(scenario, project);
    openPath(scenario, layout, appLayout);
    scenario.onActivity(activity -> {
     IdeCodeEditor editor = editor(activity.findViewById(android.R.id.content));
     editor.getText().replace(0, editor.length(), sourceValue);
     editor.setSelection(cursor);
    });
    menu(scenario, app, R.string.ide_xml_complete);
    String applied = sourceValue.replace("='from'", "='fromSource'");
    await(scenario, activity -> android.view.inspector.WindowInspector.getGlobalWindowViews().stream()
        .anyMatch(view -> hasCompletion(view, "fromSource")));
    onData(org.hamcrest.Matchers.startsWith("fromSource\n")).inRoot(isDialog()).perform(click());
    await(scenario, activity -> applied.contentEquals(editor(activity.findViewById(android.R.id.content)).getText()));
    scenario.onActivity(activity -> editor(activity.findViewById(android.R.id.content)).undo());
    await(scenario, activity -> sourceValue.contentEquals(editor(activity.findViewById(android.R.id.content)).getText()));
   }
   assertEquals(appLayout, read(layout));
   assertEquals(sourceDisk, read(source));
   assertEquals(capturedModel ? before : synced, jobs.read());
   assertEquals(modelVersion, models.readForLanguage(project, tools.identity()).getLong("syncedAt"));
   cache(app, "ide-xml-package-uri.json", new JSONObject().put("status", "passed")
       .put("real_project_and_aar_model", true).put("captured_model_rebased", capturedModel)
       .put("isolated_same_named_attribute_and_draft", true)
       .put("unknown_package_has_no_candidates", true).put("ui_accept_and_undo", true)
       .put("disk_sources_unchanged", true).put("syncs", capturedModel ? 0 : 1).put("builds", 0).toString(2));
  } finally {
   try {
    if (!IdeJobStore.active(jobs.read())) {
     jobs.write(before);
     if (synced != null) delete(jobs.directory(synced.getProperty("id")));
     deleteModel(app, project);
     workspace.deleteProject(project);
    }
   } finally {
    restore(prefs, old);
    restore(recent, oldRecent);
    IdePreference.setEnabled(app, enabled);
   }
  }
 }

 private static void restoreXmlPackageFixtureModel(Context app, IdeWorkspace workspace, File project,
       IdeProjectModelStore models, IdeToolchain tools) throws Exception {
  String captured = read(new File(app.getCacheDir(), "ide-xml-captured-resource-model.json"));
  String original = new JSONObject(captured).getString("project");
  String name = new File(original).getName();
  assertTrue(name, name.matches("ui-resource-packages-[0-9a-f-]{36}"));
  JSONObject model = new JSONObject(captured.replace("/" + name, "/" + project.getName()));
  assertEquals(project.getCanonicalPath(), model.getString("project"));
  File exploded = new File(project, "app/build/ide-xml-fixture-aar");
  try (ZipFile archive = new ZipFile(new File(project, "app/libs/external.aar"))) {
   for (String path : Arrays.asList("AndroidManifest.xml", "res/values/external.xml")) {
    try (InputStream input = archive.getInputStream(archive.getEntry(path))) {
     workspace.write(new File(exploded, path), new String(readFixtureBytes(input), StandardCharsets.UTF_8));
    }
   }
  }
  JSONObject libraries = module(model, ":app").getJSONObject("libraries");
  int external = 0;
  for (Iterator<String> iterator = libraries.keys(); iterator.hasNext();) {
   JSONObject library = libraries.getJSONObject(iterator.next());
   if (!"ANDROID_LIBRARY".equals(IdeModuleContexts.libraryType(library.get("type")))) continue;
   library.getJSONObject("androidLibraryData").put("manifest", new File(exploded, "AndroidManifest.xml").getPath())
       .put("resFolder", new File(exploded, "res").getPath());
   external++;
  }
  assertEquals(1, external);
  model.put("toolchainIdentity", tools.identity()).put("configurationFingerprint", IdeModelFingerprint.capture(project));
  models.write(project, model);
 }

 private static byte[] readFixtureBytes(InputStream input) throws IOException {
  ByteArrayOutputStream result = new ByteArrayOutputStream();
  byte[] buffer = new byte[4096];
  int length;
  while ((length = input.read(buffer)) != -1) result.write(buffer, 0, length);
  return result.toByteArray();
 }

 private static String enumStyleable(String value) {
  return "<declare-styleable name='Badge'><attr name='tone'><enum name='" + value
      + "' value='1'/></attr></declare-styleable>";
 }

 private static boolean hasCompletion(View view, String expected) {
  if (view instanceof ListView) {
   ListView list = (ListView)view;
   for (int i = 0; i < list.getCount(); i++) {
    if (String.valueOf(list.getItemAtPosition(i)).startsWith(expected + "\n")) return true;
   }
  }
  if (view instanceof ViewGroup) {
   ViewGroup group = (ViewGroup)view;
   for (int i = 0; i < group.getChildCount(); i++) if (hasCompletion(group.getChildAt(i), expected)) return true;
  }
  return false;
 }

 @Test(timeout=900000) public void realProjectAndAarMetadataDriveQualifiedSourcePreviewWithoutSavingDrafts()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();IdeWorkspace ws=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));IdeJobStore jobs=new IdeJobStore(app);Properties before=jobs.read();assertFalse(IdeJobStore.active(before));
  boolean linkedIds=Boolean.parseBoolean(InstrumentationRegistry.getArguments().getString("ideLinkedResourceIds","false"));
  boolean filePackages=linkedIds||Boolean.parseBoolean(InstrumentationRegistry.getArguments().getString("ideNativeResourceFiles","false"));
  boolean nativePackages=filePackages||Boolean.parseBoolean(InstrumentationRegistry.getArguments().getString("ideNativeResourcePackages","false"));
  String retainedProject=InstrumentationRegistry.getArguments().getString("ideLinkedIdsRetainedFixture", "");
  boolean reuseFixture=!retainedProject.isEmpty();
  SharedPreferences prefs=app.getSharedPreferences(IdeEditorSettings.PREFERENCES,0),recent=app.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> old=prefs.getAll(),oldRecent=recent.getAll();boolean enabled=IdePreference.isEnabled(app);List<String> owned=new ArrayList<>();File project;boolean passed=false;
  if(reuseFixture){
   assertTrue(linkedIds&&retainedProject.matches("ui-resource-packages-[0-9a-f-]{36}"));
   project=ws.project(retainedProject);
   assertEquals(retainedProject,project.getName());
  }else try(InputStream wrapper=app.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");InputStream license=app.getAssets().open("ide/GRADLE-LICENSE.txt")){project=IdeTemplate.create(ws,"ui-resource-packages-"+UUID.randomUUID(),"app.code",wrapper,license);}
  File layout=new File(project,"app/src/main/res/layout/activity_main.xml"),source=new File(project,"library/src/main/res/values/source.xml");
  File libraryLayout=new File(project,"library/src/main/res/layout/card.xml");
  String libraryDisk="<TextView xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='120dp' android:layout_height='40dp' android:text='LIBRARY DISK'/>";
  String libraryDraft=libraryDisk.replace("LIBRARY DISK'","LIBRARY DRAFT' android:background='@external.code:drawable/badge'");
  String sourceDisk="<resources><string name='value'>SOURCE</string><string name='alias'>@string/value</string><string-array name='mixed'><item>@string/alias</item><item>SECOND</item></string-array>"+(nativePackages?"<public type='string' name='alias'/><public type='array' name='mixed'/>":"")+(filePackages?"<public type='layout' name='card'/>":"")+"</resources>",sourceDraft=sourceDisk.replace(">SOURCE<",">SOURCE DRAFT<");
  String baseline="<LinearLayout xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='match_parent' android:layout_height='match_parent' android:orientation='vertical'><TextView android:layout_width='200dp' android:layout_height='50dp' android:text='@string/value'/><Spinner android:layout_width='200dp' android:layout_height='50dp' android:entries='@array/mixed'/></LinearLayout>";
  if(linkedIds)baseline=baseline.replace("<TextView ","<TextView android:id='@+id/built_anchor' style='@style/Preview.Built' ");
  String draft=baseline.replace("android:text='@string/value'","android:text='@source.code:string/alias' android:textColor='@external.code:color/accent'").replace("@array/mixed","@source.code:array/mixed")
      .replace("</LinearLayout>",filePackages?"<include layout='@source.code:layout/card'/></LinearLayout>":"</LinearLayout>");
  if(linkedIds)draft=draft.replace("<Spinner ","<Spinner android:id='@+id/draft_anchor' ");
  String diskLayout=baseline;
  long started=SystemClock.elapsedRealtime();
  try {
   if(!reuseFixture){
   writePackageFixture(ws,project,source,sourceDisk,nativePackages,filePackages,"");
   ws.write(layout,baseline);ws.write(new File(project,"app/src/main/res/values/values.xml"),"<resources><string name='value'>APP</string><color name='accent'>#ff112233</color></resources>");
   if(filePackages)ws.write(libraryLayout,libraryDisk);
   if(linkedIds){
    File appGradle=new File(project,"app/build.gradle");
    ws.write(appGradle,read(appGradle).replace("applicationId 'app.code'","applicationId 'app.installed.code'"));
    ws.write(new File(project,"app/src/main/res/values/preview_style.xml"),"<resources><style name='Preview.Built' parent='@android:style/Widget.TextView'/></resources>");
   }
   }
   assertEquals(diskLayout,read(layout));
   IdePreference.setEnabled(app,true);IdeEditorSettings settings=IdeEditorSettings.load(app);settings.treeSitter=false;settings.automaticJavaCompletion=false;settings.automaticJavaDiagnostics=false;settings.automaticJavaSignature=false;settings.automaticXmlCompletion=false;settings.save(app);
   if(!reuseFixture){
    String previous=jobs.read().getProperty("id");IdeBuildService.start(app,"sync",project.getName());Properties synced=waitJob(jobs,previous);owned.add(synced.getProperty("id"));cache(app,"ide-resource-packages-sync.log",jobs.log(synced));
   }
   JSONObject model=new IdeProjectModelStore(app.getFilesDir()).readForLanguage(project,new IdeToolchain(app).identity());
   if(!reuseFixture){
    IdeGradleTargets targets=new IdeGradleTargets(model);targets.requireTask(":app:idePackageReference",false);String previous=jobs.read().getProperty("id");IdeBuildService.start(app,"gradle",project.getName(),":app:idePackageReference",targets.selections().toString(),model.getLong("syncedAt"));Properties built=waitJob(jobs,previous);owned.add(built.getProperty("id"));cache(app,"ide-resource-packages-reference.log",jobs.log(built));cache(app,"ide-resource-packages-model.json",model.toString(2));
   }
   Properties prepared=jobs.read();
   Map<String,Integer> builtIds=linkedIds?readLinkedIds(project,layout,model,new File(new IdeToolchain(app).home,".gradle/caches")):Collections.emptyMap();
   try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(app,IdeActivity.class))){
    openProject(scenario,project);openPath(scenario,source,sourceDisk);replace(scenario,sourceDraft);
    if(filePackages){openPath(scenario,libraryLayout,libraryDisk);replace(scenario,libraryDraft);}
    openPath(scenario,layout,baseline);replace(scenario,draft);menu(scenario,app,R.string.ide_layout_designer);onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());
    awaitPreview("SOURCE DRAFT",nativePackages,filePackages);
    if(nativePackages){assertNativePackages(scenario);assertSystemPackages(app,filePackages,builtIds);}
    if(linkedIds)onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((view,error)->{
     if(error!=null)throw error;
     assertLinkedIds(view,builtIds);
    });
    scenario.recreate();
    awaitPreview("SOURCE DRAFT",nativePackages,filePackages);
    if(nativePackages)assertNativePackages(scenario);
    if(linkedIds)onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((view,error)->{
     if(error!=null)throw error;
     assertLinkedIds(view,builtIds);
    });
    onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
    assertEquals(sourceDisk,read(source));if(filePackages)assertEquals(libraryDisk,read(libraryLayout));
    assertEquals(diskLayout,read(layout));
    if(linkedIds)scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).undo());
    else menu(scenario,app,R.string.ide_undo);
    await(scenario,a->diskLayout.contentEquals(editor(a.findViewById(android.R.id.content)).getText()));
   }
   assertEquals(prepared,jobs.read());
   if(linkedIds)cache(app,"ide-linked-resource-ids-ui.json",new JSONObject().put("status","passed").put("built_ids",new JSONObject(builtIds)).put("both_previews_and_recreation",true).put("retained_fixture",reuseFixture).put("gradle_jobs_during_preview",0).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
   else cache(app,filePackages?"ide-native-package-files-ui.json":nativePackages?"ide-native-resource-packages-ui.json":"ide-resource-packages-ui.json",new JSONObject().put("native_binary_dependency_packages",nativePackages).put("system_preview_dependency_packages",nativePackages).put("dependency_layout_draft_and_aar_drawable",filePackages).put("status","passed").put("real_project_and_file_aar_models",true).put("original_manifest_namespace_rpc",true).put("project_resource_draft_preserved_under_qualified_alias",true).put("external_package_color_distinct_from_app",true).put("source_package_array_items_keep_origin",true).put("recreation_and_cancel_and_single_editor_undo",true).put("disk_sources_unchanged",true).put("syncs",1).put("reference_resource_tasks",1).put("gradle_jobs_during_preview",0).put("elapsed_ms",SystemClock.elapsedRealtime()-started).toString(2));
   passed=true;
  } finally {
   try{if(!IdeJobStore.active(jobs.read())){jobs.write(before);if(passed){for(String id:owned)delete(jobs.directory(id));deleteModel(app,project);ws.deleteProject(project);}}}finally{restore(prefs,old);restore(recent,oldRecent);IdePreference.setEnabled(app,enabled);}
  }
 }
 private static void writePackageFixture(IdeWorkspace workspace, File project, File source, String sourceXml,
       boolean nativePackages, boolean filePackages, String extraAarValues) throws Exception {
  workspace.write(new File(project, "build.gradle"), "plugins { id 'com.android.application' version '8.5.2' apply false; id 'com.android.library' version '8.5.2' apply false }\n");
  File settings = new File(project, "settings.gradle"), appGradle = new File(project, "app/build.gradle");
  workspace.write(settings, read(settings) + "\ninclude ':library'\n");
  workspace.write(appGradle, read(appGradle) + "\ndependencies { implementation project(':library'); implementation files('libs/external.aar') }\n"
      + "tasks.register('idePackageReference') { group='verification'; dependsOn 'processDebugResources' }\n");
  File properties = new File(project, "gradle.properties");
  workspace.write(properties, read(properties).replace("-Xmx1024m", "-Xmx1024m -XX:TieredStopAtLevel=1 -XX:ActiveProcessorCount=2"));
  workspace.write(new File(project, "library/build.gradle"), "plugins { id 'com.android.library' }\n"
      + "android { namespace 'source.code'; compileSdk 34; buildToolsVersion '34.0.0'; defaultConfig { minSdk 21 } }\n");
  workspace.write(new File(project, "library/src/main/AndroidManifest.xml"), "<manifest/>");
  workspace.write(source, sourceXml);
  aar(new File(project, "app/libs/external.aar"), nativePackages, filePackages, extraAarValues);
 }

 private static void aar(File file,boolean published,boolean withFiles,String extraValues)throws Exception {file.getParentFile().mkdirs();ByteArrayOutputStream empty=new ByteArrayOutputStream();new ZipOutputStream(empty).close();try(ZipOutputStream out=new ZipOutputStream(new FileOutputStream(file))){Map<String,byte[]> entries=new TreeMap<>();entries.put("AndroidManifest.xml","<manifest xmlns:android='http://schemas.android.com/apk/res/android' package='external.code'><uses-sdk android:minSdkVersion='21'/></manifest>".getBytes(StandardCharsets.UTF_8));entries.put("classes.jar",empty.toByteArray());entries.put("res/values/external.xml",("<resources><string name='value'>EXTERNAL</string><string name='alias'>@string/value</string><color name='accent'>#ffcc00dd</color>"+(published?"<public type='color' name='accent'/>":"")+(withFiles?"<public type='drawable' name='badge'/>":"")+extraValues+"</resources>").getBytes(StandardCharsets.UTF_8));if(withFiles)entries.put("res/drawable/badge.xml","<shape xmlns:android='http://schemas.android.com/apk/res/android'><solid android:color='#ff4768dc'/></shape>".getBytes(StandardCharsets.UTF_8));for(Map.Entry<String,byte[]> entry:entries.entrySet()){out.putNextEntry(new ZipEntry(entry.getKey()));out.write(entry.getValue());out.closeEntry();}}}
 private static void assertSystemPackages(Context app,boolean filePackages,Map<String,Integer> builtIds){onView(withText(app.getString(R.string.ide_designer_system_preview))).inRoot(isDialog()).perform(click());long end=SystemClock.elapsedRealtime()+90000;String[] last={""};boolean[] ready={false};while(SystemClock.elapsedRealtime()<end){onView(withTagValue(org.hamcrest.Matchers.equalTo((Object)"ide-system-layout-preview"))).inRoot(isDialog()).check((view,error)->{if(error!=null)throw error;TextView label=text(view,"SOURCE DRAFT");Spinner entries=spinner(view);last[0]=view instanceof ViewGroup&&((ViewGroup)view).getChildCount()>0?String.valueOf(((ViewGroup)view).getChildAt(0)):String.valueOf(view);ready[0]=label!=null&&label.getCurrentTextColor()==0xffcc00dd&&entries!=null&&entries.getCount()==2&&"SOURCE DRAFT".equals(String.valueOf(entries.getItemAtPosition(0)))&&(!filePackages||dependencyCardReady(view));if(ready[0]&&!builtIds.isEmpty())assertLinkedIds(view,builtIds);});if(ready[0])break;SystemClock.sleep(100);}assertTrue("System package preview unavailable: "+last[0],ready[0]);onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());}

 private static Map<String,Integer> readLinkedIds(File project,File layout,JSONObject model,File dependencyCache)throws Exception {
  IdeLinkedResourceIds input=IdeLayoutSourceSets.fromModel(project,layout,model,dependencyCache).linkedIds;
  assertNotNull(input);
  assertEquals("app.installed.code",input.applicationId);
  Map<String,Integer> ids=new TreeMap<>();
  for(String line:input.snapshot().split("\n")){
   assertTrue(line,line.startsWith(input.applicationId+":"));
   String[] parts=line.substring(input.applicationId.length()+1).split(" = ");
   assertEquals(line,2,parts.length);
   ids.put(parts[0],Integer.decode(parts[1]));
  }
  assertTrue(ids.containsKey("id/built_anchor"));
  assertTrue(ids.containsKey("style/Preview.Built"));
  assertFalse(ids.containsKey("id/draft_anchor"));
  return ids;
 }

 private static void assertLinkedIds(View root,Map<String,Integer> builtIds){
  TextView label=text(root,"SOURCE DRAFT");
  Spinner entries=spinner(root);
  android.content.res.Resources resources=label.getResources();
  assertEquals((int)builtIds.get("id/built_anchor"),label.getId());
  assertEquals((int)builtIds.get("layout/activity_main"),resources.getIdentifier("activity_main","layout","app.code"));
  assertEquals((int)builtIds.get("style/Preview.Built"),resources.getIdentifier("Preview.Built","style","app.code"));
  assertEquals(entries.getId(),resources.getIdentifier("draft_anchor","id","app.code"));
  assertTrue(entries.getId()>0);
  assertFalse(builtIds.containsValue(entries.getId()));
 }
 private static void assertNativePackages(ActivityScenario<IdeActivity> scenario){java.util.concurrent.atomic.AtomicReference<Throwable> error=new java.util.concurrent.atomic.AtomicReference<>();scenario.onActivity(a->{try{java.lang.reflect.Field field=IdeActivity.class.getDeclaredField("layoutDesigner");field.setAccessible(true);Object designer=field.get(a);field=IdeLayoutDesigner.class.getDeclaredField("pending");field.setAccessible(true);IdeLayoutDesigner.Pending pending=(IdeLayoutDesigner.Pending)field.get(designer);assertNotNull(pending.images);assertTrue(pending.images.images instanceof com.termux.ide.plugin.api.LayoutArchivePlugin.PackageImages);com.termux.ide.plugin.api.LayoutArchivePlugin.PackageImages images=(com.termux.ide.plugin.api.LayoutArchivePlugin.PackageImages)pending.images.images;assertTrue(images.ownsNamespace("source.code"));assertTrue(images.ownsNamespace("external.code"));assertFalse(images.ownsNamespace("unknown.code"));assertArrayEquals(new String[]{"SOURCE DRAFT","SECOND"},images.stringArray("@source.code:array/mixed"));android.content.res.Resources res=images.themedContext(new String[0]).getResources();assertEquals("SOURCE DRAFT",res.getString(res.getIdentifier("value","string","source.code")));assertEquals("APP",res.getString(res.getIdentifier("value","string","app.code")));assertEquals("EXTERNAL",res.getString(res.getIdentifier("value","string","external.code")));}catch(Throwable failure){error.set(failure);}});if(error.get()!=null)throw new AssertionError(error.get());}
 private static void awaitPreview(String expected,boolean nativePackages,boolean filePackages){
  long deadline=SystemClock.elapsedRealtime()+120000;
  String[] last={""};
  while(SystemClock.elapsedRealtime()<deadline){
   boolean[] ready={false};
   onView(withId(R.id.ide_designer_canvas)).inRoot(isDialog()).check((view,error)->{
    if(error!=null)throw error;
    TextView label=text(view,expected);
    Spinner entries=spinner(view);
    TextView status=view.getRootView().findViewById(R.id.ide_designer_status);
    // The editable source tables can render the same content before Android loads the archive.
    boolean binaryReady=label!=null&&label.getResources().getIdentifier("alias","string","source.code")!=0;
    last[0]=(label==null?"no text":label.getText()+"/"+Integer.toHexString(label.getCurrentTextColor()))
        +" binaryReady="+binaryReady+" "+(status==null?"":status.getText());
    ready[0]=label!=null&&label.getCurrentTextColor()==0xffcc00dd
        &&entries!=null&&entries.getCount()==2&&expected.equals(String.valueOf(entries.getItemAtPosition(0)))
        &&(!nativePackages||binaryReady)&&(!filePackages||dependencyCardReady(view));
   });
   if(ready[0])return;
   SystemClock.sleep(100);
  }
  throw new AssertionError(last[0]);
 }
 private static boolean dependencyCardReady(View root){
  TextView card=text(root,"LIBRARY DRAFT");
  if(card==null||!(card.getBackground() instanceof android.graphics.drawable.GradientDrawable))return false;
  android.content.res.ColorStateList color=((android.graphics.drawable.GradientDrawable)card.getBackground()).getColor();
  return color!=null&&color.getDefaultColor()==0xff4768dc;
 }
 private static TextView text(View view,String value){if(view instanceof TextView&&value.contentEquals(((TextView)view).getText()))return(TextView)view;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){TextView found=text(((ViewGroup)view).getChildAt(i),value);if(found!=null)return found;}return null;}
 private static Spinner spinner(View view){if(view instanceof Spinner)return(Spinner)view;if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){Spinner found=spinner(((ViewGroup)view).getChildAt(i));if(found!=null)return found;}return null;}
}
