package com.termux.ui.wine.data;

import com.termux.ui.wine.domain.*;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import static org.junit.Assert.*;

public class RuntimeProfileEditDraftTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void normalEditorReportsBackendZinkMismatchAndOnlyPublishesAfterExplicitSelection() throws Exception {
        File folder = temporary.newFolder();
        FileRuntimeProfileRepository repository = new FileRuntimeProfileRepository(folder);
        repository.save(RuntimeProfilePresets.create("game", RuntimeProfilePreset.RECOMMENDED));
        File file = new File(folder, "game.properties");
        byte[] original = Files.readAllBytes(file.toPath());
        RuntimeProfileEditDraft draft = repository.openEditDraft("game");
        draft.set("graphicsDriver", VortekComponents.ID);
        draft.set("dxWrapper", "shared-dxvk-verteck-1.10.3");
        String field = "environment:" + ZinkComponents.KEY;
        assertEquals("zink_selection_invalid", draft.fieldError(field));
        assertThrows(IOException.class, draft::build);
        assertArrayEquals(original, Files.readAllBytes(file.toPath()));
        draft.set(field, ZinkComponents.VORTEK_ID);
        assertNull(draft.fieldError(field));
        RuntimeProfile profile = draft.build();
        draft.publish(profile, () -> repository.save(profile));
        assertEquals(ZinkComponents.VORTEK_ID, ZinkComponents.selected(repository.find("game").get()));
    }

    @Test public void normalEditorCanChangeUnrelatedFieldsWithoutRepairingOrPublishingInvalidValues() throws Exception {
        File folder = temporary.newFolder();
        FileRuntimeProfileRepository repository = new FileRuntimeProfileRepository(folder);
        repository.save(RuntimeProfilePresets.create("game", RuntimeProfilePreset.RECOMMENDED));
        File file = new File(folder, "game.properties");
        Properties raw = read(file);
        raw.remove("xinputEnabled"); raw.setProperty("launchExecutionMode", "invalid");
        String zink = raw.stringPropertyNames().stream().filter(key -> key.endsWith(".key")
            && ZinkComponents.KEY.equals(raw.getProperty(key))).findFirst().get().replace(".key", ".value");
        raw.setProperty(zink, "disabled"); write(file, raw);
        byte[] original = Files.readAllBytes(file.toPath());
        RuntimeProfileEditDraft draft = repository.openEditDraft("game");
        assertFalse(draft.hasChanges());
        assertNull(draft.getLaunchExecutionMode());
        draft.replaceParameters(draft.getWinePackage(), draft.getGraphicsDriver(), draft.getDxWrapper(),
            "pulseaudio", "1920x1080", draft.getBox64Preset(), draft.getEnvironment(),
            draft.getInputProfileId(), draft.getLaunchExecutionMode());
        assertTrue(draft.hasChanges());
        assertEquals("1920x1080", draft.getResolution());
        assertNull(draft.get("xinputEnabled"));
        assertEquals("invalid", draft.get("launchExecutionMode"));
        assertEquals("disabled", draft.getEnvironment().get(ZinkComponents.KEY));
        assertThrows(IOException.class, draft::build);
        assertArrayEquals(original, Files.readAllBytes(file.toPath()));
        draft.set("xinputEnabled", "false");
        draft.set("launchExecutionMode", "app_shell");
        Map<String, String> environment = new LinkedHashMap<>(draft.getEnvironment());
        environment.put(ZinkComponents.KEY, ZinkComponents.DEFAULT_ID);
        draft.setEnvironment(environment);
        assertEquals("1920x1080", draft.build().getResolution());
        assertFalse(draft.build().isXinputEnabled());
    }

    @Test public void invalidFieldsRemainReadOnlyUntilExplicitlyFixedOnAllArchitectures() throws Exception {
        for (String wine : new String[] {"glibc_wine_10.0", "rootfs_wine_10.0", "rootfs_hangover_11.16"}) {
            File folder = temporary.newFolder();
            FileRuntimeProfileRepository repository = new FileRuntimeProfileRepository(folder);
            RuntimeProfile base = RuntimeProfilePresets.create("game", RuntimeProfilePreset.RECOMMENDED);
            RuntimeProfile profile = new RuntimeProfile(base.getId(), wine, base.getGraphicsDriver(), base.getDxWrapper(),
                base.getAudioDriver(), base.getResolution(), base.getBox64Preset(), base.getEnvironment(),
                base.getInputProfileId(), base.getLaunchExecutionMode(), base.getComponentVersions(),
                wine.startsWith("glibc_") ? GameRuntimeBackendType.GLIBC_TERMUX_BOX : GameRuntimeBackendType.ROOTFS_PROOT,
                wine.startsWith("glibc_") ? "" : "rootfs_ubuntu2604_hangover_pdb2_minimal", "same-container", false, true);
            repository.save(profile);
            File file = new File(folder, "game.properties");
            Properties raw = read(file);
            raw.remove("xinputEnabled");
            String zink = raw.stringPropertyNames().stream().filter(key -> key.endsWith(".key")
                && ZinkComponents.KEY.equals(raw.getProperty(key))).findFirst().get().replace(".key", ".value");
            raw.setProperty(zink, "disabled"); write(file, raw);
            byte[] original = Files.readAllBytes(file.toPath());
            RuntimeProfileEditDraft draft = repository.openEditDraft("game");
            assertFalse(draft.getOriginalProfile().isPresent());
            assertNull(draft.get("xinputEnabled"));
            assertEquals("disabled", draft.get("environment:" + ZinkComponents.KEY));
            assertEquals("required", draft.fieldError("xinputEnabled"));
            try { draft.build(); fail(); } catch (IOException expected) { }
            draft.set("xinputEnabled", "false");
            try { draft.build(); fail(); } catch (IOException expected) { }
            draft.set("environment:" + ZinkComponents.KEY, ZinkComponents.DEFAULT_ID);
            RuntimeProfile corrected = draft.build();
            assertFalse(corrected.isXinputEnabled());
            assertEquals(wine, corrected.getWinePackage());
            assertEquals(profile.getContainerId(), corrected.getContainerId());
            assertEquals(profile.getRuntimeBackendType(), corrected.getRuntimeBackendType());
            assertEquals(profile.getEnvironment(), corrected.getEnvironment());
            assertArrayEquals(original, Files.readAllBytes(file.toPath()));
            draft.publish(corrected, () -> repository.save(corrected));
            assertEquals(wine, repository.find("game").get().getWinePackage());
            assertFalse(repository.find("game").get().isXinputEnabled());
        }
    }

    @Test public void concurrentRepositoryWriteOrDeleteCannotBeOverwritten() throws Exception {
        File folder = temporary.newFolder();
        FileRuntimeProfileRepository repository = new FileRuntimeProfileRepository(folder);
        RuntimeProfile profile = RuntimeProfilePresets.create("game", RuntimeProfilePreset.RECOMMENDED);
        repository.save(profile);
        RuntimeProfileEditDraft first = repository.openEditDraft("game");
        new FileRuntimeProfileRepository(folder).save(profile.withResolution("1920x1080"));
        byte[] other = Files.readAllBytes(new File(folder, "game.properties").toPath());
        try { first.publish(profile, () -> repository.save(profile)); fail(); }
        catch (IOException expected) { assertEquals("runtime_profile_edit_conflict", expected.getMessage()); }
        assertArrayEquals(other, Files.readAllBytes(new File(folder, "game.properties").toPath()));
        RuntimeProfileEditDraft deleted = repository.openEditDraft("game");
        repository.delete("game");
        try { deleted.publish(profile, () -> repository.save(profile)); fail(); }
        catch (IOException expected) { assertEquals("runtime_profile_edit_conflict", expected.getMessage()); }
        assertFalse(new File(folder, "game.properties").exists());
    }

    @Test public void failedPublicationRestoresExactInvalidSource() throws Exception {
        File folder = temporary.newFolder();
        FileRuntimeProfileRepository repository = new FileRuntimeProfileRepository(folder);
        RuntimeProfile profile = RuntimeProfilePresets.create("game", RuntimeProfilePreset.RECOMMENDED);
        repository.save(profile);
        File file = new File(folder, "game.properties");
        Properties raw = read(file); raw.remove("dinputEnabled"); write(file, raw);
        byte[] original = Files.readAllBytes(file.toPath());
        RuntimeProfileEditDraft draft = repository.openEditDraft("game");
        draft.set("dinputEnabled", "true"); RuntimeProfile fixed = draft.build();
        try { draft.publish(fixed, () -> { repository.save(fixed); throw new IOException("publication_failed"); }); fail(); }
        catch (IOException expected) { assertEquals("publication_failed", expected.getMessage()); }
        assertArrayEquals(original, Files.readAllBytes(file.toPath()));
    }

    @Test public void untrustedIdentityOldSchemaAndMapStructureAreRejectedWithoutWrites() throws Exception {
        File folder = temporary.newFolder();
        FileRuntimeProfileRepository repository = new FileRuntimeProfileRepository(folder);
        RuntimeProfile profile = RuntimeProfilePresets.create("game", RuntimeProfilePreset.RECOMMENDED);
        for (String[] change : new String[][] {{"schemaVersion", "4"}, {"id", "other"},
                {"containerId", "../outside"}, {"runtimeBackendType", "unknown"},
                {"environment.count", "999"}, {"environment.999.key", "unaccounted"}}) {
            repository.save(profile);
            File file = new File(folder, "game.properties");
            Properties raw = read(file); raw.setProperty(change[0], change[1]); write(file, raw);
            byte[] original = Files.readAllBytes(file.toPath());
            try { repository.openEditDraft("game"); fail(change[0]); } catch (IOException expected) { }
            assertArrayEquals(original, Files.readAllBytes(file.toPath()));
        }
        repository.save(profile);
        RuntimeProfileEditDraft draft = repository.openEditDraft("game");
        try { draft.publish(profile.withContainerId("other"), () -> repository.save(profile)); fail(); }
        catch (IOException expected) { assertEquals("runtime_profile_edit_binding_changed", expected.getMessage()); }
    }

    private Properties read(File file) throws IOException {
        Properties p = new Properties(); try (InputStream in = new FileInputStream(file)) { p.load(in); } return p;
    }
    private void write(File file, Properties p) throws IOException {
        try (OutputStream out = new FileOutputStream(file)) { p.store(out, null); }
    }
}
