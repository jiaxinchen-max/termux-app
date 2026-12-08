package com.termux.ui.ide;

import org.junit.Test;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;

public class IdeToolingModelTest {
    @Test(timeout = 120000) public void originalAndroidModelHonorsSelectedReleaseVariant() throws Exception {
        Path project = Files.createTempDirectory("ide-variant-test-");
        try {
            androidProject(project, "");
            JSONObject model = androidModel(project, "release");
            IdeGradleTargets targets = new IdeGradleTargets(model);
            assertEquals("release", targets.selections().getString(":"));
            targets.requireTask(":assembleRelease", true); targets.requireTask(":tasks", false);
            assertEquals(2, targets.variants.size());
            IdeModuleContexts.Module context = new IdeModuleContexts(model).modules.get(0);
            assertEquals("release", context.variant);
            assertTrue(context.sources.contains(project.resolve("src/release/java").toFile().getCanonicalFile()));
            assertFalse(context.sources.contains(project.resolve("src/debug/java").toFile().getCanonicalFile()));
        } finally { remove(project); }
    }
    @Test(timeout = 240000) public void actualAgpMultiFlavorModelsUseCustomizedSelectedProvidersAndExcludeTests() throws Exception {
        Path project = Files.createTempDirectory("ide-flavor-test-");
        try {
            androidProject(project, "flavorDimensions 'tier', 'api'\nproductFlavors { free { dimension 'tier' }; paid { dimension 'tier' }; legacy { dimension 'api' }; modern { dimension 'api' } }\n"
                + "sourceSets { main { java.setSrcDirs(['actual/shared/code']); res.setSrcDirs(['actual/shared/resources']) }; "
                + "free { java.setSrcDirs(['actual/free/code']) }; paid { java.setSrcDirs(['actual/paid/code']) }; "
                + "modern { res.setSrcDirs(['actual/modern/resources']) }; legacy { res.setSrcDirs(['actual/legacy/resources']) }; "
                + "debug { java.setSrcDirs(['actual/development/code']) }; release { java.setSrcDirs(['actual/production/code']) }; "
                + "freeModern { java.setSrcDirs(['actual/combined/code']) }; freeModernDebug { res.setSrcDirs(['actual/developmentVariant/resources']) }; "
                + "paidLegacyRelease { res.setSrcDirs(['actual/productionVariant/resources']) }; "
                + "androidTest { java.setSrcDirs(['actual/TEST_ONLY/code']) }; test { java.setSrcDirs(['actual/UNIT_TEST_ONLY/code']) } }\n");
            JSONObject debug = androidModel(project, "freeModernDebug");
            IdeModuleContexts.Module a = new IdeModuleContexts(debug).modules.get(0);
            assertTrue(a.sources.toString(), a.sources.contains(project.resolve("actual/shared/code").toFile().getCanonicalFile()));
            assertTrue(a.sources.toString(), a.sources.contains(project.resolve("actual/free/code").toFile().getCanonicalFile()));
            assertTrue(a.sources.toString(), a.sources.contains(project.resolve("actual/combined/code").toFile().getCanonicalFile()));
            assertTrue(a.sources.toString(), a.sources.contains(project.resolve("actual/development/code").toFile().getCanonicalFile()));
            assertTrue(a.resources.toString(), a.resources.contains(project.resolve("actual/developmentVariant/resources").toFile().getCanonicalFile()));
            assertTrue(a.resources.toString(), a.resources.contains(project.resolve("actual/modern/resources").toFile().getCanonicalFile()));
            assertFalse(a.sources.toString(), a.sources.contains(project.resolve("actual/paid/code").toFile().getCanonicalFile()));
            // AGP may retain default Java paths in kotlinDirectories even after java.setSrcDirs.
            // The wire model, including its flavor overlay order, remains authoritative.
            JSONArray providers = debug.getJSONArray("modules").getJSONObject(0).getJSONArray("selectedSourceSets");
            List<String> providerNames = new ArrayList<>();
            for (int i = 0; i < providers.length(); i++) {
                JSONObject provider = providers.getJSONObject(i);
                if (!provider.optBoolean("ideGeneratedResources")) providerNames.add(provider.getString("name"));
            }
            assertEquals(Arrays.asList("main", "modern", "free", "freeModern", "debug", "freeModernDebug"), providerNames);
            System.out.println("Actual AGP selected source providers: " + providers);
            assertFalse(a.sources.toString(), a.sources.stream().anyMatch(f -> f.getPath().contains("TEST_ONLY")));
            JSONObject release = androidModel(project, "paidLegacyRelease");
            IdeModuleContexts.Module b = new IdeModuleContexts(release).modules.get(0);
            assertTrue(b.sources.toString(), b.sources.contains(project.resolve("actual/production/code").toFile().getCanonicalFile()));
            assertTrue(b.sources.toString(), b.sources.contains(project.resolve("actual/paid/code").toFile().getCanonicalFile()));
            assertTrue(b.resources.toString(), b.resources.contains(project.resolve("actual/productionVariant/resources").toFile().getCanonicalFile()));
            assertTrue(b.resources.toString(), b.resources.contains(project.resolve("actual/legacy/resources").toFile().getCanonicalFile()));
            assertFalse(b.sources.toString(), b.sources.contains(project.resolve("actual/combined/code").toFile().getCanonicalFile()));
            assertFalse(b.sources.toString(), b.sources.contains(project.resolve("actual/development/code").toFile().getCanonicalFile()));
            assertFalse(b.sources.toString(), b.sources.stream().anyMatch(f -> f.getPath().contains("TEST_ONLY")));
        } finally { remove(project); }
    }
    @Test(timeout = 180000) public void linuxJavaSyncFeedsRealJvmCompletionsWithoutAndroidSdk() throws Exception {
        Path project = Files.createTempDirectory("ide-linux-java-sync-");
        try {
            write(project.resolve("settings.gradle"), "rootProject.name='java-sync'\ninclude ':app', ':library'\n");
            write(project.resolve("build.gradle"), "allprojects { plugins.withType(JavaPlugin) { java { sourceCompatibility=JavaVersion.VERSION_17; targetCompatibility=JavaVersion.VERSION_17 } } }\n");
            write(project.resolve("app/build.gradle"), "plugins { id 'application' }\nsourceSets.main.java.setSrcDirs(['code'])\ndependencies { implementation project(':library'); implementation files('libs/api.jar') }\n");
            write(project.resolve("library/build.gradle"), "plugins { id 'java-library' }\nsourceSets.main.java.setSrcDirs(['../shared-code'])\n");
            Path source=project.resolve("app/code/demo/Main.java"), helper=project.resolve("shared-code/lib/Helper.java");
            write(source, "package demo; class Main {}\n");
            write(helper, "package lib; public class Helper { public static int onDisk; }\n");
            Path api=project.resolve("external/ext/Api.java"), classes=project.resolve("external/classes");
            write(api,"package ext; public class Api { public static int dependencyValue; }\n"); Files.createDirectories(classes);
            Process javac=new ProcessBuilder(new File(System.getProperty("java.home"),"bin/javac").getPath(),"--release","17","-d",classes.toString(),api.toString()).inheritIO().start();
            assertTrue(javac.waitFor(20,TimeUnit.SECONDS));assertEquals(0,javac.exitValue());
            Path jar=project.resolve("app/libs/api.jar");Files.createDirectories(jar.getParent());
            try(java.util.jar.JarOutputStream out=new java.util.jar.JarOutputStream(Files.newOutputStream(jar))) {
                out.putNextEntry(new java.util.jar.JarEntry("ext/Api.class"));Files.copy(classes.resolve("ext/Api.class"),out);out.closeEntry();
            }
            JSONObject model=androidModel(project,null,null,null);
            IdeModuleContexts contexts=new IdeModuleContexts(model);
            IdeModuleContexts.Module app=contexts.forJavaFile(source.toFile()), library=contexts.forJavaFile(helper.toFile());
            assertEquals("Java",app.type);assertEquals(":app",app.path);assertEquals(":library",library.path);
            assertEquals("17",app.sourceVersion);assertTrue(app.bootClasspaths.isEmpty());
            assertTrue(app.classpaths.toString(),app.classpaths.contains(jar.toFile().getCanonicalFile()));
            assertTrue(app.dependencies.contains(":library"));
            assertTrue(app.sources.contains(project.resolve("shared-code").toFile().getCanonicalFile()));
            Process child=new ProcessBuilder(new File(System.getProperty("java.home"),"bin/java").getPath(),"-jar",System.getProperty("ide.java.jar"))
                .redirectError(project.resolve("language-stderr.log").toFile()).start();
            try(IdeToolingRpc rpc=new IdeToolingRpc(child.getInputStream(),child.getOutputStream(),new IdeToolingRpc.Client(){
                public Object request(String m,Object p)throws Exception{throw new IOException(m);}
                public void notification(String m,Object p){}
            })) {
                JSONObject params=new JSONObject().put("module",app.toJson()).put("file",source.toFile().getCanonicalPath())
                    .put("version",1).put("projectIdentity","java-sync")
                    .put("documents",new JSONArray().put(new JSONObject().put("file",helper.toFile().getCanonicalPath())
                        .put("text","package lib; public class Helper { public static int unsavedMember; }")));
                for(String[] query:new String[][]{{"lib.Helper.","unsavedMember"},{"ext.Api.","dependencyValue"},{"new String().sub","substring"}}) {
                    String prefix="package demo; class Main { void run(){ "+query[0];
                    params.put("text",prefix+"; } }").put("offset",prefix.length());
                    JSONArray rows=((JSONObject)rpc.call("language/complete",params,30)).getJSONArray("completions");
                    boolean found=false;for(int i=0;i<rows.length();i++)found|=query[1].equals(rows.getJSONObject(i).getString("name"));
                    assertTrue(query[1]+" absent: "+rows,found);
                }
            } finally { child.destroy();if(!child.waitFor(3,TimeUnit.SECONDS))child.destroyForcibly(); }
        } finally { remove(project); }
    }

