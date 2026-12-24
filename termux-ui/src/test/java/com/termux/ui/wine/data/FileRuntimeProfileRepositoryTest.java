package com.termux.ui.wine.data;

import com.termux.ui.domain.LaunchExecutionMode;
import com.termux.ui.wine.domain.GameRuntimeBackendType;
import com.termux.ui.wine.domain.RuntimeProfile;
import com.termux.ui.wine.domain.RuntimeProfilePreset;
import com.termux.ui.wine.domain.RuntimeProfilePresets;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class FileRuntimeProfileRepositoryTest {

    @Rule public final TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test public void maintenanceReferencesKeepOwnershipWithoutAcceptingInvalidLaunchValues() throws Exception {
        File directory = temporaryFolder.newFolder("references");
        FileRuntimeProfileRepository repository = new FileRuntimeProfileRepository(directory);
        RuntimeProfile profile = RuntimeProfilePresets.create("game", RuntimeProfilePreset.RECOMMENDED);
        repository.save(profile);
        File file = new File(directory, "game.properties");
        Properties data = new Properties();
        try (java.io.InputStream input = new java.io.FileInputStream(file)) { data.load(input); }
        data.setProperty("componentVersions.count", "1");
        data.setProperty("componentVersions.0.key", "shared-dxvk-3.2.1");
        data.setProperty("componentVersions.0.value", "invalid-version");
        for (String key : data.stringPropertyNames())
            if (key.startsWith("environment.") && key.endsWith(".value")) data.setProperty(key, "");
        byte[] before;
        try (FileOutputStream output = new FileOutputStream(file)) { data.store(output, null); }
        before = java.nio.file.Files.readAllBytes(file.toPath());
        java.util.Set<String> references = repository.componentReferences("game");
        assertTrue(references.contains(profile.getWinePackage()));
        assertTrue(references.contains(profile.getGraphicsDriver()));
        assertTrue(references.contains("shared-dxvk-3.2.1"));
        assertTrue(references.contains(com.termux.ui.wine.runtime.NativeBox64Versions.DEFAULT_ID));
        try { repository.find("game"); org.junit.Assert.fail("maintenance must not authorize launch"); }
        catch (IOException expected) { assertTrue(expected.getMessage().startsWith("invalid_runtime_profile:game:")); }
        org.junit.Assert.assertArrayEquals(before, java.nio.file.Files.readAllBytes(file.toPath()));
    }

    @Test public void maintenanceRejectsUnknownOwnershipAndNonCurrentSchemas() throws Exception {
        File directory = temporaryFolder.newFolder("unknown-references");
        FileRuntimeProfileRepository repository = new FileRuntimeProfileRepository(directory);
        for (String[] change : new String[][]{{"schemaVersion", "4", "unsupported_runtime_profile_schema"},
                {"id", "other", "runtime_profile_id_file_mismatch"},
                {"containerId", "../outside", "validation_failed"},
                {"graphicsDriver", "../outside", "invalid_component_reference"},
                {"environment.count", "257", "invalid_runtime_profile_count"},
                {"environment.count", "invalid", "invalid_runtime_profile_field:environment.count"}}) {
            repository.save(RuntimeProfilePresets.create("game", RuntimeProfilePreset.RECOMMENDED));
            File file = new File(directory, "game.properties");
            Properties data = new Properties();
            try (java.io.InputStream input = new java.io.FileInputStream(file)) { data.load(input); }
            data.setProperty(change[0], change[1]);
            try (FileOutputStream output = new FileOutputStream(file)) { data.store(output, null); }
            try { repository.componentReferences("game"); org.junit.Assert.fail(change[0]); }
            catch (IOException expected) {
                assertEquals("runtime_profile_component_references_invalid:game:" + change[2], expected.getMessage());
            }
        }
    }

    @Test public void maintenanceRejectsUncountedComponentReferences() throws Exception {
        File directory = temporaryFolder.newFolder("uncounted-references");
        FileRuntimeProfileRepository repository = new FileRuntimeProfileRepository(directory);
        for (String prefix : new String[]{"environment", "componentVersions"}) {
            repository.save(RuntimeProfilePresets.create("game", RuntimeProfilePreset.RECOMMENDED));
            File file = new File(directory, "game.properties");
            Properties data = new Properties();
            try (java.io.InputStream input = new java.io.FileInputStream(file)) { data.load(input); }
            data.setProperty(prefix + ".count", "0");
            data.setProperty(prefix + ".0.key", prefix.equals("environment")
                ? com.termux.ui.wine.domain.ZinkComponents.KEY : "shared-vortek-client-r1");
            data.setProperty(prefix + ".0.value", "shared-zink-27");
            try (FileOutputStream output = new FileOutputStream(file)) { data.store(output, null); }
            try { repository.componentReferences("game"); org.junit.Assert.fail(prefix); }
            catch (IOException expected) {
                assertEquals("runtime_profile_component_references_invalid:game:unknown_runtime_profile_field",
                    expected.getMessage());
            }
        }
    }

    @Test public void independentInputApisSurviveStorageAndProfileCopies() throws Exception {
        FileRuntimeProfileRepository repository = repository();
        for (boolean xinput : new boolean[] {false, true}) {
            for (boolean dinput : new boolean[] {false, true}) {
                RuntimeProfile selected = RuntimeProfilePresets.create("wine-input",
                    RuntimeProfilePreset.RECOMMENDED).withInputApis(xinput, dinput)
                    .withInputProfileId("dinput:3").withContainerId("default")
                    .withLaunchExecutionMode(LaunchExecutionMode.APP_SHELL)
                    .withRuntimeBackend(GameRuntimeBackendType.GLIBC_TERMUX_BOX, "");
                repository.save(selected);
                repository.saveLastSuccessful(selected);
                for (RuntimeProfile restored : new RuntimeProfile[] {
                        repository.find("wine-input").get(), repository.findLastSuccessful("wine-input").get()}) {
                    assertEquals(xinput, restored.isXinputEnabled());
                    assertEquals(dinput, restored.isDinputEnabled());
                    assertEquals("dinput:3", restored.getInputProfileId());
                }
            }
        }
    }

    @Test
    public void persistsCurrentAndIndependentLastSuccess() throws Exception {
        FileRuntimeProfileRepository repository = repository();
        RuntimeProfile current = RuntimeProfilePresets.create("game-1",
            RuntimeProfilePreset.RECOMMENDED)
            .withLaunchExecutionMode(LaunchExecutionMode.TERMINAL_SESSION);
        RuntimeProfile successful = RuntimeProfilePresets.create("game-1",
            RuntimeProfilePreset.COMPATIBILITY);

        repository.save(current);
        repository.saveLastSuccessful(successful);

        assertEquals(com.termux.ui.wine.runtime.NativeWineVersions.DEFAULT_ID,
            repository.find("game-1").get().getWinePackage());
        assertEquals(LaunchExecutionMode.TERMINAL_SESSION,
            repository.find("game-1").get().getLaunchExecutionMode());
        assertEquals(com.termux.ui.wine.runtime.NativeWineVersions.DEFAULT_ID,
            repository.findLastSuccessful("game-1").get().getWinePackage());
        assertEquals(RuntimeProfilePresets.NATIVE_DEFAULT_GRAPHICS, repository.find("game-1").get().getGraphicsDriver());
        assertEquals("virgl", repository.findLastSuccessful("game-1").get().getGraphicsDriver());
        assertEquals(1, repository.list().size());

        repository.delete("game-1");
        assertFalse(repository.find("game-1").isPresent());
        assertFalse(repository.findLastSuccessful("game-1").isPresent());
    }

    @Test(expected = IOException.class)
    public void rejectsUnknownFieldsWithoutOverwritingRecord() throws Exception {
        File directory = temporaryFolder.newFolder("profiles");
        FileRuntimeProfileRepository repository = new FileRuntimeProfileRepository(directory);
        RuntimeProfile profile = RuntimeProfilePresets.create("game-1",
            RuntimeProfilePreset.RECOMMENDED);
        repository.save(profile);
        File file = new File(directory, "game-1.properties");
        Properties properties = new Properties();
        properties.load(new java.io.FileInputStream(file));
        properties.setProperty("unexpected", "value");
        try (FileOutputStream output = new FileOutputStream(file)) {
            properties.store(output, null);
        }

        repository.find("game-1");
    }

    @Test
    public void missingProfileDoesNotCreateDefaultFile() throws Exception {
        File directory = temporaryFolder.newFolder("empty-profiles");
        FileRuntimeProfileRepository repository = new FileRuntimeProfileRepository(directory);

        assertFalse(repository.find("game-1").isPresent());
        assertEquals(0, directory.listFiles().length);
    }

    @Test
    public void persistsRootfsBackendWithoutSharingGlibcSemantics() throws Exception {
        FileRuntimeProfileRepository repository = repository();
        RuntimeProfile base = RuntimeProfilePresets.create("game-1",
            RuntimeProfilePreset.RECOMMENDED);
        RuntimeProfile rootfs = new RuntimeProfile(base.getId(), "rootfs_hangover_11.16",
            "rootfs-virgl-mesa", "rootfs-wined3d", base.getAudioDriver(), base.getResolution(),
            base.getBox64Preset(), base.getEnvironment(), base.getInputProfileId(),
            base.getLaunchExecutionMode(), base.getComponentVersions(),
            GameRuntimeBackendType.ROOTFS_PROOT, "ubuntu-26.04-games-rootfs");

        repository.save(rootfs);

        RuntimeProfile restored = repository.find("game-1").get();
        assertEquals(GameRuntimeBackendType.ROOTFS_PROOT, restored.getRuntimeBackendType());
        assertEquals("ubuntu-26.04-games-rootfs", restored.getRootfsPackage());
    }

    @Test public void eachBackendPersistsItsExactBox64038Selection() throws Exception {
        FileRuntimeProfileRepository repository = repository();
        for (GameRuntimeBackendType backend : GameRuntimeBackendType.values()) {
            boolean proot = backend == GameRuntimeBackendType.ROOTFS_PROOT;
            String id = (proot ? "rootfs" : "glibc") + "_box64_0.3.8";
            RuntimeProfile base = RuntimeProfilePresets.create("game-" + backend.name(), RuntimeProfilePreset.RECOMMENDED);
            java.util.Map<String, String> environment = new java.util.LinkedHashMap<>(base.getEnvironment());
            environment.put("GAMES_CUSTOM_BOX64_ID", id);
            RuntimeProfile profile = new RuntimeProfile(base.getId(), proot ? "rootfs_wine_10.0" : base.getWinePackage(),
                proot ? "rootfs-llvmpipe" : base.getGraphicsDriver(), proot ? "rootfs-wined3d" : base.getDxWrapper(),
                base.getAudioDriver(), base.getResolution(), base.getBox64Preset(),
                environment, base.getInputProfileId(),
                base.getLaunchExecutionMode(), base.getComponentVersions(), backend,
                proot ? "ubuntu-26.04-games-rootfs" : "");
            repository.save(profile);
            assertEquals(id, repository.find(profile.getId()).get().getEnvironment().get("GAMES_CUSTOM_BOX64_ID"));
        }
    }

    @Test public void ownershipInspectionDoesNotAcceptOrRewriteMissingInputSettings() throws Exception {
        File directory = temporaryFolder.newFolder("broken-profile");
        FileRuntimeProfileRepository repository = new FileRuntimeProfileRepository(directory);
        repository.save(RuntimeProfilePresets.create("wine-broken", RuntimeProfilePreset.RECOMMENDED));
        File file = new File(directory, "wine-broken.properties");
        Properties data = new Properties();
        try (java.io.FileInputStream input = new java.io.FileInputStream(file)) { data.load(input); }
        data.remove("xinputEnabled");
        try (FileOutputStream output = new FileOutputStream(file)) { data.store(output, null); }
        byte[] original = java.nio.file.Files.readAllBytes(file.toPath());
        RuntimeProfileBinding binding = repository.findBinding("wine-broken").get();
        assertEquals("default", binding.getContainerId());
        assertEquals(GameRuntimeBackendType.GLIBC_TERMUX_BOX, binding.getRuntimeBackendType());
        assertEquals(java.util.Collections.singletonList("wine-broken"), repository.listProfileIds());
        try { repository.find("wine-broken"); org.junit.Assert.fail("must reject missing input setting"); }
        catch (IOException error) { assertEquals("invalid_runtime_profile:wine-broken:missing_runtime_profile_field:xinputEnabled", error.getMessage()); }
        org.junit.Assert.assertArrayEquals(original, java.nio.file.Files.readAllBytes(file.toPath()));
    }

    @Test public void invalidBindingIsUnknownAndMalformedPropertiesAreAnIoFailure() throws Exception {
        File directory = temporaryFolder.newFolder("invalid-binding");
        FileRuntimeProfileRepository repository = new FileRuntimeProfileRepository(directory);
        File file = new File(directory, "wine-broken.properties");
        for (String contents : new String[] {
            "id=wine-other\nschemaVersion=5\ncontainerId=default\nruntimeBackendType=glibc_termux_box\nwinePackage=glibc_wine_9.3-vanilla\n",
            "id=wine-broken\nschemaVersion=5\ncontainerId=../outside\nruntimeBackendType=glibc_termux_box\nwinePackage=glibc_wine_9.3-vanilla\n",
            "id=wine-broken\nschemaVersion=5\ncontainerId=default\nruntimeBackendType=unknown\nwinePackage=glibc_wine_9.3-vanilla\n",
            "bad=" + "\\" + "uBAD!\n"}) {
            java.nio.file.Files.write(file.toPath(), contents.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            assertFalse(repository.findBinding("wine-broken").isPresent());
        }
        try { repository.find("wine-broken"); org.junit.Assert.fail("must reject malformed properties"); }
        catch (IOException error) { assertEquals("invalid_runtime_profile:wine-broken:malformed_properties", error.getMessage()); }
    }

    private FileRuntimeProfileRepository repository() throws IOException {
        return new FileRuntimeProfileRepository(temporaryFolder.newFolder("profiles"));
    }
}
