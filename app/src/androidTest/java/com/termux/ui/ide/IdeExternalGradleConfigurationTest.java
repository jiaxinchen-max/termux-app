package com.termux.ui.ide;

import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.provider.Settings;
import android.app.UiAutomation;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.platform.IdePreference;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeExternalGradleConfigurationTest {
    private static final long SYNC_TIMEOUT_MS = 480_000;

    @Test(timeout = 570000)
    public void multiFlavorModelSurvivesDeviceRotationAndRejectsChangedDirectInput() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        UiAutomation device = InstrumentationRegistry.getInstrumentation().getUiAutomation();
        int userRotation = Settings.System.getInt(app.getContentResolver(), Settings.System.USER_ROTATION, 0);
        int autoRotate = Settings.System.getInt(app.getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, 0);
        boolean enabled = IdePreference.isEnabled(app);
        IdeProjectStartup startup = IdeProjectStartup.load(app);
        IdeJobStore jobs = new IdeJobStore(app);
        Properties before = jobs.read();
        assertFalse(IdeJobStore.active(before));
        IdeWorkspace workspace = new IdeWorkspace(new File(app.getFilesDir(), "home/projects"));
        File project;
        try (InputStream wrapper = app.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");
             InputStream license = app.getAssets().open("ide/GRADLE-LICENSE.txt")) {
            project = IdeTemplate.create(workspace, "model-matrix-" + UUID.randomUUID(), "test.matrix.device", wrapper, license);
        }
        File direct = new File(app.getCacheDir(), project.getName() + ".cfg").getCanonicalFile();
        String originalInput = "selected/custom-java";
        try {
            String settings = readText(new File(project, "settings.gradle"));
            String repositoryName = InstrumentationRegistry.getArguments().getString("modelRepository");
            if (repositoryName != null) {
                File repository = new File(app.getCacheDir(), repositoryName).getCanonicalFile();
                assertEquals(app.getCacheDir().getCanonicalFile(), repository.getParentFile());
                assertTrue(repository.isDirectory());
                String maven = "maven { url = uri(" + IdeGradleResourceInputs.groovyLiteral(repository.getPath()) + ") }";
                settings = settings.replace("google(); mavenCentral(); gradlePluginPortal()", maven)
                    .replace("google(); mavenCentral()", maven);
            }
            workspace.write(new File(project, "settings.gradle"),
                settings + "\ninclude ':library'\n");
            String agp = InstrumentationRegistry.getArguments().getString("modelAgp", "8.6.1");
            assertTrue(IdeGradleResourceInputs.supportsAgp(agp));
            String gradle = "8.7";
            String distributionHash = null;
            switch (agp) {
                case "8.10.1":
                    gradle = "8.11.1";
                    distributionHash = "f397b287023acdba1e9f6fc5ea72d22dd63669d59ed4a289a29b1a76eee151c6";
                    break;
                case "8.13.2":
                    gradle = "8.13";
                    distributionHash = "20f1b1176237254a6fc204d8434196fa11a4cfb387567519c61556e8710aed78";
                    break;
            }
            if (distributionHash != null) workspace.write(new File(project, "gradle/wrapper/gradle-wrapper.properties"),
                "distributionUrl=https\\://downloads.gradle.org/distributions/gradle-" + gradle + "-bin.zip\n"
                + "distributionSha256Sum=" + distributionHash + "\n");
            workspace.write(new File(project, "build.gradle"), "plugins { id 'com.android.application' version '" + agp
                + "' apply false; id 'com.android.library' version '" + agp + "' apply false }\n");
            workspace.write(new File(project, "gradle.properties"),
                "org.gradle.jvmargs=-Xmx768m -XX:TieredStopAtLevel=1\norg.gradle.workers.max=2\n");
            Files.write(direct.toPath(), originalInput.getBytes(StandardCharsets.UTF_8));
            workspace.write(new File(project, "app/build.gradle"), "plugins { id 'com.android.application' }\n"
                + "def sourceRoot = new File(" + IdeGradleResourceInputs.groovyLiteral(direct.getPath()) + ").text.trim()\n"
                + "android { namespace 'test.matrix.device'; compileSdk 34; defaultConfig { applicationId 'test.matrix.device'; minSdk 24 }; "
                + "flavorDimensions 'tier', 'generation'; productFlavors { free { dimension 'tier' }; "
                + "paid { dimension 'tier' }; legacy { dimension 'generation' }; modern { dimension 'generation' } }; "
                + "sourceSets { main.java.srcDir sourceRoot; free.res.srcDir 'selected/free'; paid.res.srcDir 'selected/paid' } }\n"
                + "dependencies { implementation project(':library') }\n");
            workspace.write(new File(project, "library/build.gradle"),
                "plugins { id 'com.android.library' }\nandroid { namespace 'test.matrix.device.library'; compileSdk 34; "
                + "defaultConfig { minSdk 24 }; flavorDimensions 'tier'; productFlavors { free { dimension 'tier' }; "
                + "paid { dimension 'tier' } } }\n");
            workspace.write(new File(project, "library/src/main/AndroidManifest.xml"), "<manifest/>");
            workspace.write(new File(project, "library/src/main/res/values/default.xml"),
                "<resources><string name='library_value'>Library</string></resources>");
            File probe = new File(project, "app/" + originalInput + "/test/matrix/device/ModelProbe.java");
            workspace.write(probe, "package test.matrix.device; public class ModelProbe {}\n");

            IdePreference.setEnabled(app, true);
            IdeProjectStartup.save(app, false, startup.confirm);
            Properties completed;
            long start = SystemClock.elapsedRealtime();
            try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app, IdeActivity.class))) {
                IdeOriginalModelUiTest.openProject(scenario, project);
                IdeOriginalModelUiTest.await(scenario, activity -> activity.findViewById(R.id.ide_file_tree) != null);
                AtomicReference<IdeActivity> original = new AtomicReference<>();
                scenario.onActivity(original::set);
                int orientation = original.get().getResources().getConfiguration().orientation;
                IdeBuildService.start(app, "sync", project.getName());
                long activeDeadline = SystemClock.uptimeMillis() + 20_000;
                Properties active;
                do {
                    active = jobs.read();
                    if (project.getName().equals(active.getProperty("project")) && IdeJobStore.active(active)) break;
                    SystemClock.sleep(100);
                } while (SystemClock.uptimeMillis() < activeDeadline);
                assertEquals(project.getName(), active.getProperty("project"));
                assertTrue(IdeJobStore.active(active));
                String activeId = active.getProperty("id");
                int rotation = original.get().getWindowManager().getDefaultDisplay().getRotation();
                assertTrue(device.setRotation((rotation + 1) % 4));
                IdeOriginalModelUiTest.await(scenario, activity -> activity != original.get()
                    && activity.getResources().getConfiguration().orientation != orientation
                    && activity.findViewById(R.id.ide_file_tree) != null);
                boolean diagnose = "true".equals(InstrumentationRegistry.getArguments().getString("stallDiagnostics"));
                completed = awaitJob(jobs, project.getName(), SYNC_TIMEOUT_MS, diagnose ? app : null);
                assertEquals(activeId, completed.getProperty("id"));
            }
            assertEquals(completed + "\n" + jobs.log(completed), "succeeded", completed.getProperty("state"));
            IdeProjectModelStore store = new IdeProjectModelStore(app.getFilesDir());
            String identity = new IdeToolchain(app).identity();
            JSONObject model = store.readForLanguage(project, identity);
            assertEquals(3, model.getJSONArray("modules").length());
            IdeGradleTargets targets = new IdeGradleTargets(model);
            assertEquals(12, targets.variants.size());
            String selected = targets.selections().getString(":app");
            String tier = selected.startsWith("free") ? "free" : "paid";
            IdeModuleContexts.Module owner = new IdeModuleContexts(model).forFile(probe);
            assertNotNull(owner);
            assertEquals(":app", owner.path);
            assertTrue(owner.dependencies.toString(), owner.dependencies.contains(":library"));
            JSONArray modules = model.getJSONArray("modules");
            JSONObject appModule = null;
            for (int i = 0; i < modules.length(); i++) {
                JSONObject module = modules.getJSONObject(i);
                if (":app".equals(module.getJSONObject("metadata").getString("projectPath"))) appModule = module;
            }
            assertNotNull(appModule);
            JSONObject resources = appModule.getJSONObject("gradleResourceInputs");
            assertEquals(resources.toString(), "ok", resources.getString("status"));
            assertEquals(resources.toString(), selected, resources.getString("variant"));
            String selectedRoot = new File(project, "app/selected/" + tier).getCanonicalPath();
            boolean hasSelectedRoot = false;
            JSONArray layers = resources.getJSONArray("layers");
            for (int i = 0; i < layers.length(); i++) {
                JSONArray roots = layers.getJSONObject(i).getJSONArray("roots");
                for (int j = 0; j < roots.length(); j++)
                    if (selectedRoot.equals(roots.getString(j))) hasSelectedRoot = true;
            }
            assertTrue("Missing resource root " + selectedRoot, hasSelectedRoot);
            JSONObject configuration = model.getJSONObject("externalConfigurationInputs");
            assertEquals(gradle, configuration.getString("gradleVersion"));
            assertTrue(configuration.toString(), configuration.getBoolean("fileAccessObserved"));
            assertTrue(configuration.toString(), configuration.getJSONObject("files").has(direct.getPath()));
            FileTime stamp = Files.getLastModifiedTime(direct.toPath());
            Files.write(direct.toPath(), originalInput.replace("custom", "other-").getBytes(StandardCharsets.UTF_8));
            Files.setLastModifiedTime(direct.toPath(), stamp);
            assertThrows(IdeProjectModelStore.StaleModelException.class, () -> store.readForLanguage(project, identity));
            assertEquals(model.toString(), store.read(project).toString());
            Files.write(direct.toPath(), originalInput.getBytes(StandardCharsets.UTF_8));
            assertEquals(model.getLong("syncedAt"), store.readForLanguage(project, identity).getLong("syncedAt"));
            JSONObject proof = new JSONObject().put("agp", agp).put("gradle", gradle).put("appVariant", selected)
                .put("physical_rotation_during_sync", true).put("direct_input_invalidated_model", true)
                .put("elapsed_ms", SystemClock.elapsedRealtime() - start);
            Files.write(new File(app.getCacheDir(), "ide-gradle-model-matrix-" + agp + ".json").toPath(),
                proof.toString(2).getBytes(StandardCharsets.UTF_8));
        } finally {
            device.setRotation(userRotation);
            if (autoRotate != 0) device.setRotation(UiAutomation.ROTATION_UNFREEZE);
            IdeProjectStartup.save(app, startup.autoOpen, startup.confirm);
            IdePreference.setEnabled(app, enabled);
            app.getSharedPreferences("termux_ide_recent_projects", Context.MODE_PRIVATE).edit()
                .remove(project.getAbsolutePath()).apply();
            Properties current = jobs.read();
            if (project.getName().equals(current.getProperty("project"))) {
                if (IdeJobStore.active(current)) {
                    IdeBuildService.start(app, "cancel", null);
                    current = awaitJob(jobs, project.getName(), 15000);
                }
                jobs.write(before);
                IdeManifestSourcesUiTest.delete(jobs.directory(current.getProperty("id")));
            }
            IdeManifestSourcesUiTest.deleteModel(app, project);
            workspace.deleteProject(project);
            Files.deleteIfExists(direct.toPath());
        }
    }

    @Test(timeout = 525000)
    public void termuxToolingRejectsModelAfterAppliedScriptChanges() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        IdeWorkspace workspace = new IdeWorkspace(new File(app.getFilesDir(), "home/projects"));
        IdeJobStore jobs = new IdeJobStore(app);
        Properties before = jobs.read();
        assertFalse("Existing IDE job is active", IdeJobStore.active(before));
        String name = "external-gradle-" + UUID.randomUUID();
        File project = new File(app.getFilesDir(), "home/projects/" + name);
        File external = new File(app.getCacheDir(), name + ".gradle").getCanonicalFile();
        File content = new File(app.getCacheDir(), name + ".conf").getCanonicalFile();
        assertTrue(project.mkdir());
        boolean submitted = false;
        try {
            File wrapper = new File(project, "gradle/wrapper");
            assertTrue(wrapper.mkdirs());
            try (InputStream asset = app.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar")) {
                Files.copy(asset, new File(wrapper, "gradle-wrapper.jar").toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            workspace.write(new File(wrapper, "gradle-wrapper.properties"),
                "distributionUrl=https\\://services.gradle.org/distributions/gradle-8.7-bin.zip\n");
            workspace.write(new File(project, "settings.gradle"), "rootProject.name = 'external-gradle-test'\n");
            workspace.write(new File(project, "gradle.properties"), "org.gradle.configuration-cache=true\n");
            String relativeContent = project.getCanonicalFile().toPath().relativize(content.toPath()).toString();
            workspace.write(new File(project, "build.gradle"),
                "plugins { id 'java-library' }\napply from: " + IdeGradleResourceInputs.groovyLiteral(external.getPath()) + "\n"
                + "sourceSets.main.java.srcDirs = [providers.fileContents(layout.projectDirectory.file("
                + IdeGradleResourceInputs.groovyLiteral(relativeContent) + ")).asText.get()]\n");
            Files.write(external.toPath(), "ext.externalInput = 1\n".getBytes(StandardCharsets.UTF_8));
            Files.write(content.toPath(), "custom-java".getBytes(StandardCharsets.UTF_8));
            long start = SystemClock.elapsedRealtime();
            IdeBuildService.start(app, "sync", name);
            submitted = true;
            Context diagnostics = "true".equals(InstrumentationRegistry.getArguments().getString("stallDiagnostics")) ? app : null;
            Properties state = awaitJob(jobs, name, SYNC_TIMEOUT_MS, diagnostics);
            assertEquals(state + "\n" + jobs.log(state), "succeeded", state.getProperty("state"));
            long seconds = (SystemClock.elapsedRealtime() - start) / 1000;

            IdeProjectModelStore store = new IdeProjectModelStore(app.getFilesDir());
            String identity = new IdeToolchain(app).identity();
            JSONObject model = store.readForLanguage(project, identity);
            JSONObject configuration = model.getJSONObject("externalConfigurationInputs");
            assertTrue(configuration.toString(), configuration.getBoolean("scriptsObserved"));
            assertTrue(configuration.toString(), configuration.getJSONObject("files").has(external.getPath()));
            assertTrue(configuration.toString(), configuration.getJSONObject("files").has(content.getPath()));
            assertTrue(new IdeModuleContexts(model).modules.get(0).sources.contains(new File(project, "custom-java").getCanonicalFile()));
            FileTime contentTimestamp = Files.getLastModifiedTime(content.toPath());
            Files.write(content.toPath(), "other-javas".getBytes(StandardCharsets.UTF_8));
            Files.setLastModifiedTime(content.toPath(), contentTimestamp);
            assertThrows(IdeProjectModelStore.StaleModelException.class, () -> store.readForLanguage(project, identity));
            Files.write(content.toPath(), "custom-java".getBytes(StandardCharsets.UTF_8));
            assertEquals(model.toString(), store.readForLanguage(project, identity).toString());
            FileTime timestamp = Files.getLastModifiedTime(external.toPath());
            Files.write(external.toPath(), "ext.externalInput = 2\n".getBytes(StandardCharsets.UTF_8));
            Files.setLastModifiedTime(external.toPath(), timestamp);
            assertThrows(IdeProjectModelStore.StaleModelException.class, () -> store.readForLanguage(project, identity));
            assertEquals(model.toString(), store.read(project).toString());
            System.out.println("External script and dynamic configuration invalidated the model; device sync seconds=" + seconds);
        } finally {
            Properties current = jobs.read();
            if (submitted && name.equals(current.getProperty("project"))) {
                if (IdeJobStore.active(current)) {
                    app.startForegroundService(new Intent(app, IdeBuildService.class).putExtra("operation", "cancel"));
                    current = awaitJob(jobs, name, 15000);
                }
                jobs.write(before);
                IdeManifestSourcesUiTest.delete(jobs.directory(current.getProperty("id")));
            }
            IdeManifestSourcesUiTest.deleteModel(app, project);
            workspace.deleteProject(project);
            Files.deleteIfExists(external.toPath());
            Files.deleteIfExists(content.toPath());
        }
    }

    private static Properties awaitJob(IdeJobStore jobs, String project, long timeout) throws Exception {
        return awaitJob(jobs, project, timeout, null);
    }

    private static Properties awaitJob(IdeJobStore jobs, String project, long timeout, Context diagnostics) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + timeout;
        long sampleAt = SystemClock.elapsedRealtime() + 60_000;
        Properties state;
        do {
            state = jobs.read();
            if (project.equals(state.getProperty("project")) && !IdeJobStore.active(state)) return state;
            if (diagnostics != null && project.equals(state.getProperty("project")) && SystemClock.elapsedRealtime() >= sampleAt) {
                try { captureToolingThreads(diagnostics, jobs.directory(state.getProperty("id"))); }
                catch (Exception error) { System.out.println("Gradle thread sample unavailable: " + error.getMessage()); }
                sampleAt += 60_000;
            }
            SystemClock.sleep(250);
        } while (SystemClock.elapsedRealtime() < deadline);
        throw new AssertionError("IDE sync still running: " + state + "\n" + jobs.log(state));
    }

    private static void captureToolingThreads(Context app, File job) throws Exception {
        int leader = Integer.parseInt(readText(new File(job, "pid")).trim());
        IdeToolchain tools = new IdeToolchain(app);
        File jcmd = new File(tools.javaHome, "bin/jcmd");
        if (!jcmd.canExecute()) throw new java.io.IOException("Selected JDK has no jcmd");
        File[] processes = new File("/proc").listFiles(file -> file.getName().matches("[1-9][0-9]*"));
        if (processes == null) throw new java.io.IOException("Cannot enumerate the tooling process group");
        for (File process : processes) {
            String[] fields;
            String command;
            try {
                String stat = readText(new File(process, "stat"));
                fields = stat.substring(stat.lastIndexOf(')') + 2).split(" +");
                if (fields.length < 4 || !String.valueOf(leader).equals(fields[2])) continue;
                command = readText(new File(process, "cmdline"));
            } catch (java.io.IOException vanished) {
                continue;
            }
            if (!command.contains("\u0000-jar\u0000") || !command.contains("ide-components")) continue;
            String name = "ide-external-gradle-threads-" + job.getName() + "-" + SystemClock.elapsedRealtime() + ".txt";
            File stack = new File(app.getCacheDir(), name);
            ProcessBuilder builder = new ProcessBuilder(jcmd.getPath(), process.getName(), "Thread.print")
                .redirectErrorStream(true).redirectOutput(stack);
            builder.environment().clear();
            builder.environment().putAll(tools.environment(app));
            Process attach = builder.start();
            try {
                if (!attach.waitFor(8, java.util.concurrent.TimeUnit.SECONDS)) {
                    System.out.println("Gradle thread sample timed out: " + name);
                    return;
                }
                System.out.println("Gradle thread sample exit=" + attach.exitValue() + " file=" + name);
            } finally {
                if (attach.isAlive()) {
                    attach.destroyForcibly();
                    attach.waitFor(3, java.util.concurrent.TimeUnit.SECONDS);
                }
            }
            return;
        }
        throw new java.io.IOException("Tooling JVM was not found in the IDE job's process group");
    }

    private static String readText(File file) throws java.io.IOException {
        try (InputStream input = new java.io.FileInputStream(file)) {
            byte[] bytes = new byte[16_384];
            int read = input.read(bytes);
            return read < 0 ? "" : new String(bytes, 0, read, StandardCharsets.UTF_8);
        }
    }
}