    private static void androidProject(Path project, String configuration) throws Exception {
        write(project.resolve("settings.gradle"), "rootProject.name='variant-test'\n");
        write(project.resolve("build.gradle"), "buildscript { repositories { maven { url 'https://maven.aliyun.com/repository/public/' }; maven { url 'https://maven.aliyun.com/repository/google/' }; google(); mavenCentral() }; dependencies { classpath 'com.android.tools.build:gradle:8.6.1' } }\n"
            + "apply plugin: 'com.android.application'\nandroid { namespace 'test.variant'; compileSdk 34; defaultConfig { applicationId 'test.variant'; minSdk 21 }; " + configuration + " }\n");
        Properties sdk = new Properties(); sdk.setProperty("sdk.dir", System.getProperty("ide.android.sdk"));
        try (OutputStream out = Files.newOutputStream(project.resolve("local.properties"))) { sdk.store(out, null); }
        write(project.resolve("gradle.properties"), "org.gradle.jvmargs=-Xmx768m\norg.gradle.workers.max=2\n");
    }
    private static JSONObject androidModel(Path project, String variant) throws Exception {
        return androidModel(project, new JSONObject().put(":", variant), null, null);
    }

    private static JSONObject androidModel(Path project, JSONObject selections, File configuration, File resources) throws Exception {
        StringBuffer messages = new StringBuffer();
        String distribution = configuration == null ? System.getProperty("ide.tooling.gradle")
            : System.getProperty("ide.tooling.matrix.gradle", System.getProperty("ide.tooling.gradle"));
        ProcessBuilder worker = new ProcessBuilder(new File(System.getProperty("java.home"), "bin/java").getPath(),
            "-jar", System.getProperty("ide.tooling.jar")).redirectError(project.resolve("tooling-stderr.log").toFile());
        String userHome = System.getProperty("ide.tooling.matrix.userHome");
        if (configuration != null && userHome != null) worker.environment().put("GRADLE_USER_HOME", userHome);
        if (selections == null) {
            worker.environment().remove("ANDROID_HOME");worker.environment().remove("ANDROID_SDK_ROOT");
        }
        Process process = worker.start();
        try (IdeToolingRpc rpc = new IdeToolingRpc(process.getInputStream(), process.getOutputStream(), new IdeToolingRpc.Client() {
            public Object request(String method, Object params) throws Exception {
                if (method.equals("client/getBuildArguments")) {
                    JSONArray args = new JSONArray().put("--offline").put("--max-workers=2").put("--no-watch-fs");
                    if (configuration != null) args.put("--init-script").put(configuration.getPath());
                    if (resources != null) args.put("--init-script").put(resources.getPath());
                    return args;
                }
                if (method.equals("client/checkGradleWrapperAvailability")) return new JSONObject().put("isAvailable", true);
                throw new IOException(method);
            }
            public void notification(String method, Object params) { messages.append(method).append(": ").append(params).append('\n'); }
        })) {
            try {
                JSONObject params = new JSONObject().put("directory", project.toString())
                    .put("gradleDistribution", new JSONObject().put("type", "GRADLE_INSTALLATION").put("value", distribution));
                if (selections != null) params.put("androidParams", new JSONObject().put("variantSelections", selections));
                JSONObject result = (JSONObject) rpc.call("server/initialize", params, 90);
                assertTrue(result + "\n" + messages, result.getBoolean("isSuccessful"));
                return IdeToolingModel.read((m, p) -> rpc.call(m, p, 10), project.toString());
            } finally { try { rpc.call("server/shutdown", null, 3); } catch (Exception ignored) { } }
        } finally {
            if (!process.waitFor(5, TimeUnit.SECONDS)) { process.destroy(); if (!process.waitFor(3, TimeUnit.SECONDS)) process.destroyForcibly(); }
        }
    }

