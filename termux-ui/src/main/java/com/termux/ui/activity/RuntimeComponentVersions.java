package com.termux.ui.activity;

import com.termux.ui.wine.domain.ProotBox64Versions;
import com.termux.ui.components.index.ComponentDescriptor;
import com.termux.ui.domain.CustomRuntimeComponent;
import com.termux.ui.wine.domain.GameRuntimeBackendType;
import com.termux.ui.wine.domain.RuntimeTranslator;
import com.termux.ui.wine.runtime.NativeBox64Versions;
import com.termux.ui.wine.runtime.GlibcTermuxBoxBackend;

/** One scope policy for component management and per-game selection. */
public final class RuntimeComponentVersions {
    private RuntimeComponentVersions() { }

    public static final String PREBUILT_PROOT_BOX64 = ProotBox64Versions.DEFAULT_ID;

    /** Resolve the displayed default without changing the game's stored selection. */
    public static String selectedBox64Id(GameRuntimeBackendType backend, String value) {
        if (backend == GameRuntimeBackendType.GLIBC_TERMUX_BOX) return NativeBox64Versions.selectedId(value);
        return ProotBox64Versions.selectedId(value);
    }

    public static final String PREINSTALLED_HANGOVER = "rootfs_hangover_11.16";

    /** An unrelated graphics family is not a missing selection on this version page. */
    public static String selectionForKind(CustomRuntimeComponent.Kind kind, String current) {
        return selectionForKind(kind, current, com.termux.ui.wine.runtime.DirectXDisplayNames.kindOf(current));
    }

    public static String selectionForKind(CustomRuntimeComponent.Kind kind, String current,
            CustomRuntimeComponent.Kind actualKind) {
        if (com.termux.ui.wine.runtime.DirectXDisplayNames.isDirectX(kind) && actualKind != null
                && kind != actualKind) return "";
        if (kind == CustomRuntimeComponent.Kind.VORTEK &&
            !com.termux.ui.wine.domain.VortekComponents.uses(current)) return "";
        if (kind == CustomRuntimeComponent.Kind.WINED3D &&
            !com.termux.ui.wine.domain.OpenGLComponents.usesWineD3d(current)) return "";
        if (kind == CustomRuntimeComponent.Kind.VIRGL_CLIENT &&
            !com.termux.ui.wine.domain.OpenGLComponents.usesVirgl(current)) return "";
        return current;
    }

    public static boolean isPreinstalled(String id, GameRuntimeBackendType backend) {
        return backend == GameRuntimeBackendType.ROOTFS_PROOT && PREINSTALLED_HANGOVER.equals(id);
    }

    public static boolean allowsManualInstall(CustomRuntimeComponent.Kind kind,
            GameRuntimeBackendType backend, RuntimeTranslator locked) {
        if (backend == GameRuntimeBackendType.ROOTFS_PROOT && locked == RuntimeTranslator.HANGOVER &&
            kind == CustomRuntimeComponent.Kind.VKD3D) return false;
        if (kind == CustomRuntimeComponent.Kind.WINED3D || kind == CustomRuntimeComponent.Kind.VIRGL_CLIENT ||
            kind == CustomRuntimeComponent.Kind.VIRGL_HOST || kind == CustomRuntimeComponent.Kind.ZINK || kind == CustomRuntimeComponent.Kind.VORTEK) return false;
        return !(kind == CustomRuntimeComponent.Kind.WINE && backend == GameRuntimeBackendType.ROOTFS_PROOT
            && locked == RuntimeTranslator.HANGOVER);
    }

    public static String displayName(CustomRuntimeComponent.Kind kind) {
        switch (kind) {
            case WINE: return "Wine";
            case BOX64: return "Box64";
            case TURNIP: return "Turnip";
            case ZINK: return "OpenGL (Zink)";
            case VORTEK: return "Vortek";
            case WINED3D: return "WineD3D";
            case VIRGL_CLIENT: return "Mesa VirGL";
            case VIRGL_HOST: return "VirGLRenderer";
            default: return kind.name();
        }
    }

    public static boolean supports(CustomRuntimeComponent.Kind kind, GameRuntimeBackendType backend) {
        if (kind == null || backend == null) return false;
        return backend == GameRuntimeBackendType.GLIBC_TERMUX_BOX ||
            (backend == GameRuntimeBackendType.ROOTFS_PROOT &&
                (kind == CustomRuntimeComponent.Kind.WINE || kind == CustomRuntimeComponent.Kind.BOX64 ||
                    kind == CustomRuntimeComponent.Kind.DXVK || kind == CustomRuntimeComponent.Kind.TURNIP || kind == CustomRuntimeComponent.Kind.WINED3D ||
                    kind == CustomRuntimeComponent.Kind.VIRGL_CLIENT || kind == CustomRuntimeComponent.Kind.VIRGL_HOST || kind == CustomRuntimeComponent.Kind.ZINK || kind == CustomRuntimeComponent.Kind.VORTEK));
    }

