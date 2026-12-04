package com.termux.ui.ide;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 26)
public class IdeProjectModelStoreTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test public void changedGradleScriptRejectsLanguageModelAndPreservesSnapshot() throws Exception {
        File files = temporary.newFolder();
        File project = new File(files, "project");
        File job = new File(files, "job");
        assertTrue(project.mkdir());
        assertTrue(job.mkdir());
        Path original = new File(files, "original.gradle").getCanonicalFile().toPath();
        Path alias = original.resolveSibling("applied.gradle");
        Path alternate = original.resolveSibling("alternate.gradle");
        byte[] initial = "ext.value = 1\n".getBytes(StandardCharsets.UTF_8);
        Files.write(original, initial);
        Files.write(alternate, initial);
        Files.createSymbolicLink(alias, original);
        FileTime timestamp = Files.getLastModifiedTime(original);

        String digest = IdeModelFingerprint.hex(MessageDigest.getInstance("SHA-256").digest(initial));
        JSONObject report = new JSONObject().put("schemaVersion", 1).put("invalid", false)
            .put("project", project.getCanonicalPath()).put("files", new JSONObject()
                .put(alias.toString(), new JSONObject().put("real", original.toString()).put("sha256", digest)));
        Path reportFile = new File(job, "configuration-inputs.json").toPath();
        Files.write(reportFile, report.toString().getBytes(StandardCharsets.UTF_8));
        File home = IdeGradleConfiguration.userHome(files);
        String fingerprint = IdeGradleConfiguration.fingerprintUserHome(home);
        JSONObject snapshot = model(project, ":project").put("toolchainIdentity", "java")
            .put("configurationFingerprint", IdeModelFingerprint.capture(project))
            .put("externalConfigurationInputs", IdeGradleConfiguration.observed(job, project, fingerprint));
        IdeProjectModelStore store = new IdeProjectModelStore(files);
        store.write(project, snapshot);
        assertEquals(123L, store.readForLanguage(project, "java").getLong("syncedAt"));

        Files.write(original, "ext.value = 2\n".getBytes(StandardCharsets.UTF_8));
        Files.setLastModifiedTime(original, timestamp);
        assertThrows(IdeProjectModelStore.StaleModelException.class, () -> store.readForLanguage(project, "java"));
        Files.write(original, initial);
        Files.delete(alias);
        Files.createSymbolicLink(alias, alternate);
        assertThrows(IdeProjectModelStore.StaleModelException.class, () -> store.readForLanguage(project, "java"));
        Files.delete(alias);
        assertThrows(IdeProjectModelStore.StaleModelException.class, () -> store.readForLanguage(project, "java"));
        assertEquals(123L, store.read(project).getLong("syncedAt"));

