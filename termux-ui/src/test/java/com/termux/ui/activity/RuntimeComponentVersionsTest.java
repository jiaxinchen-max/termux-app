package com.termux.ui.activity;

import com.termux.ui.components.index.ComponentDescriptor;
import com.termux.ui.components.index.ComponentIndex;
import com.termux.ui.components.index.ComponentIndexParser;
import com.termux.ui.domain.CustomRuntimeComponent;
import com.termux.ui.wine.domain.GameRuntimeBackendType;
import com.termux.ui.wine.domain.RuntimeTranslator;
import org.junit.Test;
import java.io.FileInputStream;
import static org.junit.Assert.*;

public class RuntimeComponentVersionsTest {
    private final GameRuntimeBackendType nativeBackend = GameRuntimeBackendType.GLIBC_TERMUX_BOX;
    private final GameRuntimeBackendType prootBackend = GameRuntimeBackendType.ROOTFS_PROOT;

    @Test public void patchedAsyncIsAnAdditionalChoiceAndVanilla1103IsUnchanged() throws Exception {
        ComponentDescriptor patched = index().find("shared-dxvk-verteck-1.10.3").get();
        for (RuntimeTranslator translator : RuntimeTranslator.values())
            assertTrue(RuntimeComponentVersions.accepts(patched, CustomRuntimeComponent.Kind.DXVK, prootBackend, translator));
        assertTrue(RuntimeComponentVersions.accepts(patched, CustomRuntimeComponent.Kind.DXVK, nativeBackend, null));
        assertEquals("2393d31e8f795264a7cfb38adab16da9feb1a67dbb494182657d57970fbea79d", patched.getSha256());
        assertEquals("dxvk_verteck_1.10.3", patched.getDisplayName());
        ComponentDescriptor vanilla = index().find("rootfs_dxvk_1.10.3").get();
        assertEquals("dxvk_1.10.3", vanilla.getDisplayName());
        assertEquals(1, vanilla.getVersion());
        assertEquals("8d1a3c912761b450c879f98478ae64f6f6639e40ce6848170a0f6b8596fd53c6", vanilla.getSha256());
    }

    @Test public void otherDirectXFamiliesAreNotMissingSelectionsButRealSelectionsRemainExact() {
        for (String dx : new String[]{"shared-dxvk-gplasync-2.7.1-1", "native-dxvk-async-2.0", "custom-dxvk-family-standard-native-one"}) {
            assertEquals("", RuntimeComponentVersions.selectionForKind(CustomRuntimeComponent.Kind.VKD3D, dx));
            assertEquals(dx, RuntimeComponentVersions.selectionForKind(CustomRuntimeComponent.Kind.DXVK, dx));
        }
        for (String vk : new String[]{"native-vkd3d", "custom-vkd3d-missing-build"}) {
            assertEquals("", RuntimeComponentVersions.selectionForKind(CustomRuntimeComponent.Kind.DXVK, vk));
            assertEquals(vk, RuntimeComponentVersions.selectionForKind(CustomRuntimeComponent.Kind.VKD3D, vk));
        }
        for (String builtin : new String[]{"wined3d", "rootfs-wined3d", "shared-wined3d-10.0"}) {
            assertEquals("", RuntimeComponentVersions.selectionForKind(CustomRuntimeComponent.Kind.VKD3D, builtin));
            assertEquals("", RuntimeComponentVersions.selectionForKind(CustomRuntimeComponent.Kind.DXVK, builtin));
        }
        assertEquals("", RuntimeComponentVersions.selectionForKind(CustomRuntimeComponent.Kind.VKD3D,
            "vendor-one", CustomRuntimeComponent.Kind.DXVK));
        assertEquals("vendor-missing", RuntimeComponentVersions.selectionForKind(CustomRuntimeComponent.Kind.VKD3D,
            "vendor-missing", CustomRuntimeComponent.Kind.VKD3D));
    }

    @Test public void installedComponentsNeverCrossRuntimeScopes() {
        CustomRuntimeComponent component = new CustomRuntimeComponent("custom-dxvk-native-one",
            CustomRuntimeComponent.Kind.DXVK, null, "DXVK one", 1, repeat('a'), nativeBackend);
        assertTrue(RuntimeComponentVersions.accepts(component, CustomRuntimeComponent.Kind.DXVK, nativeBackend, null));
        assertFalse(RuntimeComponentVersions.accepts(component, CustomRuntimeComponent.Kind.DXVK, prootBackend, null));
        assertFalse(RuntimeComponentVersions.accepts(component, CustomRuntimeComponent.Kind.VKD3D, nativeBackend, null));
    }