    public static boolean accepts(CustomRuntimeComponent entry, CustomRuntimeComponent.Kind kind,
                                  GameRuntimeBackendType backend, RuntimeTranslator locked) {
        return !(backend == GameRuntimeBackendType.ROOTFS_PROOT && locked == RuntimeTranslator.HANGOVER &&
                kind == CustomRuntimeComponent.Kind.WINED3D)
            && !(backend == GameRuntimeBackendType.ROOTFS_PROOT && kind == CustomRuntimeComponent.Kind.WINE
                && entry.getTranslator() == RuntimeTranslator.HANGOVER)
            && supports(kind, backend) && entry.getKind() == kind && entry.getBackendType() == backend &&
            (kind != CustomRuntimeComponent.Kind.WINE || locked == null || entry.getTranslator() == locked);
    }

    public static boolean accepts(ComponentDescriptor entry, CustomRuntimeComponent.Kind kind,
                                  GameRuntimeBackendType backend, RuntimeTranslator locked) {
        boolean nativeBox64 = kind == CustomRuntimeComponent.Kind.BOX64 &&
            backend == GameRuntimeBackendType.GLIBC_TERMUX_BOX && NativeBox64Versions.isBuiltIn(entry.getId());
        boolean prootBox64 = kind == CustomRuntimeComponent.Kind.BOX64 &&
            backend == GameRuntimeBackendType.ROOTFS_PROOT && ProotBox64Versions.isBuiltIn(entry.getId());
        if ((entry.isHidden() && !nativeBox64 && !prootBox64) || !supports(kind, backend) || !entry.supportsBackend(backend)) return false;
        String id = entry.getId();
        String group = com.termux.ui.components.index.ComponentMenuCatalog.get().group(id);
        if (group == null || !menuKind(group, kind)) return false;
        if (kind == CustomRuntimeComponent.Kind.VORTEK) return com.termux.ui.wine.domain.VortekComponents.uses(id);
        if (kind == CustomRuntimeComponent.Kind.ZINK) return com.termux.ui.wine.domain.ZinkComponents.isBuiltIn(id);
        if (kind == CustomRuntimeComponent.Kind.WINED3D) return locked != RuntimeTranslator.HANGOVER &&
            com.termux.ui.wine.domain.OpenGLComponents.isWineD3d(id);
        if (kind == CustomRuntimeComponent.Kind.VIRGL_CLIENT) return com.termux.ui.wine.domain.OpenGLComponents.isClient(id);
        if (kind == CustomRuntimeComponent.Kind.VIRGL_HOST) return com.termux.ui.wine.domain.OpenGLComponents.isHost(id);
        if (backend == GameRuntimeBackendType.ROOTFS_PROOT) {
            switch (kind) {
                case WINE:
                    return (id.startsWith("rootfs_wine_") || id.startsWith("rootfs_proton_")) &&
                        (locked == null || locked == RuntimeTranslator.BOX64);
                case BOX64: return prootBox64 && (locked == null || locked == RuntimeTranslator.BOX64);
                case TURNIP: return com.termux.ui.wine.domain.TurnipComponents.isBuiltIn(id);
                case DXVK: return id.startsWith("rootfs_dxvk_") || com.termux.ui.wine.domain.SharedDxvkComponents.isBuiltIn(id);
                default: return false;
            }
        }
        switch (kind) {
            case WINE: return id.startsWith("glibc_wine_") || id.startsWith("glibc_proton_");
            case BOX64: return NativeBox64Versions.isBuiltIn(id);
            case DXVK: return GlibcTermuxBoxBackend.isNativeDx(id) && !id.equals("native-vkd3d");
            case VKD3D: return id.equals("native-vkd3d");
            case TURNIP: return GlibcTermuxBoxBackend.isNativeTurnip(id);
            default: return false;
        }
    }

    private static boolean menuKind(String group, CustomRuntimeComponent.Kind kind) {
        switch (kind) {
            case WINE: return group.startsWith("wine/");
            case BOX64: return group.startsWith("box64/");
            case TURNIP: return group.equals("graphics/turnip-zink/turnip");
            case ZINK: return group.equals("graphics/turnip-zink/zink") || group.equals("graphics/vortek/zink");
            case VORTEK: return group.equals("graphics/vortek/driver");
            case VIRGL_CLIENT: return group.equals("graphics/virgl/mesa");
            case VIRGL_HOST: return group.equals("graphics/virgl/renderer");
            case DXVK: return group.equals("directx/dxvk") || group.equals("directx/dxvk-gpl-async");
            case VKD3D: return group.equals("directx/vkd3d");
            case WINED3D: return group.equals("directx/wined3d");
            default: return false;
        }
    }

    /** Each catalog component has one exact profile selection ID. */
    public static String catalogSelectionId(ComponentDescriptor entry, CustomRuntimeComponent.Kind kind,
                                            GameRuntimeBackendType backend) {
        return entry.getProfileValue().isEmpty() ? entry.getId() : entry.getProfileValue();
    }
}
