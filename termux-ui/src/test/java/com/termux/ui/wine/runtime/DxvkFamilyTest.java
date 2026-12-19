package com.termux.ui.wine.runtime;

import com.termux.ui.wine.domain.DxvkFamily;
import com.termux.ui.wine.domain.GameRuntimeBackendType;
import com.termux.ui.wine.domain.SharedDxvkComponents;
import com.termux.ui.domain.CustomRuntimeComponent;
import com.termux.ui.activity.RuntimeComponentVersions;
import com.termux.ui.components.index.*;
import java.io.FileInputStream;
import org.junit.Test;
import static org.junit.Assert.*;

public class DxvkFamilyTest {
    @Test public void catalogsPartitionWithoutLosingApplicableVersions() throws Exception {
        ComponentIndex index;
        try (FileInputStream input = new FileInputStream("src/main/assets/termux-app-packages/index-v1.json")) {
            index = new ComponentIndexParser().parse(input);
        }
        for (GameRuntimeBackendType backend : GameRuntimeBackendType.values()) {
            int normal = 0, gpl = 0;
            for (String id : SharedDxvkComponents.ids()) {
                ComponentDescriptor entry = index.find(id).get();
                assertTrue(RuntimeComponentVersions.accepts(entry, CustomRuntimeComponent.Kind.DXVK, backend, null));
                DxvkFamily actual = DxvkFamily.of(id, entry.getDisplayName());
                assertEquals(id, RuntimeComponentVersions.catalogSelectionId(entry, CustomRuntimeComponent.Kind.DXVK, backend));
                if (id.startsWith("shared-dxvk-gplasync-")) { assertEquals(DxvkFamily.GPL_ASYNC, actual); gpl++; }
                else { assertEquals(DxvkFamily.STANDARD, actual); normal++; }
            }
            assertTrue(normal > 0); assertTrue(gpl > 0);
            assertEquals(SharedDxvkComponents.ids().size(), normal + gpl);
        }
    }

    @Test public void oldAndNativeRecordsKeepTheirFamily() {
        for (String id : new String[]{"native-dxvk-gplasync-2.3", "DXVK-GPL-ASYNC-3.1", "custom-dxvk-native-gplasync-two"})
            assertEquals(DxvkFamily.GPL_ASYNC, DxvkFamily.of(id, ""));
        assertEquals(DxvkFamily.GPL_ASYNC, DxvkFamily.of("custom-dxvk-proot-old", "DXVK GPL Async 2.3"));
        for (String id : new String[]{"native-dxvk-async-2.0", "native-dxvk-dev", "custom-dxvk-proot-old"})
            assertEquals(DxvkFamily.STANDARD, DxvkFamily.of(id, "Old component"));
        assertEquals(DxvkFamily.STANDARD, DxvkFamily.of(null, null));
    }

    @Test public void importFamilyMarkerSurvivesNamesAndReinstall() {
        for (DxvkFamily family : DxvkFamily.values()) {
            String id = family.customIdPrefix() + "native-my-build";
            CustomRuntimeComponent entry = new CustomRuntimeComponent(id, CustomRuntimeComponent.Kind.DXVK,
                null, "My build", 1, new String(new char[64]).replace('\0', 'a'), GameRuntimeBackendType.GLIBC_TERMUX_BOX);
            assertEquals(family, DxvkFamily.of(entry.getId(), entry.getDisplayName()));
        }
        assertEquals(DxvkFamily.STANDARD, DxvkFamily.of("custom-dxvk-family-standard-native-gplasync", "GPL Async"));
        assertEquals(DxvkFamily.GPL_ASYNC, DxvkFamily.of("custom-dxvk-family-gplasync-proot-one", "ordinary name"));
    }

    @Test public void turnipAliasKeepsExactResourcesAndLegacyDriverDistinct() throws Exception {
        ComponentIndex index;
        try (FileInputStream input = new FileInputStream("src/main/assets/termux-app-packages/index-v1.json")) {
            index = new ComponentIndexParser().parse(input);
        }
        ComponentDescriptor modern = index.find(NativeTurnipVersions.MESA_27).get();
        assertEquals("Turnip v6.6", NativeTurnipVersions.displayName(modern.getId()));
        assertEquals(NativeTurnipVersions.displayName(modern.getId()), modern.getDisplayName());
        assertEquals("71e2b27c74160e1e3ce98db22c66acab32133aa01d97d68047417fdeadd2bd2e", modern.getSha256());
        ComponentDescriptor old = index.find("native-turnip-v6.5").get();
        assertEquals("turnip-v6.5", old.getDisplayName());
        assertEquals("Mesa 24.1-devel (Turnip v6.5)", NativeTurnipVersions.displayName(old.getId()));
    }
}
