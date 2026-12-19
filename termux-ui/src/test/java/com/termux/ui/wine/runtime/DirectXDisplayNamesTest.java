package com.termux.ui.wine.runtime;

import com.termux.ui.components.index.*;
import com.termux.ui.domain.CustomRuntimeComponent;
import com.termux.ui.wine.domain.*;
import java.io.FileInputStream;
import java.util.*;
import org.junit.*;
import static org.junit.Assert.*;

public class DirectXDisplayNamesTest {
    private ComponentIndex index;
    @Before public void setup() throws Exception {
        try(FileInputStream input=new FileInputStream("src/main/assets/termux-app-packages/index-v1.json")) {
            index=new ComponentIndexParser().parse(input);
        }
    }
    private RuntimeProfile profile(String dx,GameRuntimeBackendType backend) {
        RuntimeProfile p=RuntimeProfilePresets.create("game",RuntimeProfilePreset.RECOMMENDED);
        return new RuntimeProfile(p.getId(),p.getWinePackage(),p.getGraphicsDriver(),dx,p.getAudioDriver(),p.getResolution(),
            p.getBox64Preset(),p.getEnvironment(),p.getInputProfileId(),p.getLaunchExecutionMode(),p.getComponentVersions(),backend,
            backend==GameRuntimeBackendType.ROOTFS_PROOT ? GameContainer.ROOTFS_RUNTIME_PACKAGE : "",
            backend==GameRuntimeBackendType.ROOTFS_PROOT ? "container-game" : "default");
    }
    @Test public void cardsUseExactSavedFamilyAndVersionAndDoNotDefaultMissingSelections() {
        for(String id:new String[]{"shared-dxvk-3.2.1","shared-dxvk-gplasync-2.7.1-1","native-vkd3d","shared-wined3d-10.0"})
            assertEquals(index.find(id).get().getDisplayName(),DirectXDisplayNames.resolve(profile(id,GameRuntimeBackendType.GLIBC_TERMUX_BOX),
                Collections.emptyList(),Collections.emptyList(),index,"Built-in"));
        assertEquals("custom-vkd3d-missing",DirectXDisplayNames.resolve(profile("custom-vkd3d-missing",GameRuntimeBackendType.GLIBC_TERMUX_BOX),
            Collections.emptyList(),Collections.emptyList(),index,"Built-in"));
    }
    @Test public void wineBuiltinIsExplicitAndCustomNamesHonorTheBackend() {
        assertEquals("WineD3D · Built-in",DirectXDisplayNames.resolve(profile("rootfs-wined3d",GameRuntimeBackendType.ROOTFS_PROOT),
            Collections.emptyList(),Collections.emptyList(),index,"Built-in"));
        CustomRuntimeComponent custom=new CustomRuntimeComponent("custom-dxvk-local",CustomRuntimeComponent.Kind.DXVK,null,
            "My DXVK 2.3",1,String.join("",Collections.nCopies(64,"a")),GameRuntimeBackendType.GLIBC_TERMUX_BOX);
        assertEquals("My DXVK 2.3",DirectXDisplayNames.resolve(profile(custom.getId(),GameRuntimeBackendType.GLIBC_TERMUX_BOX),
            Arrays.asList(custom),Collections.emptyList(),index,"Built-in"));
        assertEquals(custom.getId(),DirectXDisplayNames.resolve(profile(custom.getId(),GameRuntimeBackendType.ROOTFS_PROOT),
            Arrays.asList(custom),Collections.emptyList(),index,"Built-in"));
    }
}
