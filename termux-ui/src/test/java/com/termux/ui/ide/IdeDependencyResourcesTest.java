package com.termux.ui.ide;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.json.*;
import org.junit.*;
import static org.junit.Assert.*;

public class IdeDependencyResourcesTest {
    @Rule public org.junit.rules.TemporaryFolder temp = new org.junit.rules.TemporaryFolder();
    @Test public void generatedGroovyPathsEscapeQuotesWithoutJsonSlashEscapesOrInterpolation() throws Exception {
        File project=temp.newFolder(),job=temp.newFolder("quote' $folder");
        File init=IdeGradleResourceInputs.prepare(job,project,new JSONObject(),"new File(@@REQUEST@@)\nnew File(@@OUTPUT@@)\n");
        String script=new String(Files.readAllBytes(init.toPath()),StandardCharsets.UTF_8);
        assertFalse(script.contains("\\/"));assertFalse(script.contains("\""));assertTrue(script.contains("quote\\' $folder"));assertFalse(script.contains("@@"));
    }
    private File file(File root, String path, String text) throws Exception {
        File file = new File(root, path); file.getParentFile().mkdirs();
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8)); return file;
    }
    private JSONObject layer(boolean dependency, File... roots) throws Exception {
        JSONArray paths = new JSONArray(); for (File root : roots) paths.put(root.getAbsolutePath());
        return new JSONObject().put("dependency", dependency).put("roots", paths);
    }
    private JSONObject model(File project, JSONArray layers) throws Exception {
        return new JSONObject().put("project", project.getCanonicalPath()).put("configurationFingerprint", "fixed").put("syncedAt", 1)
            .put("modules", new JSONArray().put(new JSONObject().put("type", "Android").put("variant", "debug")
                .put("selectedSourceSets", new JSONArray().put(new JSONObject()))
                .put("metadata", new JSONObject().put("projectPath", ":app").put("projectDir", project.getPath()))
                .put("gradleResourceInputs", new JSONObject().put("status", "ok").put("agp", "8.6.1").put("variant", "debug").put("layers", layers))));
    }
    @Test public void preservesAgpOrderEqualRootsAndDependencyMarkers() throws Exception {
        File project=temp.newFolder(), cache=temp.newFolder(), shared=new File(project,"shared/packaged"), second=new File(cache,"transforms/second/res"), first=new File(project,"first/packaged"), main=new File(project,"app/src/main/res");
        File layout=file(main,"layout/main.xml","<View/>"); file(shared,"values/v.xml","<resources/>"); file(second,"values/v.xml","<resources/>"); file(first,"values/v.xml","<resources/>");
        JSONObject model=model(project,new JSONArray().put(layer(true,shared)).put(layer(true,second)).put(layer(true,first)).put(layer(false,main)));
        IdeLayoutSourceSets sets=IdeLayoutSourceSets.fromModel(project,layout,model,cache);assertTrue(sets.needed);
        JSONArray snapshots=sets.snapshot();assertEquals(4,snapshots.length());assertTrue(snapshots.getJSONObject(0).getBoolean("dependency"));assertTrue(snapshots.getJSONObject(2).getBoolean("dependency"));assertFalse(snapshots.getJSONObject(3).getBoolean("dependency"));
        assertEquals("<View/>",snapshots.getJSONObject(3).getJSONArray("roots").getJSONObject(0).getString("layout/main.xml"));
        assertTrue(shared.isDirectory());assertTrue(second.isDirectory());assertTrue(first.isDirectory());
    }
    @Test public void missingLibraryOutputRequiresBuildWithoutCreatingAnything() throws Exception {
        File project=temp.newFolder(),main=new File(project,"app/res"),missing=new File(project,"library/packaged_res");File layout=file(main,"layout/main.xml","<View/>");
        try{IdeLayoutSourceSets.fromModel(project,layout,model(project,new JSONArray().put(layer(true,missing)).put(layer(false,main))));fail();}catch(IdeLayoutSourceSets.MissingDependencyResourcesException expected){}
        assertFalse(missing.exists());
    }
    @Test public void templateAgp852UsesTheSameOrderedResourceAdmissionAndUnknownVersionsStayRejected() throws Exception {
        File project=temp.newFolder(),cache=temp.newFolder(),main=new File(project,"app/res"),dependency=new File(cache,"library/res");
        File layout=file(main,"layout/main.xml","<View/>");file(dependency,"values/value.xml","<resources/>");
        JSONObject model=model(project,new JSONArray().put(layer(true,dependency)).put(layer(false,main)));
        JSONObject inputs=model.getJSONArray("modules").getJSONObject(0).getJSONObject("gradleResourceInputs");inputs.put("agp","8.5.2");
        JSONArray result=IdeLayoutSourceSets.fromModel(project,layout,model,cache).snapshot();assertEquals(2,result.length());
        assertTrue(result.getJSONObject(0).getBoolean("dependency"));assertFalse(result.getJSONObject(1).getBoolean("dependency"));
        for(String version:new String[]{"8.5.1","8.5.3","8.6.0","8.7.0"}){inputs.put("agp",version);try{IdeLayoutSourceSets.fromModel(project,layout,model,cache);fail(version);}catch(IdeProjectModelStore.StaleModelException expected){}}
    }
    @Test public void externalRootsAndSymlinkReplacementCannotExpandReadBoundary() throws Exception {
        File project=temp.newFolder(),cache=temp.newFolder(),outside=temp.newFolder(),main=new File(project,"app/res"),root=new File(cache,"transforms/library/res");File layout=file(main,"layout/main.xml","<View/>");file(root,"values/v.xml","<resources/>");
        for(JSONObject bad:new JSONObject[]{model(project,new JSONArray().put(layer(true,outside)).put(layer(false,main))),model(project,new JSONArray().put(layer(false,root)).put(layer(false,main)))}){
            try{IdeLayoutSourceSets.fromModel(project,layout,bad,cache);fail();}catch(IOException expected){}
        }
        IdeLayoutSourceSets sets=IdeLayoutSourceSets.fromModel(project,layout,model(project,new JSONArray().put(layer(true,root)).put(layer(false,main))),cache);
        File moved=new File(root.getParentFile(),"original");assertTrue(root.renameTo(moved));Files.createSymbolicLink(root.toPath(),outside.toPath());
        try{sets.snapshot();fail();}catch(IOException expected){}
    }
    @Test public void exportedVariantMustMatchActualToolingSelection() throws Exception {
        File project=temp.newFolder(),job=temp.newFolder(),main=new File(project,"app/res");JSONObject model=model(project,new JSONArray().put(layer(false,main)));
        JSONObject modules=new JSONObject().put(":app",new JSONObject().put("status","ok").put("variant","release"));
        file(job,"resource-inputs.json",new JSONObject().put("schemaVersion",1).put("project",project.getCanonicalPath()).put("engine","AGP DependencyResourcesComputer.compute").put("modules",modules).toString());
        IdeGradleResourceInputs.attach(model,job);assertEquals("unavailable",model.getJSONArray("modules").getJSONObject(0).getJSONObject("gradleResourceInputs").getString("status"));
    }
    @Test public void missingExporterDoesNotFailProjectSyncButPreviewRefusesPartialResources() throws Exception {
        File project=temp.newFolder(),job=temp.newFolder(),main=new File(project,"app/res");File layout=file(main,"layout/main.xml","<View/>");JSONObject model=model(project,new JSONArray().put(layer(false,main)));
        model.getJSONArray("modules").getJSONObject(0).put("libraries",new JSONObject().put("external",new JSONObject().put("type","ANDROID_LIBRARY")));
        IdeGradleResourceInputs.attach(model,job);
        try{IdeLayoutSourceSets.fromModel(project,layout,model);fail();}catch(IOException expected){assertTrue(expected.getMessage().contains("unavailable"));}
    }
    @Test public void unavailableOptionalHookPreservesExistingPreviewForModulesWithoutResourceDependencies() throws Exception {
        File project=temp.newFolder(),job=temp.newFolder(),main=new File(project,"app/res");File layout=file(main,"layout/main.xml","<View/>");JSONObject model=model(project,new JSONArray().put(layer(false,main)));
        model.getJSONArray("modules").getJSONObject(0).put("selectedSourceSets",new JSONArray().put(new JSONObject().put("resDirectories",new JSONArray().put(main.getPath()))));
        IdeGradleResourceInputs.attach(model,job);assertFalse(IdeLayoutSourceSets.fromModel(project,layout,model).needed);
    }
}
