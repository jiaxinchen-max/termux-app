package com.termux.ui.wine.runtime;

import com.termux.ui.wine.domain.ProotBox64Versions;
import com.termux.ui.components.install.ComponentInstallationReader;
import com.termux.ui.components.install.InstalledComponent;
import com.termux.ui.wine.domain.ProotComponentBinding;
import com.termux.ui.wine.domain.RuntimeProfile;
import com.termux.ui.data.GameStoragePaths;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** Freezes installed versions once, during preparation, rather than once per launch. */
public final class ProotBindingResolver {
    private final File installRoot;
    private final ComponentInstallationReader installations;

    public ProotBindingResolver(File installRoot) {
        this.installRoot = installRoot;
        installations = new ComponentInstallationReader(installRoot);
    }

    public List<ProotComponentBinding> freeze(RuntimeProfile profile, GameStoragePaths paths)
        throws IOException {
        List<ProotComponentBinding> result = new ArrayList<>();
        for (String id : new ProotDependencyResolver().requiredComponentIds(profile, paths)) {
            if (com.termux.ui.wine.domain.OpenGLComponents.isHost(id)) continue;
            if (id.equals(RootfsSetupRecipe.IMAGE_COMPONENT)) continue; // installed in guest /usr
            InstalledComponent component = installations.read(id).getActive()
                .orElseThrow(() -> new IOException("rootfs_component_prepare_required:" + id));
            result.addAll(bind(component, GameContainerProfileResolver.resolveTranslator(profile.getWinePackage(), paths)));
        }
        return ProotComponentBinding.immutableBindings(result);
    }

    /** Resolve only the explicitly replaced component; other frozen identities stay unchanged. */
    public List<ProotComponentBinding> bind(InstalledComponent component) throws IOException {
        return bind(component, com.termux.ui.wine.domain.RuntimeTranslator.BOX64);
    }

    public List<ProotComponentBinding> bind(InstalledComponent component,
            com.termux.ui.wine.domain.RuntimeTranslator translator) throws IOException {
        List<ProotComponentBinding> result = new ArrayList<>();
        String id = component.getPackageName();
        if (com.termux.ui.wine.domain.VortekComponents.uses(id)) {
            com.termux.ui.wine.domain.VortekComponents.validatePayload(component.getDirectory());
            add(result, component, component.getDirectory(), com.termux.ui.wine.domain.VortekComponents.guestDirectory(), ProotComponentBinding.Role.VORTEK);
        } else if (com.termux.ui.wine.domain.ZinkComponents.isBuiltIn(id)) {
            com.termux.ui.wine.domain.ZinkComponents.validatePayload(component.getDirectory(), id);
            add(result, component, component.getDirectory(), "/opt/games-runtime/" + id, ProotComponentBinding.Role.ZINK);
        } else if (com.termux.ui.wine.domain.TurnipComponents.uses(id)) {
            com.termux.ui.wine.domain.TurnipComponents.validatePayload(component.getDirectory());
            add(result, component, new File(component.getDirectory(), "lib"),
                com.termux.ui.wine.domain.TurnipComponents.guestLibraryDirectory(id), ProotComponentBinding.Role.TURNIP);
        } else if (com.termux.ui.wine.domain.OpenGLComponents.isClient(id)) {
            com.termux.ui.wine.domain.OpenGLComponents.validatePayload(component.getDirectory(), id);
            add(result, component, new File(component.getDirectory(), "lib"), "/opt/games-runtime/" + id + "/lib", ProotComponentBinding.Role.VIRGL_CLIENT);
        } else if (com.termux.ui.wine.domain.OpenGLComponents.isWineD3d(id)) {
            com.termux.ui.wine.domain.OpenGLComponents.validatePayload(component.getDirectory(), id);
            add(result, component, new File(component.getDirectory(), "system32"), "/opt/games-runtime/" + id + "/system32", ProotComponentBinding.Role.DXVK64);
            add(result, component, new File(component.getDirectory(), "syswow64"), "/opt/games-runtime/" + id + "/syswow64", ProotComponentBinding.Role.DXVK32);
        } else if (id.startsWith("custom-wine-")) {
            add(result, component, component.getDirectory(), "/opt/custom-wine/" + id,
                ProotComponentBinding.Role.WINE);
        } else if (id.startsWith("custom-box64-")) {
            add(result, component, component.getDirectory(), "/opt/box64/" + id,
                ProotComponentBinding.Role.BOX64);
        } else if (com.termux.ui.wine.domain.ProotDxvkPayload.uses(id)) {
            File[] directories = com.termux.ui.wine.domain.ProotDxvkPayload.resolve(component.getDirectory(), translator);
            boolean custom = id.startsWith("custom-");
            String target = (custom ? "/opt/dxvk/" : "/opt/games-runtime/") + id;
            add(result, component, directories[0], target + (custom ? "/x64" : "/system32"), ProotComponentBinding.Role.DXVK64);
            add(result, component, directories[1], target + (custom ? "/x32" : "/syswow64"), ProotComponentBinding.Role.DXVK32);
        } else if (id.equals(RootfsSetupRecipe.BOX64_WINE_COMPONENT)) {
            add(result, component, contentRoot(component, "bin/wine64"),
                "/opt/box64-wine", ProotComponentBinding.Role.WINE);
        } else if (id.equals(RootfsSetupRecipe.BOX64_PROTON_COMPONENT)) {
            add(result, component, contentRoot(component, "bin/wine"),
                "/opt/box64-proton", ProotComponentBinding.Role.WINE);
        } else if (ProotBox64Versions.isBuiltIn(id)) {
            add(result, component, contentRoot(component, "bin/box64"),
                "/opt/box64/" + id, ProotComponentBinding.Role.BOX64);
        } else throw new IOException("rootfs_binding_component_unsupported:" + id);
        return ProotComponentBinding.immutableBindings(result);
    }