        report.put("invalid", true);
        Files.write(reportFile, report.toString().getBytes(StandardCharsets.UTF_8));
        assertThrows(IOException.class, () -> IdeGradleConfiguration.observed(job, project, fingerprint));
    }

    @Test public void gradleUserHomeChangesFollowInitPriorityAndIgnoreCaches() throws Exception {
        Path home = temporary.newFolder().toPath();
        Path scripts = Files.createDirectory(home.resolve("init.d"));
        Path cache = Files.createDirectory(home.resolve("caches"));
        String empty = IdeGradleConfiguration.fingerprintUserHome(home.toFile());
        byte[] content = "println 'init'\n".getBytes(StandardCharsets.UTF_8);
        Files.write(cache.resolve("ignored.gradle"), content);
        Files.write(scripts.resolve("not-a-script.txt"), content);
        assertEquals(empty, IdeGradleConfiguration.fingerprintUserHome(home.toFile()));

        Path kotlin = Files.write(home.resolve("init.gradle.kts"), content);
        String kotlinOnly = IdeGradleConfiguration.fingerprintUserHome(home.toFile());
        assertNotEquals(empty, kotlinOnly);
        Path groovy = Files.write(home.resolve("init.gradle"), content);
        String groovyFirst = IdeGradleConfiguration.fingerprintUserHome(home.toFile());
        assertNotEquals(kotlinOnly, groovyFirst);
        Files.delete(kotlin);
        assertEquals(groovyFirst, IdeGradleConfiguration.fingerprintUserHome(home.toFile()));
        Path additional = Files.write(scripts.resolve("additional.gradle"), content);
        String withAdditional = IdeGradleConfiguration.fingerprintUserHome(home.toFile());
        assertNotEquals(groovyFirst, withAdditional);
        Files.delete(additional);
        assertEquals(groovyFirst, IdeGradleConfiguration.fingerprintUserHome(home.toFile()));
        Files.delete(groovy);
        assertEquals(empty, IdeGradleConfiguration.fingerprintUserHome(home.toFile()));
        Files.write(home.resolve("gradle.properties"), "org.gradle.parallel=true\n".getBytes(StandardCharsets.UTF_8));
        assertNotEquals(empty, IdeGradleConfiguration.fingerprintUserHome(home.toFile()));
    }

    @Test public void legacyAndroidMainOnlySnapshotRequiresSyncEvenWithUnchangedConfiguration() throws Exception {
        File files = Files.createTempDirectory("ide-source-set-upgrade-").toFile(), project = new File(files, "app");
        assertTrue(project.mkdir());
        JSONObject android = new JSONObject().put("type", "Android");
        JSONObject snapshot = new JSONObject().put("project", project.getCanonicalPath()).put("syncedAt", 321L)
            .put("modules", new JSONArray().put(android)).put("toolchainIdentity", "jdk/sdk")
            .put("configurationFingerprint", IdeModelFingerprint.capture(project));
        IdeProjectModelStore store = new IdeProjectModelStore(files); store.write(project, snapshot);
        try { store.readForLanguage(project, "jdk/sdk"); fail("Legacy source set cache accepted"); }
        catch (IdeProjectModelStore.StaleModelException expected) { }
        assertEquals(321L, store.read(project).getLong("syncedAt"));
        android.put("selectedSourceSets", new JSONArray().put(new JSONObject().put("name", "main")));
        store.write(project, snapshot);
        assertEquals(321L, store.readForLanguage(project, "jdk/sdk").getLong("syncedAt"));
    }
    private JSONObject model(File project, String module) throws Exception {
        return new JSONObject().put("project", project.getCanonicalPath()).put("syncedAt", 123L)
            .put("modules", new JSONArray().put(module));
    }
    @Test public void reopeningStorePreservesModelsAndSeparatesSameNamedProjects() throws Exception {
        File files = Files.createTempDirectory("ide-models-").toFile();
        File first = new File(files, "one/app"), second = new File(files, "two/app");
        IdeProjectModelStore store = new IdeProjectModelStore(files);
        assertNull(store.read(first));
        store.write(first, model(first, ":first")); store.write(second, model(second, ":second"));
        IdeProjectModelStore reopened = new IdeProjectModelStore(files);
        assertEquals(":first", reopened.read(first).getJSONArray("modules").getString(0));
        assertEquals(":second", reopened.read(second).getJSONArray("modules").getString(0));
        assertEquals(":first", reopened.read(new File(files, "one/../one/app")).getJSONArray("modules").getString(0));
    }
    @Test public void invalidUpdatePreservesPreviousSnapshotAndCorruptionIsRejected() throws Exception {
        File files = Files.createTempDirectory("ide-models-").toFile(), project = new File(files, "app");
        IdeProjectModelStore store = new IdeProjectModelStore(files);
        store.write(project, model(project, ":good"));
        try { store.write(project, model(new File(files, "other"), ":bad")); fail(); }
        catch (java.io.IOException expected) { }
        assertEquals(":good", store.read(project).getJSONArray("modules").getString(0));
        File snapshot = new File(files, "ide-project-models").listFiles()[0];
        Files.write(snapshot.toPath(), "{\"schemaVersion\":99}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        try { store.read(project); fail(); } catch (java.io.IOException expected) { }
    }
    @Test public void languageConsumersRejectOldConfigurationsAndToolchainChangesUntilResynchronized() throws Exception {
        File files = Files.createTempDirectory("ide-model-fresh-").toFile(), project = new File(files, "app");
        assertTrue(project.mkdir());
        File script = new File(project, "build.gradle"); Files.write(script.toPath(), "plugins {}".getBytes());
        IdeProjectModelStore store = new IdeProjectModelStore(files);
        store.write(project, model(project, ":legacy"));
        try { store.readForLanguage(project, "jdk/sdk"); fail(); }
        catch (IdeProjectModelStore.StaleModelException expected) { }
        JSONObject fresh = model(project, ":fresh").put("configurationFingerprint", IdeModelFingerprint.capture(project))
            .put("toolchainIdentity", "jdk/sdk");
        store.write(project, fresh);
        assertEquals(":fresh", store.readForLanguage(project, "jdk/sdk").getJSONArray("modules").getString(0));
        try { store.readForLanguage(project, "different-sdk"); fail(); }
        catch (IdeProjectModelStore.StaleModelException expected) { }
        Files.write(script.toPath(), "plugins { id 'java' }".getBytes());
        try { store.readForLanguage(project, "jdk/sdk"); fail(); }
        catch (IdeProjectModelStore.StaleModelException expected) { }
        assertEquals(":fresh", store.read(project).getJSONArray("modules").getString(0));
    }
}