    @Test(timeout = 300000) public void selectedModelAndResourcesAgreeAcrossTwoFlavorDimensions() throws Exception {
        Path fixture = Files.createTempDirectory("ide-model-matrix-").toRealPath();
        Path project = fixture.resolve("project");
        Path configuration = fixture.resolve("direct-source.conf");
        String agp = System.getProperty("ide.tooling.matrix.agp", "8.6.1");
        try {
            String repositories = "maven { url 'https://maven.aliyun.com/repository/public/' }; "
                + "maven { url 'https://maven.aliyun.com/repository/google/' }; google(); mavenCentral()";
            write(project.resolve("settings.gradle"), "rootProject.name='model-matrix'\ninclude ':app', ':library'\n");
            write(project.resolve("build.gradle"), "buildscript { repositories { " + repositories
                + " }; dependencies { classpath 'com.android.tools.build:gradle:" + agp + "' } }\n");
            Properties sdk = new Properties(); sdk.setProperty("sdk.dir", System.getProperty("ide.android.sdk"));
            try (OutputStream stream = Files.newOutputStream(project.resolve("local.properties"))) { sdk.store(stream, null); }
            write(project.resolve("gradle.properties"), "org.gradle.jvmargs=-Xmx768m\norg.gradle.workers.max=2\n");
            write(configuration, "selected/debug-code");
            write(project.resolve("app/build.gradle"), "apply plugin: 'com.android.application'\n"
                + "def root = new File(rootDir.parentFile, 'direct-source.conf').text.trim()\n"
                + "android { namespace 'test.matrix.app'; compileSdk 34; defaultConfig { applicationId 'test.matrix.app'; minSdk 24 }; "
                + "flavorDimensions 'tier', 'generation'; productFlavors { free { dimension 'tier'; applicationIdSuffix '.free' }; "
                + "paid { dimension 'tier'; applicationIdSuffix '.paid' }; legacy { dimension 'generation' }; modern { dimension 'generation' } }; "
                + "sourceSets { freeModernDebug.java.srcDirs = [root]; paidLegacyRelease.java.srcDirs = ['selected/release-code'] } }\n"
                + "dependencies { implementation project(':library') }\n"
                + "abstract class MatrixResources extends DefaultTask { @OutputDirectory abstract DirectoryProperty getOutputDir() }\n"
                + "androidComponents.onVariants(androidComponents.selector().withName('freeModernDebug')) { variant ->\n"
                + "    def generated = tasks.register('generateMatrixResources', MatrixResources)\n"
                + "    variant.sources.res.addGeneratedSourceDirectory(generated, { it.outputDir })\n}\n");
            write(project.resolve("library/build.gradle"), "apply plugin: 'com.android.library'\n"
                + "android { namespace 'test.matrix.library'; compileSdk 34; defaultConfig { minSdk 24 }; flavorDimensions 'tier'; "
                + "productFlavors { free { dimension 'tier' }; paid { dimension 'tier' } } }\n");
            write(project.resolve("app/src/main/AndroidManifest.xml"), "<manifest><application/></manifest>");
            write(project.resolve("library/src/main/AndroidManifest.xml"), "<manifest/>");
            for (String module : Arrays.asList("app", "library")) {
                for (String flavor : Arrays.asList("free", "paid"))
                    write(project.resolve(module + "/src/" + flavor + "/res/values/flavor.xml"),
                        "<resources><string name=\"flavor_name\">" + flavor + "</string></resources>");
            }
            String observer = asset("configuration-inputs.gradle"), resourceObserver = asset("resource-inputs.gradle");
            for (boolean free : new boolean[] {true, false}) {
                String appVariant = free ? "freeModernDebug" : "paidLegacyRelease";
                String libraryVariant = free ? "freeDebug" : "paidRelease";
                Path job = Files.createDirectory(fixture.resolve(appVariant));
                JSONObject selections = new JSONObject().put(":app", appVariant).put(":library", libraryVariant);
                JSONObject model = androidModel(project, selections,
                    IdeGradleConfiguration.prepare(job.toFile(), project.toFile(), observer),
                    IdeGradleResourceInputs.prepare(job.toFile(), project.toFile(), selections, resourceObserver));
                IdeGradleResourceInputs.attach(model, job.toFile());
                IdeGradleTargets targets = new IdeGradleTargets(model);
                assertEquals(appVariant, targets.selections().getString(":app"));
                assertEquals(libraryVariant, targets.selections().getString(":library"));
                targets.requireTask(":app:assemble" + Character.toUpperCase(appVariant.charAt(0)) + appVariant.substring(1), true);
                IdeModuleContexts.Module app = new IdeModuleContexts(model).modules.stream()
                    .filter(module -> module.path.equals(":app")).findFirst().orElseThrow(AssertionError::new);
                assertTrue(app.dependencies.toString(), app.dependencies.contains(":library"));
                assertEquals("test.matrix.app." + (free ? "free" : "paid"), targets.variants.stream()
                    .filter(variant -> variant.module.equals(":app") && variant.selected).findFirst().orElseThrow(AssertionError::new).applicationId);
                File selected = project.resolve("app/selected/" + (free ? "debug-code" : "release-code")).toFile();
                File excluded = project.resolve("app/selected/" + (free ? "release-code" : "debug-code")).toFile();
                assertTrue(app.sources.toString(), app.sources.contains(selected));
                assertFalse(app.sources.toString(), app.sources.contains(excluded));
                JSONObject inputs = module(model, ":app").getJSONObject("gradleResourceInputs");
                assertEquals(inputs.toString(), "ok", inputs.getString("status"));
                assertEquals(inputs.toString(), "ok", inputs.getJSONObject("manifestInput").getString("status"));
                assertEquals(inputs.toString(), "ok", inputs.getJSONObject("manifestSources").getString("status"));
                assertEquals(appVariant, inputs.getJSONObject("linkedResourceIds").getString("variant"));
                assertTrue(inputs.getJSONArray("layers").toString().contains("\":library\""));
                assertEquals(free, inputs.getJSONArray("layers").toString().contains("generateMatrixResources"));
                JSONObject library = module(model, ":library").getJSONObject("gradleResourceInputs");
                assertEquals(library.toString(), "ok", library.getString("status"));
                assertEquals(libraryVariant, library.getString("variant"));
                String home = System.getProperty("ide.tooling.matrix.userHome", new File(System.getProperty("user.home"), ".gradle").getPath());
                File userHome = new File(home);
                JSONObject observed = IdeGradleConfiguration.observed(job.toFile(), project.toFile(),
                    IdeGradleConfiguration.fingerprintUserHome(userHome));
                assertTrue(observed.toString(), observed.getBoolean("fileAccessObserved"));
                assertTrue(observed.toString(), observed.getJSONObject("files").has(configuration.toString()));
                assertTrue(IdeGradleConfiguration.isCurrent(observed, userHome));
                Path manifest = project.resolve("app/src/main/AndroidManifest.xml");
                write(manifest, "<manifest><application/><!-- " + appVariant + " --></manifest>");
                assertTrue("AGP's own Manifest reads must not make resource edits stale",
                    IdeGradleConfiguration.isCurrent(observed, userHome));
                System.out.println(agp + "/" + observed.getString("gradleVersion") + " variants " + selections);
            }
        } finally { remove(fixture); }
    }