    public void validate(List<ProotComponentBinding> bindings) throws IOException {
        validate(bindings, com.termux.ui.wine.domain.RuntimeTranslator.BOX64);
    }

    public void validate(List<ProotComponentBinding> bindings,
            com.termux.ui.wine.domain.RuntimeTranslator translator) throws IOException {
        for (ProotComponentBinding b : ProotComponentBinding.immutableBindings(bindings)) {
            File content = b.validatePaths(installRoot);
            installations.readFrozen(b.getComponentId(), new File(b.getVersionDirectory()),
                b.getVersion(), b.getSha256());
            validateTree(content);
            if (com.termux.ui.wine.domain.ProotDxvkPayload.uses(b.getComponentId()))
                com.termux.ui.wine.domain.ProotDxvkPayload.validateDirectory(content,
                    b.getRole() == ProotComponentBinding.Role.DXVK64, translator);
            if (b.getRole() == ProotComponentBinding.Role.VORTEK)
                com.termux.ui.wine.domain.VortekComponents.validatePayload(new File(b.getVersionDirectory()));
            if (b.getRole() == ProotComponentBinding.Role.TURNIP)
                com.termux.ui.wine.domain.TurnipComponents.validatePayload(new File(b.getVersionDirectory()));
            if (b.getRole() == ProotComponentBinding.Role.ZINK)
                com.termux.ui.wine.domain.ZinkComponents.validatePayload(new File(b.getVersionDirectory()), b.getComponentId());
        }
    }

    private void add(List<ProotComponentBinding> result, InstalledComponent component,
                     File contentRoot, String guestTarget, ProotComponentBinding.Role role)
        throws IOException {
        File version = component.getDirectory().getCanonicalFile();
        File content = contentRoot.getCanonicalFile();
        if (!(content.equals(version) || content.getPath().startsWith(version.getPath() + File.separator))) {
            throw new IOException("rootfs_component_content_escape");
        }
        ProotComponentBinding b = new ProotComponentBinding(component.getPackageName(),
            component.getVersion(), component.getSha256(), version.getPath(),
            content.equals(version) ? "" : content.getPath().substring(version.getPath().length() + 1),
            guestTarget, role);
        b.validatePaths(installRoot);
        validateTree(content);
        result.add(b);
    }

    private static void validateTree(File version) throws IOException {
        java.util.ArrayDeque<File> pending = new java.util.ArrayDeque<>();
        pending.add(version);
        int count = 0;
        while (!pending.isEmpty()) {
            if (++count > 100000) throw new IOException("rootfs_component_tree_too_large");
            File path = pending.removeFirst();
            File resolved = path.getCanonicalFile();
            if (!(resolved.equals(version) || resolved.getPath().startsWith(version.getPath() + File.separator))) {
                throw new IOException("rootfs_component_link_escape");
            }
            // Do not recurse through links (including internal cycles).
            if (path.equals(resolved) && path.isDirectory()) {
                File[] children = path.listFiles();
                if (children == null) throw new IOException("rootfs_component_unreadable");
                java.util.Collections.addAll(pending, children);
            }
        }
    }

    /** Portable archives may have one wrapper directory. Ambiguous layouts are never guessed. */
    private static File contentRoot(InstalledComponent component, String required) throws IOException {
        File version = component.getDirectory().getCanonicalFile();
        List<File> candidates = new ArrayList<>();
        if (new File(version, required).isFile()) candidates.add(version);
        File[] children = version.listFiles();
        if (children == null) throw new IOException("rootfs_component_unreadable");
        for (File child : children) {
            if (child.isDirectory() && new File(child, required).isFile()) candidates.add(child);
        }
        if (candidates.size() != 1) throw new IOException("rootfs_component_layout_ambiguous:" + component.getPackageName());
        File candidate = candidates.get(0).getCanonicalFile();
        File payload = new File(candidate, required).getCanonicalFile();
        if (!payload.getPath().startsWith(version.getPath() + File.separator)) {
            throw new IOException("rootfs_component_payload_escape");
        }
        return candidate;
    }
}