    @Test public void installedWineHonorsExistingPrefixTranslator() {
        CustomRuntimeComponent component = new CustomRuntimeComponent("custom-wine-proot-one",
            CustomRuntimeComponent.Kind.WINE, RuntimeTranslator.BOX64, "Wine one", 1, repeat('b'), prootBackend);
        assertTrue(RuntimeComponentVersions.accepts(component, CustomRuntimeComponent.Kind.WINE, prootBackend, RuntimeTranslator.BOX64));
        assertFalse(RuntimeComponentVersions.accepts(component, CustomRuntimeComponent.Kind.WINE, prootBackend, RuntimeTranslator.HANGOVER));
    }

    @Test public void nativeGraphicsVersionsAreIndividuallySelectable() throws Exception {
        ComponentIndex index = index();
        ComponentDescriptor dxvk = index.find("native-dxvk-gplasync-2.3").get();
        assertTrue(RuntimeComponentVersions.accepts(dxvk, CustomRuntimeComponent.Kind.DXVK, nativeBackend, null));
        assertEquals(dxvk.getId(), RuntimeComponentVersions.catalogSelectionId(dxvk, CustomRuntimeComponent.Kind.DXVK, nativeBackend));
        ComponentDescriptor wine = index.find("glibc_wine_9.3-vanilla").get();
        assertEquals(wine.getId(), RuntimeComponentVersions.catalogSelectionId(wine, CustomRuntimeComponent.Kind.WINE, nativeBackend));
    }

    @Test public void catalogFiltersInternalScriptsAndIncompatibleWine() throws Exception {
        ComponentIndex index = index();
        for (CustomRuntimeComponent.Kind kind : CustomRuntimeComponent.Kind.values()) {
            assertFalse(RuntimeComponentVersions.accepts(index.find("glibc_scripts_29").get(), kind, nativeBackend, null));
        }
        assertFalse(index.find(RuntimeComponentVersions.PREINSTALLED_HANGOVER).isPresent());
        ComponentDescriptor wine = index.find("rootfs_wine_10.0").get();
        assertTrue(RuntimeComponentVersions.accepts(wine, CustomRuntimeComponent.Kind.WINE, prootBackend, RuntimeTranslator.BOX64));
        assertFalse(RuntimeComponentVersions.accepts(wine, CustomRuntimeComponent.Kind.WINE, prootBackend, RuntimeTranslator.HANGOVER));
        for (String id : new String[] {"glibc_scripts_29", "glibc_fonts_1", "glibc_prefix-apps_3",
                "rootfs_ubuntu2604_hangover_pdb2_minimal"}) {
            for (CustomRuntimeComponent.Kind kind : CustomRuntimeComponent.Kind.values()) {
                assertFalse(RuntimeComponentVersions.accepts(index.find(id).get(), kind, nativeBackend, null));
                assertFalse(RuntimeComponentVersions.accepts(index.find(id).get(), kind, prootBackend, null));
            }
        }
        assertTrue(RuntimeComponentVersions.supports(CustomRuntimeComponent.Kind.TURNIP, prootBackend));
        assertFalse(RuntimeComponentVersions.supports(CustomRuntimeComponent.Kind.VKD3D, prootBackend));
    }

    @Test public void hangoverIsContainerProvidedAndCannotBeManuallyInstalled() {
        assertTrue(RuntimeComponentVersions.isPreinstalled("rootfs_hangover_11.16", prootBackend));
        assertFalse(RuntimeComponentVersions.isPreinstalled("rootfs_hangover_11.16", nativeBackend));
        assertFalse(RuntimeComponentVersions.isPreinstalled("rootfs_wine_10.0", prootBackend));
        assertFalse(RuntimeComponentVersions.allowsManualInstall(CustomRuntimeComponent.Kind.WINE,
            prootBackend, RuntimeTranslator.HANGOVER));
        assertTrue(RuntimeComponentVersions.allowsManualInstall(CustomRuntimeComponent.Kind.WINE,
            prootBackend, RuntimeTranslator.BOX64));
        assertTrue(RuntimeComponentVersions.allowsManualInstall(CustomRuntimeComponent.Kind.WINE, nativeBackend, null));
        CustomRuntimeComponent customHangover = new CustomRuntimeComponent("custom-wine-proot-hangover",
            CustomRuntimeComponent.Kind.WINE, RuntimeTranslator.HANGOVER, "custom", 1, repeat('a'), prootBackend);
        assertFalse(RuntimeComponentVersions.accepts(customHangover, CustomRuntimeComponent.Kind.WINE, prootBackend, null));
    }