    private static JSONObject module(JSONObject model, String path) throws Exception {
        JSONArray modules = model.getJSONArray("modules");
        for (int i = 0; i < modules.length(); i++) {
            JSONObject module = modules.getJSONObject(i);
            if (path.equals(module.getJSONObject("metadata").getString("projectPath"))) return module;
        }
        throw new AssertionError("Missing module " + path);
    }

    private static String asset(String name) throws IOException {
        return new String(Files.readAllBytes(Paths.get("src/main/assets/ide", name)), StandardCharsets.UTF_8);
    }
    private static void remove(Path project) throws Exception {
        try (java.util.stream.Stream<Path> files = Files.walk(project)) {
            for (Path file : (Iterable<Path>) files.sorted(Comparator.reverseOrder())::iterator) Files.delete(file);
        }
    }
    @Test public void acceptsUpstreamWireEnumsAndRejectsUnknownProtocol() throws Exception {
        assertEquals("Android", IdeToolingModel.projectType(1));
        assertEquals("Java", IdeToolingModel.projectType(2));
        assertEquals("Gradle", IdeToolingModel.projectType("Gradle"));
        for (Object bad : Arrays.asList(99, -1, 1.5, "1", JSONObject.NULL)) {
            try { IdeToolingModel.projectType(bad); fail(); } catch (IOException expected) { }
        }
    }
    @Test(timeout = 90000) public void originalServerReturnsRealMultiModuleModel() throws Exception {
        File jar = new File(System.getProperty("ide.tooling.jar"));
        File gradle = new File(System.getProperty("ide.tooling.matrix.gradle", System.getProperty("ide.tooling.gradle")));
        assertTrue(jar.isFile());
        Path fixture = Files.createTempDirectory("ide-tooling-test-").toRealPath();
        Path project = fixture.resolve("project");
        Path home = fixture.resolve("gradle-home");
        Path job = Files.createDirectory(fixture.resolve("job"));
        Path external = fixture.resolve("external.gradle");
        Path dynamic = fixture.resolve("sources.conf");
        Path direct = fixture.resolve("direct-sources.conf");
        Path marker = fixture.resolve("alternate.flag");
        Path directory = Files.createDirectory(fixture.resolve("configuration-overlays"));
        Path convention = fixture.resolve("conventions");
        Path conventionSources = convention.resolve("plugin-java");
        Path conventionClass = conventionSources.resolve("example/Conventions.java");
        Path libraryDirectory = fixture.resolve("library");
        java.lang.Process process = null;
        try {
            write(project.resolve("settings.gradle"), "pluginManagement { includeBuild('../conventions') }\n"
                + "assert new File(settingsDir.parentFile, 'direct-sources.conf').text.trim()\n"
                + "rootProject.name='model-test'\ninclude 'library'\n"
                + "project(':library').projectDir = file('../library')\n");
            write(project.resolve("build.gradle"), "apply from: '../external.gradle'\n");
            write(project.resolve("gradle.properties"), "org.gradle.configuration-cache=true\n");
            write(home.resolve("gradle.properties"), "org.gradle.daemon.idletimeout=1000\n");
            write(external, "ext.externalValue = 1\n");
            write(convention.resolve("settings.gradle"), "rootProject.name='conventions'\n");
            write(convention.resolve("build.gradle"), "plugins { id 'java-gradle-plugin' }\n"
                + "gradlePlugin { plugins { fixture { id = 'example.conventions'; implementationClass = 'example.Conventions' } } }\n"
                + "sourceSets.main.java.srcDirs = ['plugin-java']\n");
            String pluginSource = "package example; import org.gradle.api.*; public class Conventions implements Plugin<Project> {"
                + " public void apply(Project project) { project.getPluginManager().apply(\"java-library\"); } }\n";
            write(conventionClass, pluginSource);
            write(dynamic, "custom-java");
            write(direct, "direct-java");
            write(libraryDirectory.resolve("build.gradle"), "plugins { id 'example.conventions' }\n"
                + "def selected = providers.fileContents(layout.projectDirectory.file('../sources.conf')).asText.get()\n"
                + "def direct = java.nio.file.Files.readString(file('../direct-sources.conf').toPath()).trim()\n"
                + "def marker = file('../alternate.flag').exists()\n"
                + "def overlays = file('../configuration-overlays').list().sort().collect { 'overlay-' + it }\n"
                + "sourceSets.main.java.srcDirs = [selected, direct] + (marker ? ['alternate'] : []) + overlays\n");
            Path librarySources = libraryDirectory.resolve("custom-java");
            write(librarySources.resolve("example/Demo.java"), "package example; public class Demo {}\n");
            File observer = IdeGradleConfiguration.prepare(job.toFile(), project.toFile(),
                new String(Files.readAllBytes(Paths.get("src/main/assets/ide/configuration-inputs.gradle")), StandardCharsets.UTF_8));
            File resourceObserver = IdeGradleResourceInputs.prepare(job.toFile(), project.toFile(), new JSONObject(),
                new String(Files.readAllBytes(Paths.get("src/main/assets/ide/resource-inputs.gradle")), StandardCharsets.UTF_8));
            String fingerprint = IdeGradleConfiguration.fingerprintUserHome(home.toFile());
            ProcessBuilder worker = new ProcessBuilder(new File(System.getProperty("java.home"), "bin/java").getPath(),
                "-jar", jar.getPath()).redirectError(fixture.resolve("server-stderr.log").toFile());
            worker.environment().put("GRADLE_USER_HOME", home.toString());
            process = worker.start();
            try (IdeToolingRpc rpc = new IdeToolingRpc(process.getInputStream(), process.getOutputStream(), new IdeToolingRpc.Client() {
                public Object request(String method, Object params) throws Exception {
                    if (method.equals("client/getBuildArguments")) return new JSONArray().put("--offline")
                        .put("--max-workers=2").put("--no-watch-fs")
                        .put("--init-script").put(observer.getPath()).put("--init-script").put(resourceObserver.getPath());
                    if (method.equals("client/checkGradleWrapperAvailability")) return new JSONObject().put("isAvailable", true);
                    throw new IOException(method);
                }
                public void notification(String method, Object params) { }
            })) {
                try {
                    JSONObject params = new JSONObject().put("directory", project.toString())
                        .put("gradleDistribution", new JSONObject().put("type", "GRADLE_INSTALLATION").put("value", gradle.getPath()))
                        .put("androidParams", new JSONObject().put("variantSelections", new JSONObject()));
                    JSONObject initialized = (JSONObject) rpc.call("server/initialize", params, 60);
                    assertTrue(initialized.toString(), initialized.getBoolean("isSuccessful"));
                    JSONObject model = IdeToolingModel.read((m, p) -> rpc.call(m, p, 10), project.toString());
                    JSONArray modules = model.getJSONArray("modules");
                    assertEquals(2, modules.length());
                    JSONObject library = null;
                    for (int i = 0; i < modules.length(); i++) {
                        JSONObject module = modules.getJSONObject(i);
                        if (module.getJSONObject("metadata").getString("projectPath").equals(":library")) library = module;
                    }
                    assertNotNull(library);
                    assertEquals("Java", library.getString("type"));
                    assertTrue(library.getJSONArray("tasks").toString().contains(":library:compileJava"));
                    assertTrue(library.has("dependencies"));
                    IdeGradleTargets targets = new IdeGradleTargets(model);
                    targets.requireTask(":library:compileJava", false);
                    assertTrue(targets.variants.isEmpty());
                    IdeModuleContexts contexts = new IdeModuleContexts(model);
                    IdeModuleContexts.Module owner = contexts.forFile(librarySources.resolve("example/Demo.java").toFile());
                    assertNotNull(owner); assertEquals(":library", owner.path);
                    assertTrue(owner.sources.contains(librarySources.toFile()));
                    assertTrue(owner.sources.contains(libraryDirectory.resolve("direct-java").toFile()));
                    JSONObject observed = IdeGradleConfiguration.observed(job.toFile(), project.toFile(), fingerprint);
                    assertTrue(observed.toString(), observed.getBoolean("scriptsObserved"));
                    assertTrue(observed.toString(), observed.getBoolean("fileAccessObserved"));
                    JSONObject files = observed.getJSONObject("files");
                    assertTrue(files.toString(), files.has(external.toString()));
                    assertTrue(files.toString(), files.has(libraryDirectory.resolve("build.gradle").toString()));
                    assertTrue(files.toString(), files.has(dynamic.toString()));
                    assertTrue(files.toString(), files.has(direct.toString()));
                    assertEquals(files.toString(), "entry", files.getJSONObject(marker.toString()).getString("kind"));
                    assertEquals(files.toString(), "directory", files.getJSONObject(directory.toString()).getString("kind"));
                    assertEquals(files.toString(), "tree", files.getJSONObject(conventionSources.toString()).getString("kind"));
                    assertFalse(files.toString(), files.has(observer.getPath()));
                    assertTrue(IdeGradleConfiguration.isCurrent(observed, home.toFile()));

                    java.nio.file.attribute.FileTime pluginTimestamp = Files.getLastModifiedTime(conventionClass);
                    write(conventionClass, pluginSource.replace("public class", "public\tclass"));
                    Files.setLastModifiedTime(conventionClass, pluginTimestamp);
                    assertFalse(IdeGradleConfiguration.isCurrent(observed, home.toFile()));
                    write(conventionClass, pluginSource);
                    assertTrue(IdeGradleConfiguration.isCurrent(observed, home.toFile()));
                    Path added = conventionSources.resolve("example/Added.java");
                    write(added, "package example; class Added {}");
                    assertFalse(IdeGradleConfiguration.isCurrent(observed, home.toFile()));
                    Files.delete(added);
                    assertTrue(IdeGradleConfiguration.isCurrent(observed, home.toFile()));
                    java.nio.file.attribute.FileTime dynamicTimestamp = Files.getLastModifiedTime(dynamic);
                    write(dynamic, "other-javas");
                    Files.setLastModifiedTime(dynamic, dynamicTimestamp);
                    assertFalse(IdeGradleConfiguration.isCurrent(observed, home.toFile()));
                    write(dynamic, "custom-java");
                    assertTrue(IdeGradleConfiguration.isCurrent(observed, home.toFile()));
                    java.nio.file.attribute.FileTime directTimestamp = Files.getLastModifiedTime(direct);
                    write(direct, "active-java");
                    Files.setLastModifiedTime(direct, directTimestamp);
                    assertFalse(IdeGradleConfiguration.isCurrent(observed, home.toFile()));
                    write(direct, "direct-java");
                    assertTrue(IdeGradleConfiguration.isCurrent(observed, home.toFile()));
                    write(marker, "");
                    assertFalse(IdeGradleConfiguration.isCurrent(observed, home.toFile()));
                    Files.delete(marker);
                    assertTrue(IdeGradleConfiguration.isCurrent(observed, home.toFile()));
                    Path overlay = directory.resolve("new");
                    write(overlay, "");
                    assertFalse(IdeGradleConfiguration.isCurrent(observed, home.toFile()));
                    Files.delete(overlay);
                    assertTrue(IdeGradleConfiguration.isCurrent(observed, home.toFile()));
                    java.nio.file.attribute.FileTime changed = Files.getLastModifiedTime(external);
                    write(external, "ext.externalValue = 2\n");
                    Files.setLastModifiedTime(external, changed);
                    assertFalse(IdeGradleConfiguration.isCurrent(observed, home.toFile()));
                } finally { try { rpc.call("server/shutdown", null, 3); } catch (Exception ignored) { } }
            }
        } finally {
            if (process != null && !process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroy(); if (!process.waitFor(3, TimeUnit.SECONDS)) { process.destroyForcibly(); process.waitFor(3, TimeUnit.SECONDS); }
            }
            remove(fixture);
        }
    }
    private static void write(Path path, String text) throws Exception {
        Files.createDirectories(path.getParent()); Files.write(path, text.getBytes(StandardCharsets.UTF_8));
    }
}
