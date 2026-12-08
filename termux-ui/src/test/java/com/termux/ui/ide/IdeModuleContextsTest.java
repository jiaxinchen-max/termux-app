package com.termux.ui.ide;

import java.io.*;
import java.util.*;
import org.json.*;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class IdeModuleContextsTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    private JSONObject module(String name, String type) throws Exception {
        JSONObject result = new JSONObject().put("type", type).put("metadata", new JSONObject()
            .put("projectPath", ":" + name).put("projectDir", "/workspace/" + name)
            .put("classesJar", "/workspace/" + name + "/build/classes.jar"));
        if (type.equals("Android")) result.put("selectedSourceSets", new JSONArray().put(new JSONObject()
            .put("javaDirectories", new JSONArray().put("/workspace/" + name + "/src/main/java"))
            .put("resDirectories", new JSONArray().put("/workspace/" + name + "/src/main/res"))));
        return result;
    }
    private JSONObject java(String name, String dependency) throws Exception {
        return module(name, "Java").put("sources", new JSONArray().put(new JSONObject().put("sourceDirectories",
            new JSONArray().put(new JSONObject().put("directory", "/workspace/" + name + "/src/main/java")))))
            .put("dependencies", new JSONArray().put(new JSONObject().put("scope", "COMPILE").put("projectPath", ":" + dependency)));
    }
    private JSONObject model(JSONObject... modules) throws Exception {
        return new JSONObject().put("modules", new JSONArray(Arrays.asList(modules)));
    }
    @Test public void transitiveModulesAndCyclesKeepOwningModuleAndUniqueSources() throws Exception {
        JSONObject a = java("app", "library"), b = java("library", "app");
        b.getJSONArray("dependencies").put(new JSONObject().put("scope", "RUNTIME").put("jarFile", "/cache/runtime-only.jar"));
        b.getJSONArray("dependencies").put(new JSONObject().put("scope", "COMPILE").put("jarFile", "/cache/api.jar"));
        IdeModuleContexts contexts = new IdeModuleContexts(model(a,b));
        IdeModuleContexts.Module app = contexts.forFile(new File("/workspace/app/src/main/java/Demo.java"));
        assertNotNull(app); assertEquals(":app", app.path); assertEquals(2, app.sources.size());
        assertTrue(app.classpaths.contains(new File("/cache/api.jar")));
        assertFalse(app.classpaths.contains(new File("/cache/runtime-only.jar")));
        assertEquals(Collections.singleton(":library"), app.dependencies);
        assertEquals(":library", contexts.forFile(new File("/workspace/library/src/main/java/Api.java")).path);
        assertNull(contexts.forFile(new File("/workspace/application/Demo.java")));
    }
    @Test public void sharedJavaRootsBelongToTheirDeclarerAndAmbiguousModelsAreRejected() throws Exception {
        JSONObject app=java("app","library"),library=module("library","Java");
        library.put("sources",new JSONArray().put(new JSONObject().put("sourceDirectories",
            new JSONArray().put(new JSONObject().put("directory","/workspace/shared-code")))));
        File source=new File("/workspace/shared-code/Api.java");
        IdeModuleContexts contexts=new IdeModuleContexts(model(app,library));
        assertEquals(":library",contexts.forJavaFile(source).path);
        app.getJSONArray("sources").getJSONObject(0).getJSONArray("sourceDirectories")
            .put(new JSONObject().put("directory","/workspace/shared-code"));
        try { new IdeModuleContexts(model(app,library)).forJavaFile(source);fail("Ambiguous module ownership accepted"); }
        catch(IOException expected){assertTrue(expected.getMessage().contains("multiple Gradle components"));}
    }
    @Test public void androidModelIncludesPlatformAarGeneratedAndProjectDependencies() throws Exception {
        JSONObject app = module("app", "Android").put("variant", "debug")
            .put("bootClasspaths", new JSONArray().put("/sdk/android.jar"))
            .put("sources", new JSONObject().put("sourceProvider", new JSONObject()
                .put("javaDirectories", new JSONArray().put("/workspace/app/src/main/java"))
                .put("resDirectories", new JSONArray().put("/workspace/app/src/main/res"))))
            .put("artifact", new JSONObject().put("mainArtifact", new JSONObject()
                .put("generatedSourceFolders", new JSONArray().put("/workspace/app/build/generated"))
                .put("classJars", new JSONArray().put("/workspace/app/build/R.jar"))))
            .put("libraries", new JSONObject()
                .put("aar", new JSONObject().put("type", "ANDROID_LIBRARY").put("dependencies", new JSONArray().put("aar"))
                    .put("androidLibraryData", new JSONObject().put("compileJarFiles", new JSONArray().put("/cache/aar/classes.jar"))))
                .put("project", new JSONObject().put("type", "PROJECT").put("projectInfo", new JSONObject().put("projectPath", ":library"))));
        JSONObject library = java("library", "app");
        IdeModuleContexts.Module context = new IdeModuleContexts(model(app,library)).modules.get(0);
        assertEquals("debug", context.variant);
        assertTrue(context.bootClasspaths.contains(new File("/sdk/android.jar")));
        assertTrue(context.sources.contains(new File("/workspace/app/build/generated")));
        assertTrue(context.classpaths.contains(new File("/workspace/app/build/R.jar")));
        assertTrue(context.classpaths.contains(new File("/cache/aar/classes.jar")));
        assertTrue(context.classpaths.contains(new File("/workspace/library/build/classes.jar")));
        assertTrue(context.resources.contains(new File("/workspace/app/src/main/res")));
        assertEquals(1, context.toJson().getJSONArray("dependencies").length());
    }
    @Test public void preExtensionCapturedAndroidModelRequiresResynchronization() throws Exception {
        assertOldCaptureRejected("/ide/android-gradle-model.json");
    }
    private void assertOldCaptureRejected(String resource) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (InputStream input = getClass().getResourceAsStream(resource)) {
            assertNotNull(input); byte[] buffer = new byte[4096]; int count;
            while ((count = input.read(buffer)) != -1) bytes.write(buffer, 0, count);
        }
        try { new IdeModuleContexts(new JSONObject(bytes.toString("UTF-8"))); fail("Main-only cache accepted"); }
        catch (IOException expected) { assertTrue(expected.getMessage().contains("synchronize project")); }
    }
    @Test public void dependencyCompileSdkDoesNotLeakIntoTheRequestingModulesPlatform() throws Exception {
        JSONObject app = module("app", "Android").put("bootClasspaths", new JSONArray().put("/sdk/android-34/android.jar"))
            .put("libraries", new JSONObject().put("dependency", new JSONObject().put("type", "PROJECT")
                .put("projectInfo", new JSONObject().put("projectPath", ":library"))));
        JSONObject dependency = module("library", "Android").put("bootClasspaths", new JSONArray().put("/sdk/android-35/android.jar"));
        IdeModuleContexts contexts = new IdeModuleContexts(model(app, dependency));
        assertEquals(Collections.singleton(new File("/sdk/android-34/android.jar")), contexts.modules.get(0).bootClasspaths);
        assertEquals(Collections.singleton(new File("/sdk/android-35/android.jar")), contexts.modules.get(1).bootClasspaths);
    }
    @Test public void preExtensionCapturedNativeModelRequiresResynchronization() throws Exception {
        assertOldCaptureRejected("/ide/native-gradle-model.json");
    }
    @Test public void selectedVariantSourcesResourcesAndTransitiveDependenciesStayInModelOrder() throws Exception {
        JSONObject app = module("app", "Android").put("variant", "freeRelease");
        app.getJSONArray("selectedSourceSets").put(new JSONObject()
            .put("javaDirectories", new JSONArray().put("/custom/free/java"))
            .put("kotlinDirectories", new JSONArray().put("/custom/free/kotlin"))
            .put("resDirectories", new JSONArray().put("/custom/free/res")));
        app.getJSONArray("selectedSourceSets").put(new JSONObject()
            .put("javaDirectories", new JSONArray().put("/custom/production/java"))
            .put("resDirectories", new JSONArray().put("/custom/production/res")));
        // Main-only metadata is deliberately inconsistent: selected providers are authoritative.
        app.put("sources", new JSONObject().put("sourceProvider", new JSONObject()
            .put("javaDirectories", new JSONArray().put("/wrong/src/debug/java"))));
        IdeModuleContexts.Module result = new IdeModuleContexts(model(app)).modules.get(0);
        assertEquals(Arrays.asList(new File("/workspace/app/src/main/java"), new File("/custom/free/java"),
            new File("/custom/free/kotlin"), new File("/custom/production/java")), new ArrayList<>(result.sources));
        assertEquals(Arrays.asList(new File("/workspace/app/src/main/res"), new File("/custom/free/res"),
            new File("/custom/production/res")), new ArrayList<>(result.resources));
    }
    @Test public void missingAndEmptyVariantProviderListsRejectOldOrMalformedModels() throws Exception {
        JSONObject app = module("app", "Android"); app.remove("selectedSourceSets");
        try { new IdeModuleContexts(model(app)); fail(); } catch (IOException expected) { }
        app.put("selectedSourceSets", new JSONArray());
        try { new IdeModuleContexts(model(app)); fail(); } catch (IOException expected) { }
    }
    @Test public void variantResourceIndexIncludesRegisteredGeneratedRootsWithTheirOwner() throws Exception {
        File generated = new File("/shared/generated/paidDebug");
        File dependencyOnly = new File("/cache/unused/res");
        JSONObject layers = new JSONObject().put("status", "ok").put("agp", "8.6.1").put("variant", "paidDebug")
            .put("layers", new JSONArray()
                .put(new JSONObject().put("dependency", true).put("roots", new JSONArray().put(dependencyOnly.getPath())))
                .put(new JSONObject().put("dependency", false).put("roots", new JSONArray().put(generated.getPath()))));
        JSONObject library = module("library", "Android").put("variant", "paidDebug").put("gradleResourceInputs", layers);
        library.getJSONObject("metadata").put("namespace", "example.library");
        JSONObject app = module("app", "Android").put("variant", "paidDebug")
            .put("libraries", new JSONObject().put("library", new JSONObject().put("type", "PROJECT")
                .put("projectInfo", new JSONObject().put("projectPath", ":library"))));
        JSONObject project = model(app, library);
        IdeModuleContexts contexts = new IdeModuleContexts(project);
        IdeModuleContexts.Module consumer = contexts.modules.get(0);
        assertTrue(consumer.resources.contains(generated));
        assertFalse(consumer.resources.contains(dependencyOnly));
        assertFalse(consumer.ownedResourceRoots.contains(generated));
        assertEquals(":library", contexts.forResourceFile(new File(generated, "values/generated.xml")).path);
        JSONObject namespaces = IdeResourcePackageInputs.completionNamespaces(new File("/workspace"),
            new File("/cache"), contexts, consumer, project);
        assertEquals("example.library", namespaces.getJSONObject("sourceRoots").getString(generated.getPath()));

        layers.put("variant", "paidRelease");
        assertFalse(new IdeModuleContexts(project).modules.get(0).resources.contains(generated));
    }
    @Test public void selectedTestFixturesHaveTheirOwnSourcesAndCompileVisibility() throws Exception {
        JSONObject app = module("app", "Android"), library = module("library", "Android").put("variant", "paidDebug");
        JSONObject other = module("other", "Android");
        JSONObject fixture = new JSONObject().put("status", "ok").put("variant", "paidDebug")
            .put("component", "paidDebugTestFixtures").put("buildType", "debug")
            .put("productFlavors", new JSONObject().put("tier", "paid"))
            .put("sources", new JSONArray().put("/custom/fixtures/java").put("/workspace/library/src/testFixturesPaidDebug/java"))
            .put("classpath", new JSONArray().put("/cache/fixture-private.jar"));
        library.put("gradleResourceInputs", new JSONObject().put("variant", "paidDebug").put("testFixtures", fixture));
        JSONObject edge = new JSONObject().put("projectPath", ":library").put("isTestFixtures", true).put("buildType", "debug")
            .put("productFlavors", new JSONObject().put("tier", "paid"));
        app.put("libraries", new JSONObject().put("fixture", new JSONObject().put("type", "PROJECT").put("projectInfo", edge)));
        other.put("libraries", new JSONObject().put("app", new JSONObject().put("type", "PROJECT")
            .put("projectInfo", new JSONObject().put("projectPath", ":app"))));

        IdeModuleContexts contexts = new IdeModuleContexts(model(app, library, other));
        File custom = new File("/custom/fixtures/java");
        File main = new File("/workspace/library/src/main/java");
        File fixturePrivate = new File("/cache/fixture-private.jar");
        assertTrue(contexts.modules.get(0).sources.contains(custom));
        assertFalse(contexts.modules.get(0).classpaths.contains(fixturePrivate));
        assertFalse(contexts.modules.get(1).sources.contains(custom));
        assertFalse(contexts.modules.get(2).sources.contains(custom));
        IdeModuleContexts.Module owner = contexts.forJavaFile(new File(custom, "Fixture.java"));
        assertEquals("paidDebugTestFixtures", owner.testFixturesComponent);
        assertTrue(owner.sources.contains(main));
        assertTrue(owner.classpaths.contains(fixturePrivate));
        assertSame(owner, contexts.forJavaFile(new File("/workspace/library/src/testFixturesPaidDebug/java/Paid.java")));
        assertSame(contexts.modules.get(1), contexts.forJavaFile(new File(main, "Library.java")));

        edge.put("productFlavors", new JSONObject().put("tier", "free"));
        try { new IdeModuleContexts(model(app, library)); fail("Wrong test fixtures variant accepted"); }
        catch (IOException expected) { assertTrue(expected.getMessage().contains("matching test fixtures variant")); }
        edge.put("productFlavors", new JSONObject().put("tier", "paid"));
        fixture.put("variant", "paidRelease");
        try { new IdeModuleContexts(model(app, library)); fail("Stale fixture export accepted"); }
        catch (IOException expected) { assertTrue(expected.getMessage().contains("matching test fixtures variant")); }
    }
    @Test public void resolvedDependencyBuildTypeAndFlavorsMustMatchItsSelectedSourceProviders() throws Exception {
        JSONObject app = module("app", "Android"), library = module("library", "Android");
        JSONObject resolved = new JSONObject().put("projectPath", ":library").put("buildType", "release")
            .put("productFlavors", new JSONObject().put("tier", "free"));
        app.put("libraries", new JSONObject().put("dependency", new JSONObject().put("type", "PROJECT").put("projectInfo", resolved)));
        library.getJSONArray("selectedSourceSets").put(new JSONObject().put("name", "debug"))
            .put(new JSONObject().put("name", "free"));
        try { new IdeModuleContexts(model(app, library)); fail("Wrong dependency build type accepted"); }
        catch (IOException expected) { assertTrue(expected.getMessage().contains("matching module variant")); }
        library.getJSONArray("selectedSourceSets").getJSONObject(1).put("name", "release");
        resolved.getJSONObject("productFlavors").put("tier", "paid");
        try { new IdeModuleContexts(model(app, library)); fail("Wrong dependency flavor accepted"); }
        catch (IOException expected) { assertTrue(expected.getMessage().contains("matching module variant")); }
        resolved.getJSONObject("productFlavors").put("tier", "free");
        assertEquals(Collections.singleton(":library"), new IdeModuleContexts(model(app, library)).modules.get(0).dependencies);
    }
    @Test public void projectTestFixturesAreNotSilentlyAnalyzedAsMainSources() throws Exception {
        JSONObject app = module("app", "Android"), library = module("library", "Android");
        app.put("libraries", new JSONObject().put("dependency", new JSONObject().put("type", "PROJECT")
            .put("projectInfo", new JSONObject().put("projectPath", ":library").put("isTestFixtures", true))));
        try { new IdeModuleContexts(model(app, library)); fail("Test fixtures were treated as main"); }
        catch (IOException expected) { assertTrue(expected.getMessage().contains("test fixtures")); }
    }
    @Test public void missingModulesAndAmbiguousPathsFailInsteadOfInventingClasspath() throws Exception {
        try { new IdeModuleContexts(model(java("app", "missing"))); fail(); } catch (IOException expected) { }
        JSONObject a = module("app", "Java");
        try { new IdeModuleContexts(model(a,a)); fail(); } catch (IOException expected) { }
        a.getJSONObject("metadata").put("classesJar", "relative.jar");
        try { new IdeModuleContexts(model(a)); fail(); } catch (IOException expected) { }
    }
    @Test public void sourceAttachmentsFollowCompileDependenciesAndAarCompileJars() throws Exception {
        JSONObject app=java("app","library"), library=module("library","Java");
        app.getJSONArray("dependencies").put(new JSONObject().put("scope","COMPILE").put("jarFile","/cache/api.jar").put("sources","/cache/api-sources.jar"))
            .put(new JSONObject().put("scope","RUNTIME").put("jarFile","/cache/unused.jar").put("sources","/cache/unused-sources.jar"));
        library.put("dependencies",new JSONArray().put(new JSONObject().put("scope","COMPILE").put("jarFile","/cache/transitive.jar").put("sources","/cache/transitive-sources.jar")));
        IdeModuleContexts.Module context=new IdeModuleContexts(model(app,library)).modules.get(0);
        assertEquals(2,context.sourceAttachments.size());assertEquals(new File("/cache/api-sources.jar"),context.sourceAttachments.get(new File("/cache/api.jar")));
        assertEquals(2,context.toJson().getJSONArray("sourceAttachments").length());
        JSONObject android=module("android","Android").put("libraries",new JSONObject()
            .put("aar",new JSONObject().put("type","ANDROID_LIBRARY").put("srcJar","/cache/aar-sources.jar")
                .put("androidLibraryData",new JSONObject().put("compileJarFiles",new JSONArray().put("/cache/aar/classes.jar").put("/cache/aar/libs/api.jar"))))
            .put("jar",new JSONObject().put("type","JAVA_LIBRARY").put("artifact","/cache/java.jar").put("srcJar","/cache/java-sources.jar")));
        context=new IdeModuleContexts(model(android)).modules.get(0);assertEquals(3,context.sourceAttachments.size());
        assertEquals(new File("/cache/aar-sources.jar"),context.sourceAttachments.get(new File("/cache/aar/classes.jar")));
        assertEquals(new File("/cache/java-sources.jar"),context.sourceAttachments.get(new File("/cache/java.jar")));
    }
    @Test public void absentSourceAttachmentIsOptionalAndConflictingAttachmentsFail() throws Exception {
        JSONObject app=module("app","Java");app.put("dependencies",new JSONArray().put(new JSONObject().put("scope","COMPILE").put("jarFile","/cache/api.jar").put("sources",JSONObject.NULL)));
        assertTrue(new IdeModuleContexts(model(app)).modules.get(0).sourceAttachments.isEmpty());
        app.getJSONArray("dependencies").getJSONObject(0).put("sources","/cache/one.jar");
        app.getJSONArray("dependencies").put(new JSONObject().put("scope","COMPILE").put("jarFile","/cache/api.jar").put("sources","/cache/two.jar"));
        try {new IdeModuleContexts(model(app));fail();}catch(IOException expected){assertTrue(expected.getMessage().contains("Conflicting"));}
    }

    @Test public void sourceDiscoveryAttachesOnlyTheCompiledSdkAndMainAarJar() throws Exception {
        File root = temporary.newFolder().getCanonicalFile();
        File sdk34 = create(root, "sdk/platforms/android-34/android.jar");
        File sdk35 = new File(root, "sdk/sources/android-35");
        assertTrue(sdk35.mkdirs());
        File artifact = create(root, "repo/com/example/mylib/1.2/mylib-1.2.aar");
        File sources = create(root, "repo/com/example/mylib/1.2/mylib-1.2-sources.jar");
        File compile = create(root, "transforms/mylib-api.jar");
        File embedded = create(root, "transforms/libs/embedded.jar");
        JSONObject application = module("sdkApp", "Android").put("bootClasspaths", new JSONArray().put(sdk34.getPath()))
            .put("libraries", new JSONObject().put("mylib", new JSONObject().put("type", 1).put("artifact", artifact.getPath())
                .put("libraryInfo", coordinates("mylib", "1.2"))
                .put("androidLibraryData", new JSONObject().put("compileJarFiles",
                    new JSONArray().put(compile.getPath()).put(embedded.getPath())))));
        JSONObject project = model(application);
        IdeModuleContexts.Module selected = new IdeModuleContexts(project).modules.get(0);
        File cache = new File(root, "gradle");
        JSONArray before = IdeJavaSourceAttachments.resolve(selected, project, cache);
        assertEquals(1, before.length());
        assertEquals(compile.getPath(), before.getJSONObject(0).getString("binary"));
        assertEquals(sources.getPath(), before.getJSONObject(0).getString("sources"));
        File sdkSources = new File(root, "sdk/sources/android-34");
        assertTrue(sdkSources.mkdir());
        JSONArray after = IdeJavaSourceAttachments.resolve(selected, project, cache);
        assertEquals(2, after.length());
        assertEquals(sdk34.getPath(), after.getJSONObject(0).getString("binary"));
        assertEquals(sdkSources.getPath(), after.getJSONObject(0).getString("sources"));
    }

    @Test public void sourceDiscoveryRequiresExactGradleCoordinatesAndUniqueCacheEntry() throws Exception {
        File cache = temporary.newFolder().getCanonicalFile();
        String coordinate = "modules-2/files-2.1/com.example/mylib/1.2/";
        File artifact = create(cache, coordinate + String.join("", Collections.nCopies(40, "1")) + "/mylib-1.2.jar");
        File sources = create(cache, coordinate + String.join("", Collections.nCopies(40, "2")) + "/mylib-1.2-sources.jar");
        JSONObject library = new JSONObject().put("type", 2).put("artifact", artifact.getPath())
            .put("libraryInfo", coordinates("mylib", "1.2"));
        JSONObject project = model(module("cacheApp", "Android").put("libraries", new JSONObject().put("mylib", library)));
        IdeModuleContexts.Module selected = new IdeModuleContexts(project).modules.get(0);
        JSONArray unique = IdeJavaSourceAttachments.resolve(selected, project, cache);
        assertEquals(1, unique.length());
        assertEquals(sources.getPath(), unique.getJSONObject(0).getString("sources"));
        create(cache, coordinate + String.join("", Collections.nCopies(40, "3")) + "/mylib-1.2-sources.jar");
        assertEquals(0, IdeJavaSourceAttachments.resolve(selected, project, cache).length());
        library.put("srcJar", sources.getPath());
        selected = new IdeModuleContexts(project).modules.get(0);
        JSONArray explicit = IdeJavaSourceAttachments.resolve(selected, project, cache);
        assertEquals(1, explicit.length());
        assertEquals(sources.getPath(), explicit.getJSONObject(0).getString("sources"));
    }

    @Test public void extendedSdkPrefersExactSourcesAndAttachesOptionalBootJars() throws Exception {
        File root = temporary.newFolder().getCanonicalFile();
        File platform = create(root, "sdk/platforms/android-34-ext8/android.jar");
        File optional = create(root, "sdk/platforms/android-34-ext8/optional/org.apache.http.legacy.jar");
        File unrelated = create(root, "sdk/platforms/android-33/android.jar");
        File base = new File(root, "sdk/sources/android-34");
        assertTrue(base.mkdirs());
        JSONObject project = model(module("extApp", "Android").put("bootClasspaths",
            new JSONArray().put(platform.getPath()).put(optional.getPath()).put(unrelated.getPath())));
        IdeModuleContexts.Module selected = new IdeModuleContexts(project).modules.get(0);
        File cache = new File(root, "gradle");
        JSONArray fallback = IdeJavaSourceAttachments.resolve(selected, project, cache);
        assertEquals(2, fallback.length());
        for (int i = 0; i < fallback.length(); i++) assertEquals(base.getPath(), fallback.getJSONObject(i).getString("sources"));
        File exact = new File(root, "sdk/sources/android-34-ext8");
        assertTrue(exact.mkdir());
        JSONArray available = IdeJavaSourceAttachments.resolve(selected, project, cache);
        assertEquals(2, available.length());
        for (int i = 0; i < available.length(); i++) assertEquals(exact.getPath(), available.getJSONObject(i).getString("sources"));
    }

    @Test public void minorSdkUsesTheExactPlatformSources() throws Exception {
        File root = temporary.newFolder().getCanonicalFile();
        File platform = create(root, "sdk/platforms/android-36.1/android.jar");
        File optional = create(root, "sdk/platforms/android-36.1/optional/android.test.mock.jar");
        assertTrue(new File(root, "sdk/sources/android-36").mkdirs());
        JSONObject project = model(module("minorSdk", "Android").put("bootClasspaths",
            new JSONArray().put(platform.getPath()).put(optional.getPath())));
        IdeModuleContexts.Module selected = new IdeModuleContexts(project).modules.get(0);
        File cache = new File(root, "gradle");
        assertEquals(0, IdeJavaSourceAttachments.resolve(selected, project, cache).length());

        File exact = new File(root, "sdk/sources/android-36.1");
        assertTrue(exact.mkdir());
        JSONArray attachments = IdeJavaSourceAttachments.resolve(selected, project, cache);
        assertEquals(2, attachments.length());
        assertEquals(platform.getPath(), attachments.getJSONObject(0).getString("binary"));
        assertEquals(optional.getPath(), attachments.getJSONObject(1).getString("binary"));
        for (int i = 0; i < attachments.length(); i++)
            assertEquals(exact.getPath(), attachments.getJSONObject(i).getString("sources"));
    }

    @Test public void sdkArchivesMatchTheExactPlatformOrItsExtensionBase() throws Exception {
        File root = temporary.newFolder().getCanonicalFile();
        File platform = create(root, "sdk/platforms/android-34-ext12/android.jar");
        File optional = create(root, "sdk/platforms/android-34-ext12/optional/android.test.mock.jar");
        create(root, "sdk/sources/android-35.zip");
        JSONObject project = model(module("archivedSdk", "Android").put("bootClasspaths",
            new JSONArray().put(platform.getPath()).put(optional.getPath())));
        IdeModuleContexts.Module selected = new IdeModuleContexts(project).modules.get(0);
        File cache = new File(root, "gradle");
        assertEquals(0, IdeJavaSourceAttachments.resolve(selected, project, cache).length());

        File base = create(root, "sdk/sources/android-34.zip");
        JSONArray baseAttachments = IdeJavaSourceAttachments.resolve(selected, project, cache);
        assertEquals(2, baseAttachments.length());
        for (int i = 0; i < baseAttachments.length(); i++)
            assertEquals(base.getPath(), baseAttachments.getJSONObject(i).getString("sources"));

        assertTrue(new File(root, "sdk/sources/android-34").mkdir());
        assertEquals(base.getPath(), IdeJavaSourceAttachments.resolve(selected, project, cache)
            .getJSONObject(0).getString("sources"));
        File exact = create(root, "sdk/sources/android-34-ext12.zip");
        JSONArray exactAttachments = IdeJavaSourceAttachments.resolve(selected, project, cache);
        assertEquals(2, exactAttachments.length());
        for (int i = 0; i < exactAttachments.length(); i++)
            assertEquals(exact.getPath(), exactAttachments.getJSONObject(i).getString("sources"));
    }

    @Test public void classifiedArtifactsAndTestFixturesRequireTheirOwnSourceJar() throws Exception {
        File root = temporary.newFolder().getCanonicalFile();
        String repo = "repo/com/example/mylib/1.2/";
        File aar = create(root, repo + "mylib-1.2-paidDebug.aar");
        File fixture = create(root, repo + "mylib-1.2-test-fixtures.jar");
        create(root, repo + "mylib-1.2-sources.jar");
        File classes = create(root, "transforms/jars/classes.jar");
        File api = create(root, "transforms/jetified-mylib-1.2-paidDebug-api.jar");
        File bundled = create(root, "transforms/libs/classes.jar");
        JSONObject project = model(module("classifiedApp", "Android").put("libraries", new JSONObject()
            .put("variant", new JSONObject().put("type", 1).put("artifact", aar.getPath()).put("libraryInfo", coordinates("mylib", "1.2"))
                .put("androidLibraryData", new JSONObject().put("compileJarFiles",
                    new JSONArray().put(classes.getPath()).put(api.getPath()).put(bundled.getPath()))))
            .put("fixture", new JSONObject().put("type", 2).put("artifact", fixture.getPath())
                .put("libraryInfo", coordinates("mylib", "1.2").put("isTestFixtures", true)))));
        IdeModuleContexts.Module selected = new IdeModuleContexts(project).modules.get(0);
        File cache = new File(root, "gradle");
        assertEquals(0, IdeJavaSourceAttachments.resolve(selected, project, cache).length());
        File variantSources = create(root, repo + "mylib-1.2-paidDebug-sources.jar");
        File fixtureSources = create(root, repo + "mylib-1.2-test-fixtures-sources.jar");
        JSONArray found = IdeJavaSourceAttachments.resolve(selected, project, cache);
        Map<String, String> paths = new HashMap<>();
        for (int i = 0; i < found.length(); i++)
            paths.put(found.getJSONObject(i).getString("binary"), found.getJSONObject(i).getString("sources"));
        assertEquals(3, paths.size());
        assertEquals(variantSources.getPath(), paths.get(classes.getPath()));
        assertEquals(variantSources.getPath(), paths.get(api.getPath()));
        assertEquals(fixtureSources.getPath(), paths.get(fixture.getPath()));
        assertFalse(paths.containsKey(bundled.getPath()));
    }

    private static JSONObject coordinates(String name, String version) throws JSONException {
        return new JSONObject().put("group", "com.example").put("name", name).put("version", version);
    }

    private static File create(File root, String path) throws IOException {
        File file = new File(root, path);
        if (!file.getParentFile().isDirectory() && !file.getParentFile().mkdirs()) throw new IOException("Could not create fixture root");
        if (!file.createNewFile()) throw new IOException("Fixture already exists");
        return file;
    }

    @Test public void actualAgpExternalDependencyCaptureRetainsClasspathWithNumericEnum() throws Exception {
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(InputStream input=getClass().getResourceAsStream("/ide/dependency-android-gradle-model.json")) {
            assertNotNull(input);byte[] buffer=new byte[4096];int n;while((n=input.read(buffer))!=-1)bytes.write(buffer,0,n);
        }
        JSONObject model=new JSONObject(bytes.toString("UTF-8"));IdeModuleContexts contexts=new IdeModuleContexts(model);
        JSONObject android=null;for(int n=0;n<model.getJSONArray("modules").length();n++) {
            JSONObject candidate=model.getJSONArray("modules").getJSONObject(n);if("Android".equals(candidate.optString("type")))android=candidate;
        }
        assertNotNull(android);
        IdeModuleContexts.Module module=contexts.forFile(new File(android.getJSONObject("metadata").getString("projectDir"),"src/main/java/test/dependency/model/Probe.java"));
        assertNotNull(module);
        JSONObject libraries=android.getJSONObject("libraries"),library=libraries.getJSONObject(libraries.keys().next());
        assertEquals(2,library.getInt("type"));assertTrue(module.classpaths.contains(new File(library.getString("artifact"))));
        assertTrue(module.sourceAttachments.isEmpty());assertEquals(":app",module.path);
    }
    @Test public void pinnedAgpLibraryEnumsSupportProjectsAarsJarsAndRelocatedGraphs() throws Exception {
        JSONObject app=module("app","Android"),library=module("library","Java");
        app.put("libraries",new JSONObject()
            .put("project",new JSONObject().put("type",0).put("projectInfo",new JSONObject().put("projectPath",":library")))
            .put("aar",new JSONObject().put("type",1).put("androidLibraryData",new JSONObject().put("compileJarFiles",new JSONArray().put("/cache/aar.jar"))))
            .put("jar",new JSONObject().put("type",2).put("artifact","/cache/api.jar"))
            .put("relocated",new JSONObject().put("type",3).put("dependencies",new JSONArray().put("jar")))
            .put("platform",new JSONObject().put("type",4).put("dependencies",new JSONArray().put("aar"))));
        IdeModuleContexts.Module result=new IdeModuleContexts(model(app,library)).modules.get(0);
        assertTrue(result.classpaths.contains(new File("/cache/api.jar")));assertTrue(result.classpaths.contains(new File("/cache/aar.jar")));
        assertTrue(result.dependencies.contains(":library"));
        for(Object invalid:Arrays.asList(-1,5,1.5,"2","unknown",true,JSONObject.NULL)) {
            try{IdeModuleContexts.libraryType(invalid);fail(String.valueOf(invalid));}catch(IOException expected){}
        }
    }

}
