package com.termux.ui.components.index;

import com.termux.ui.wine.domain.GameRuntimeBackendType;

import org.junit.Test;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Guards the GameHub slot projection of the bundled catalog. */
public class ComponentCatalogProjectionTest {

    private static ComponentIndex bundledIndex() throws Exception {
        InputStream input = ComponentCatalogProjectionTest.class.getClassLoader()
            .getResourceAsStream("termux-app-packages/index-v1.json");
        assertTrue("bundled index must be available to tests", input != null);
        try (InputStream closeable = input) {
            return new ComponentIndexParser().parse(closeable);
        }
    }

    @Test
    public void sectionOrderFollowsFixedGameHubSlots() {
        assertEquals(List.of(ComponentType.IMAGE_FS, ComponentType.CONTAINER,
                ComponentType.GPU_DRIVER, ComponentType.DX_WRAPPER,
                ComponentType.TRANSLATOR, ComponentType.GENERAL_COMPONENT,
                ComponentType.RUNTIME_SUPPORT),
            List.of(ComponentType.values()));
    }

    @Test
    public void bundledResourcesMapToTheirGameHubSlot() throws Exception {
        ComponentIndex index = bundledIndex();
        assertEquals(ComponentType.CONTAINER,
            index.find("glibc_wine_9.3-vanilla").get().getType());
        assertEquals(ComponentType.GPU_DRIVER, index.find("native-turnip-v4").get().getType());
        assertEquals(ComponentType.GPU_DRIVER, index.find("virgl-mesa").get().getType());
        assertEquals(ComponentType.DX_WRAPPER, index.find("native-dxvk-gplasync-2.3").get().getType());
        assertEquals(ComponentType.DX_WRAPPER, index.find("wined3d").get().getType());
        assertEquals(ComponentType.TRANSLATOR, index.find("glibc_box64_0.2.8").get().getType());
        assertEquals(ComponentType.TRANSLATOR,
            index.find("glibc_box64_0.4.4").get().getType());
        assertFalse(index.find("glibc_box64_0.4.4").get().isBase());
        assertEquals("box64_0.2.8", index.find("glibc_box64_0.2.8").get().getDisplayName());
        assertEquals("box64_0.4.4",
            index.find("glibc_box64_0.4.4").get().getDisplayName());
        assertFalse(index.find("rootfs_hangover_11.16").isPresent());
        assertEquals(ComponentType.IMAGE_FS,
            index.find("rootfs_ubuntu2604_hangover_pdb2_minimal").get().getType());
        assertEquals(ComponentType.RUNTIME_SUPPORT,
            index.find("glibc_scripts_29").get().getType());
        assertFalse(index.find("termux-glibc").isPresent());
    }

    @Test
    public void glibcAndRootfsRuntimeNamesFollowComponentUnderscoreVersion() throws Exception {
        // Selectable runtimes retain the component/version label. Internal images and
        // prefix assets use descriptive names and are covered by readable-identity checks.
        for (ComponentDescriptor descriptor : bundledIndex().getComponents()) {
            if (descriptor.isHidden()) continue;
            String id = descriptor.getId();
            if (id.startsWith("native-")) {
                assertEquals(id, descriptor.getProfileValue());
                assertFalse(indexHasFamily(descriptor));
                continue;
            }
            // Shared DirectX/OpenGL components use their upstream release labels.
            // Their identities are covered below and by the family-specific tests.
            if (!(id.startsWith("glibc_") || id.startsWith("rootfs_") ||
                    id.equals("virgl-mesa") || id.equals("wined3d"))) continue;
            String expectedPrefix = id.replaceFirst("^(glibc|rootfs)_", "");
            String name = descriptor.getDisplayName();
            assertTrue(id + " -> " + name, name.matches("[a-z0-9-]+_[0-9][0-9A-Za-z.-]*"));
            if (!expectedPrefix.equals(id)) {
                assertEquals(expectedPrefix, name);
            } else {
                assertTrue(id + " -> " + name, name.startsWith(id + "_"));
            }
        }
    }

    @Test
    public void everyComponentCarriesReadableIdentity() throws Exception {
        for (ComponentDescriptor descriptor : bundledIndex().getComponents()) {
            // A consumer-facing displayName is required, but it may legitimately coincide with the
            // id for components whose simplest name/version IS already clean (e.g. "dxvk",
            // "turnip") -- the product rule is "no implementation-detail jargon", not "must differ
            // from the id". So we only assert the surrounding identity fields are populated.
            assertFalse(descriptor.getDisplayName().trim().isEmpty());
            assertFalse(descriptor.getVersionName().trim().isEmpty());
            assertFalse(descriptor.getSummary().trim().isEmpty());
            assertFalse(descriptor.getFramework().trim().isEmpty());
        }
    }

    @Test
    public void internalSupportPackagesAreNeverUserSelectable() throws Exception {
        for (ComponentDescriptor descriptor : bundledIndex().getComponents()) {
            if (descriptor.getType() == ComponentType.RUNTIME_SUPPORT ||
                descriptor.getType() == ComponentType.GENERAL_COMPONENT ||
                descriptor.getType() == ComponentType.IMAGE_FS) {
                assertFalse("internal package must not appear in profile selectors: " +
                    descriptor.getId(), descriptor.isSelectable());
            }
        }
    }

    @Test
    public void selectorsOnlyOfferComponentsForTheRequestedBackend() throws Exception {
        ComponentIndex index = bundledIndex();
        List<String> glibcContainers = new ArrayList<>();
        for (ComponentDescriptor descriptor : index.selectable(ComponentType.CONTAINER,
            GameRuntimeBackendType.GLIBC_TERMUX_BOX)) {
            glibcContainers.add(descriptor.getId());
            assertTrue(descriptor.supportsBackend(GameRuntimeBackendType.GLIBC_TERMUX_BOX));
        }
        assertTrue(glibcContainers.contains("glibc_wine_9.3-vanilla"));
        assertEquals("recommended Wine must be offered first",
            "glibc_wine_10.0", glibcContainers.get(0));
        assertTrue("RootFS ImageFS source is not a selectable container",
            index.selectable(ComponentType.CONTAINER,
                GameRuntimeBackendType.ROOTFS_PROOT).isEmpty());
    }

    @Test
    public void unavailableGameHubSlotsHaveNoDownloadableEntry() throws Exception {
        for (ComponentDescriptor descriptor : bundledIndex().getComponents()) {
            String id = descriptor.getId().toLowerCase();
            if (id.contains("vkd3d")) assertEquals("native-vkd3d", id);
            assertFalse("FEX has no verified delivery yet", id.contains("fex"));
            assertFalse("Steam client has no verified delivery yet", id.contains("steam"));
        }
    }

    private static boolean indexHasFamily(ComponentDescriptor d) { return d.getId().equals("turnip") || d.getId().equals("dxvk"); }

    @Test
    public void prefixAppsStaysOneArchiveInsteadOfFakeMembers() throws Exception {
        ComponentIndex index = bundledIndex();
        assertEquals(ComponentType.GENERAL_COMPONENT,
            index.find("glibc_prefix-apps_3").get().getType());
        assertFalse(index.find("prefix-apps").isPresent());
        assertFalse(index.find("mono").isPresent());
        assertFalse(index.find("gecko").isPresent());
        assertFalse(index.find("physx").isPresent());
        assertFalse(index.find("fonts").isPresent());
    }
}
