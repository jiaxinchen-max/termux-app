package com.termux.ui.wine.domain;

import com.termux.ui.wine.data.FileRuntimeProfileRepository;
import com.termux.ui.wine.runtime.GameContainerProfileResolver;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.util.Collections;
import static org.junit.Assert.*;

public class WineVirtualDesktopTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void legacyProfileDefaultsToDesktopAndCopiesKeepOtherSelections() {
        RuntimeProfile original = RuntimeProfilePresets.create("desktop-test", RuntimeProfilePreset.RECOMMENDED)
            .withInputApis(false, true);
        assertTrue(original.isVirtualDesktopEnabled());
        assertFalse(original.getEnvironment().containsKey(RuntimeProfile.VIRTUAL_DESKTOP_ENV));
        RuntimeProfile direct = original.withVirtualDesktopEnabled(false);
        assertFalse(direct.isVirtualDesktopEnabled());
        assertFalse(direct.isXinputEnabled());
        assertTrue(direct.isDinputEnabled());
        assertEquals(original.getWinePackage(), direct.getWinePackage());
        assertEquals(original.getContainerId(), direct.getContainerId());
        for (String key : original.getEnvironment().keySet())
            assertEquals(original.getEnvironment().get(key), direct.getEnvironment().get(key));
        assertTrue(direct.withVirtualDesktopEnabled(true).isVirtualDesktopEnabled());
        assertTrue(original.isVirtualDesktopEnabled());
        assertEquals("environment." + RuntimeProfile.VIRTUAL_DESKTOP_ENV,
            RuntimeProfileDiff.between(original, direct).get(0).getField());
    }

    @Test public void storageAndLastSuccessKeepIndependentProgramChoices() throws Exception {
        FileRuntimeProfileRepository repository = new FileRuntimeProfileRepository(temporary.newFolder());
        RuntimeProfile profile = RuntimeProfilePresets.create("desktop-a", RuntimeProfilePreset.RECOMMENDED);
        repository.saveLastSuccessful(profile);
        repository.save(profile.withVirtualDesktopEnabled(false));
        repository.save(RuntimeProfilePresets.create("desktop-b", RuntimeProfilePreset.RECOMMENDED));
        assertFalse(repository.find("desktop-a").get().isVirtualDesktopEnabled());
        assertTrue(repository.findLastSuccessful("desktop-a").get().isVirtualDesktopEnabled());
        assertTrue(repository.find("desktop-b").get().isVirtualDesktopEnabled());
    }

    @Test public void containerEnvironmentCannotChangeProgramDefaultOrExplicitSelection() {
        RuntimeProfile profile = RuntimeProfilePresets.create("desktop-test", RuntimeProfilePreset.RECOMMENDED)
            .withContainerId("shared-container");
        GameContainer container = new GameContainer("shared-container", "Shared",
            GameRuntimeBackendType.GLIBC_TERMUX_BOX, "", RuntimeTranslator.BOX64,
            profile.getWinePackage(), profile.getGraphicsDriver(), profile.getDxWrapper(), profile.getAudioDriver(),
            profile.getResolution(), profile.getBox64Preset(), Collections.singletonMap(RuntimeProfile.VIRTUAL_DESKTOP_ENV, "0"));
        GameContainerProfileResolver resolver = new GameContainerProfileResolver();
        assertTrue(resolver.resolve(profile, container).isVirtualDesktopEnabled());
        assertFalse(resolver.resolve(profile.withVirtualDesktopEnabled(false), container).isVirtualDesktopEnabled());
    }

    @Test(expected = IllegalArgumentException.class) public void invalidDesktopOptionIsRejected() {
        RuntimeProfile p = RuntimeProfilePresets.create("desktop-test", RuntimeProfilePreset.RECOMMENDED);
        new RuntimeProfile(p.getId(), p.getWinePackage(), p.getGraphicsDriver(), p.getDxWrapper(),
            p.getAudioDriver(), p.getResolution(), p.getBox64Preset(),
            Collections.singletonMap(RuntimeProfile.VIRTUAL_DESKTOP_ENV, "disabled"),
            p.getInputProfileId(), p.getComponentVersions());
    }
}
