package com.termux.ui.wine.runtime;

import com.termux.ui.api.RuntimeComponentVariant;
import com.termux.ui.components.index.ComponentIndex;
import com.termux.ui.domain.CustomRuntimeComponent;
import com.termux.ui.wine.domain.OpenGLComponents;
import com.termux.ui.wine.domain.RuntimeProfile;
import java.util.List;
import java.util.Locale;

/** Saved DirectX identity and labels; these do not claim that a version is installed. */
public final class DirectXDisplayNames {
    private DirectXDisplayNames() { }

    public static boolean isDirectX(CustomRuntimeComponent.Kind kind) {
        return kind == CustomRuntimeComponent.Kind.DXVK || kind == CustomRuntimeComponent.Kind.VKD3D
            || kind == CustomRuntimeComponent.Kind.WINED3D;
    }

    public static CustomRuntimeComponent.Kind kindOf(String id) {
        if (id == null) return null;
        String value = id.toLowerCase(Locale.ROOT);
        if (OpenGLComponents.usesWineD3d(id)) return CustomRuntimeComponent.Kind.WINED3D;
        if (value.equals("native-vkd3d") || value.startsWith("custom-vkd3d-")) return CustomRuntimeComponent.Kind.VKD3D;
        if (value.startsWith("native-dxvk-") || value.startsWith("shared-dxvk-")
                || value.startsWith("custom-dxvk-")) return CustomRuntimeComponent.Kind.DXVK;
        return null;
    }

    public static String resolve(RuntimeProfile profile, List<CustomRuntimeComponent> custom,
            List<RuntimeComponentVariant> installed, ComponentIndex index, String builtinLabel) {
        String id = profile.getDxWrapper();
        if ("wined3d".equals(id) || "rootfs-wined3d".equals(id)) return "WineD3D · " + builtinLabel;
        for (CustomRuntimeComponent entry : custom) {
            if (isDirectX(entry.getKind()) && entry.getBackendType() == profile.getRuntimeBackendType()
                    && entry.getId().equals(id)) return entry.getDisplayName();
        }
        // Catalog names include the release version and the GPL Async family.
        if (index.find(id).filter(entry -> entry.supportsBackend(profile.getRuntimeBackendType())).isPresent())
            return index.find(id).get().getDisplayName();
        for (RuntimeComponentVariant entry : installed) {
            if (isDirectX(entry.getKind()) && entry.getBackendType() == profile.getRuntimeBackendType()
                    && entry.getId().equals(id)) return entry.getDisplayName();
        }
        return id;
    }
}
