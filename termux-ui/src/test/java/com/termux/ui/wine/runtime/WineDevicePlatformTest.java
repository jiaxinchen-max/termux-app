package com.termux.ui.wine.runtime;

import com.termux.ui.components.index.ComponentIndex;
import com.termux.ui.components.index.ComponentIndexParser;
import com.termux.ui.wine.data.FileRuntimeProfileRepository;
import com.termux.ui.wine.domain.*;
import com.termux.ui.data.GameStoragePaths;
import java.io.File;
import java.io.InputStream;
import java.util.Set;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class WineDevicePlatformTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test public void emulatorOverridesGpuOrSocAndBrandsNeverImplyGpu() {
        assertEquals(WineDevicePlatform.OTHER, WineDevicePlatform.classify("ranchu", "sdk_gphone64_arm64", "Qualcomm SM8350", "Adreno 660"));
        assertEquals(WineDevicePlatform.OTHER, WineDevicePlatform.classify("goldfish", "emulator", "", "Mali-G78"));
        assertEquals(WineDevicePlatform.OTHER, WineDevicePlatform.classify("cutf_cvm", "vsoc_arm64", "", ""));
        for (String device : new String[]{"Xiaomi 11", "Samsung Galaxy", "MediaTek", "Exynos"})
            assertEquals(device, WineDevicePlatform.OTHER, WineDevicePlatform.classify("", device, "", ""));
        assertEquals(WineDevicePlatform.OTHER, WineDevicePlatform.classify(null, null, null, null));
        assertEquals(WineDevicePlatform.OTHER, WineDevicePlatform.classify("", "", "", "Mali Adreno"));
    }

    @Test public void explicitGpuWinsAndQualcommSocIsRecognizedWithoutBrandGuessing() {
        for (String gpu : new String[]{"Adreno (TM) 660", "libGLESv2_adreno.so", "freedreno"})
            assertEquals(WineDevicePlatform.QUALCOMM, WineDevicePlatform.classify("", "", "", gpu));
        for (String soc : new String[]{"Qualcomm SM8350", "qcom", "msm8998", "sdm845", "SM8550"})
            assertEquals(soc, WineDevicePlatform.QUALCOMM, WineDevicePlatform.classify("", "", soc, ""));
        for (String gpu : new String[]{"Mali-G78", "libGLES_mali.so", "Immortalis-G720"})
            assertEquals(WineDevicePlatform.MALI, WineDevicePlatform.classify("", "", "", gpu));
        assertEquals(WineDevicePlatform.MALI, WineDevicePlatform.classify("qcom", "", "", "Mali-G78"));
        assertEquals(WineDevicePlatform.OTHER, WineDevicePlatform.classify("", "", "notqualcomm smarthardware", ""));
    }

    @Test public void defaultsUseExactRequestedVersionsAndEveryDependencyIsPublished() throws Exception {
        ComponentIndex index;
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("termux-app-packages/index-v1.json")) {
            index = new ComponentIndexParser().parse(input);
        }
        for (WineDevicePlatform platform : WineDevicePlatform.values()) {
            RuntimeProfile p = RuntimeProfilePresets.create("game", RuntimeProfilePreset.RECOMMENDED, platform);
            Set<String> ids = new GlibcTermuxBoxBackend().requiredComponentIds(p);
            for (String id : ids) assertTrue(platform + ": " + id, index.find(id).isPresent());
            if (platform == WineDevicePlatform.QUALCOMM) {
                assertEquals("native-turnip-mesa-27.0.0-20261129-r1", p.getGraphicsDriver());
                assertEquals("shared-dxvk-gplasync-2.7.1-1", p.getDxWrapper());
            } else if (platform == WineDevicePlatform.MALI) {
                assertEquals(VortekComponents.ID, p.getGraphicsDriver());
                assertEquals("shared-dxvk-verteck-1.10.3", p.getDxWrapper());
                assertFalse(ids.stream().anyMatch(id -> id.contains("turnip")));
            } else {
                assertEquals(OpenGLComponents.CLIENTS.get(0), p.getGraphicsDriver());
                assertEquals("wined3d", p.getDxWrapper());
                assertTrue(ids.contains(OpenGLComponents.DEFAULT_HOST));
                assertFalse(ids.contains(ZinkComponents.DEFAULT_ID));
                assertFalse(p.getEnvironment().containsKey("ZINK_DESCRIPTORS"));
            }
            assertEquals(platform != WineDevicePlatform.OTHER, ZinkComponents.enabled(p));
        }
    }

    @Test public void desktopUsesPlatformOnlyAtCreationAndKeepsSavedChoices() throws Exception {
        for (WineDevicePlatform platform : WineDevicePlatform.values()) {
            File files = temp.newFolder();
            String id = NativeWineDesktop.ensure(files, "Desktop", platform);
            FileRuntimeProfileRepository profiles = new FileRuntimeProfileRepository(new GameStoragePaths(files).getProfilesDirectory());
            RuntimeProfile initial = profiles.find(id).get();
            assertEquals(RuntimeProfilePresets.create(id, RuntimeProfilePreset.RECOMMENDED, platform).getGraphicsDriver(), initial.getGraphicsDriver());
            RuntimeProfile edited = RuntimeProfilePresets.create(id, RuntimeProfilePreset.RECOMMENDED, WineDevicePlatform.OTHER);
            profiles.save(edited);
            NativeWineDesktop.ensure(files, "Desktop", WineDevicePlatform.QUALCOMM);
            assertEquals(edited.getGraphicsDriver(), profiles.find(id).get().getGraphicsDriver());
            assertEquals(edited.getEnvironment(), profiles.find(id).get().getEnvironment());
        }
    }

    @Test public void vortekRequiresExplicitZinkSelection() {
        RuntimeProfile p = new RuntimeProfile("game", "glibc_wine_10.0", VortekComponents.ID,
            "shared-dxvk-verteck-1.10.3", "alsa", "1280x720", "INTERMEDIATE",
            java.util.Collections.emptyMap(), "xinput", java.util.Collections.emptyMap());
        assertEquals("zink_selection_required", assertThrows(IllegalArgumentException.class,
            () -> new GlibcTermuxBoxBackend().requiredComponentIds(p)).getMessage());
    }
}