    @Test public void hangoverOffersDxvkCatalogAndManualImportsButNotVkd3d() throws Exception {
        assertTrue(RuntimeComponentVersions.allowsManualInstall(CustomRuntimeComponent.Kind.DXVK, prootBackend, RuntimeTranslator.HANGOVER));
        assertFalse(RuntimeComponentVersions.allowsManualInstall(CustomRuntimeComponent.Kind.VKD3D, prootBackend, RuntimeTranslator.HANGOVER));
        for (String id : new String[]{"shared-dxvk-2.7.1", "shared-dxvk-gplasync-2.7.1-1"}) {
            assertTrue(RuntimeComponentVersions.accepts(index().find(id).get(), CustomRuntimeComponent.Kind.DXVK, prootBackend, RuntimeTranslator.HANGOVER));
        }
        CustomRuntimeComponent imported = new CustomRuntimeComponent("custom-dxvk-proot-one", CustomRuntimeComponent.Kind.DXVK,
            null, "custom", 1, repeat('a'), prootBackend);
        assertTrue(RuntimeComponentVersions.accepts(imported, CustomRuntimeComponent.Kind.DXVK, prootBackend, RuntimeTranslator.HANGOVER));
    }

    @Test public void eachNativeBox64BuildHasAnExactSelectableIdIncludingTheAutomaticDefault() throws Exception {
        ComponentIndex index = index();
        assertFalse(index.find("glibc_box64_0.2.7").isPresent());
        assertFalse(com.termux.ui.wine.runtime.NativeBox64Versions.isBuiltIn("glibc_box64_0.2.7"));
        for (String id : new String[] {"glibc_box64_0.2.8", "glibc_box64_0.3.8", "glibc_box64_0.4.4"}) {
            ComponentDescriptor build = index.find(id).get();
            assertTrue(RuntimeComponentVersions.accepts(build, CustomRuntimeComponent.Kind.BOX64, nativeBackend, null));
            assertFalse(RuntimeComponentVersions.accepts(build, CustomRuntimeComponent.Kind.BOX64, prootBackend, null));
            assertEquals(id, RuntimeComponentVersions.catalogSelectionId(build, CustomRuntimeComponent.Kind.BOX64, nativeBackend));
        }
    }

    @Test public void prebuiltProotBox64IsSelectableWithoutExposingOtherHiddenDependencies() throws Exception {
        for (String id : new String[]{"rootfs_box64_0.2.8", "rootfs_box64_0.3.8", "rootfs_box64_0.4.4"}) {
        ComponentDescriptor build = index().find(id).get();
        assertTrue("Keep the general component catalog clean", build.isHidden());
        assertTrue(RuntimeComponentVersions.accepts(build, CustomRuntimeComponent.Kind.BOX64, prootBackend, null));
        assertTrue(RuntimeComponentVersions.accepts(build, CustomRuntimeComponent.Kind.BOX64, prootBackend, RuntimeTranslator.BOX64));
        assertFalse(RuntimeComponentVersions.accepts(build, CustomRuntimeComponent.Kind.BOX64, prootBackend, RuntimeTranslator.HANGOVER));
        assertFalse(RuntimeComponentVersions.accepts(build, CustomRuntimeComponent.Kind.BOX64, nativeBackend, null));
        assertFalse(RuntimeComponentVersions.accepts(build, CustomRuntimeComponent.Kind.WINE, prootBackend, null));
        assertEquals(id, RuntimeComponentVersions.catalogSelectionId(build,
            CustomRuntimeComponent.Kind.BOX64, prootBackend));
        }
    }

    @Test public void box64DefaultsMatchEachRuntimeAndExplicitSelectionsRemainExact() {
        assertEquals("rootfs_box64_0.4.4", RuntimeComponentVersions.selectedBox64Id(prootBackend, ""));
        assertEquals("rootfs_box64_0.4.4", RuntimeComponentVersions.selectedBox64Id(prootBackend, null));
        assertEquals("glibc_box64_0.4.4", RuntimeComponentVersions.selectedBox64Id(nativeBackend, ""));
        assertEquals("glibc_box64_0.4.4", RuntimeComponentVersions.selectedBox64Id(nativeBackend, null));
        assertEquals("glibc_box64_0.2.8", RuntimeComponentVersions.selectedBox64Id(nativeBackend, "glibc_box64_0.2.8"));
        assertEquals("glibc_box64_0.4.4", RuntimeComponentVersions.selectedBox64Id(nativeBackend, "glibc_box64_0.4.4"));
        assertEquals("custom-box64-test", RuntimeComponentVersions.selectedBox64Id(prootBackend, "custom-box64-test"));
    }

    private ComponentIndex index() throws Exception {
        try (FileInputStream input = new FileInputStream("src/main/assets/termux-app-packages/index-v1.json")) {
            return new ComponentIndexParser().parse(input);
        }
    }
    private String repeat(char c) { return new String(new char[64]).replace('\0', c); }
}
