package com.termux.ui.components.install;

import com.termux.ui.wine.domain.ProotBox64Versions;
import com.termux.ui.components.ComponentStoragePaths;
import com.termux.ui.data.CustomComponentInstallation;
import com.termux.ui.data.FileCustomRuntimeComponentRepository;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.domain.CustomRuntimeComponent;
import com.termux.ui.wine.runtime.GlibcTermuxBoxBackend;
import com.termux.ui.wine.runtime.NativeBox64Versions;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/** Explicit, component-scoped maintenance; never follows a package-supplied deletion list. */
public final class ComponentMaintenance {
    private final File files;
    private final ComponentStoragePaths storage;
    private final com.termux.ui.components.offline.OfflineBundleLease lease;
    public ComponentMaintenance(File files) { this(files, null); }
    public ComponentMaintenance(File files, File downloads) {
        this(files, downloads, null);
    }
    public ComponentMaintenance(File files, File downloads, com.termux.ui.components.offline.OfflineBundleLease lease) {
        this.files = files; storage = new ComponentStoragePaths(files, downloads);
        this.lease = lease;
    }
    private void requireLease() throws IOException {
        if (lease == null) com.termux.ui.components.offline.OfflineBundleLease.requireAvailable(files);
        else lease.requireOwned(files);
    }

    /** Trusted catalog payloads without an independent menu still have scoped private installs. */
    public void uninstallCatalog(com.termux.ui.components.index.ComponentDescriptor descriptor) throws IOException {
        requireLease();
        String id = descriptor.getId();
        if (!id.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")) throw new IOException("invalid_component_id");
        boolean manageable = true;
        try { requireManageable(id); } catch (IOException e) { manageable = false; }
        if (manageable) uninstall(id);
        else delete(new File(storage.getInstallDirectory(), id));
        if (new File(storage.getInstallDirectory(), id).exists()) throw new IOException("component_uninstall_incomplete");
    }

    public static String sourceId(String id) {
        return id;
    }

    public static String variantArchive(String id) {
        if (GlibcTermuxBoxBackend.isNativeTurnip(id)) return "glibc/opt/libs/mesa/" + id.substring(7) + ".7z";
        if (!com.termux.ui.wine.domain.SharedDxvkComponents.isBuiltIn(id) && GlibcTermuxBoxBackend.isNativeDx(id)) return "glibc/opt/libs/d3d/" + id.substring(7) + ".7z";
        return null;
    }

    public static void requireManageable(String id) throws IOException {
        if ("virgl-mesa".equals(id) || "wined3d".equals(id)) return;
        if (id == null || !id.matches("[A-Za-z0-9._-]{1,128}") ||
            !(id.startsWith("custom-") || id.startsWith("glibc_wine_") || id.startsWith("glibc_proton_") ||
              com.termux.ui.wine.domain.OpenGLComponents.contains(id) || NativeBox64Versions.isBuiltIn(id) || id.startsWith("rootfs_wine_") || id.startsWith("rootfs_proton_") ||
              ProotBox64Versions.isBuiltIn(id) || com.termux.ui.wine.domain.SharedDxvkComponents.isBuiltIn(id) || id.startsWith("rootfs_dxvk_") || WineComponentCleanup.HANGOVER.equals(id) ||
              variantArchive(id) != null)) {
            throw new IOException("component_not_independently_manageable:" + id);
        }
    }

    public void uninstall(String id) throws IOException {
        requireLease();
        String diagnosticOperation = java.util.UUID.randomUUID().toString();
        com.termux.ui.diagnostics.DiagnosticLog.event(files, "install", "uninstall", diagnosticOperation, "started", "componentId=" + id, null);
        boolean diagnosticFailed = false;
        try {
            requireManageable(id);
            if (!WineComponentCleanup.isWine(id)) { removePayload(id); return; }
            WineComponentCleanup cleanup = new WineComponentCleanup(files, id);
            cleanup.begin();
            cleanup.removeData(this);
            if (!WineComponentCleanup.HANGOVER.equals(id)) removePayload(id);
            for (String component : WineComponentCleanup.componentIds(id)) {
                delete(new File(storage.getInstallDirectory(), component));
                clearOwnedDownload(component, storage.getDownloadsDirectory());
            }
            cleanup.complete(this);
        } catch (IOException | RuntimeException diagnosticError) {
            diagnosticFailed = true;
            com.termux.ui.diagnostics.DiagnosticLog.event(files, "install", "uninstall", diagnosticOperation, "failed", "componentId=" + id, diagnosticError);
            throw diagnosticError;
        } finally {
            if (!diagnosticFailed) com.termux.ui.diagnostics.DiagnosticLog.event(files, "install", "uninstall", diagnosticOperation, "completed", "componentId=" + id, null);
        }
    }

    /** Internal payload replacement is separate from the user-requested destructive uninstall. */
    public void removePayload(String id) throws IOException {
        requireLease();
        requireManageable(id);
        File glibc = new File(files, "usr/glibc");
        String archive = variantArchive(id);
        if (com.termux.ui.wine.domain.OpenGLComponents.contains(id)) {
            delete(com.termux.ui.wine.domain.OpenGLComponents.publishedDirectory(files, id));
        } else if ("virgl-mesa".equals(id)) {
            delete(new File(glibc, "opt/libs/mesa/virgl-mesa-24.7z"));
            delete(new File(glibc, "components/virgl-mesa-legacy"));
        } else if ("wined3d".equals(id)) {
            // Historical archive only: never delete Wine's builtin DLLs or prefixes.
            delete(new File(glibc, "opt/libs/d3d/wined3d.7z"));
        } else if (archive != null) {
            delete(new File(new File(files, "usr"), archive));
            delete(new File(glibc, "components/" + id));
        } else if (com.termux.ui.wine.domain.SharedDxvkComponents.isBuiltIn(id)) {
            delete(new File(glibc, "components/" + id));
        } else if (id.startsWith("custom-")) {
            CustomRuntimeComponent component = new FileCustomRuntimeComponentRepository(
                new GameStoragePaths(files).getCustomRuntimeComponentsDirectory()).find(id)
                .orElseThrow(() -> new IOException("custom_component_unknown:" + id));
            delete(CustomComponentInstallation.directory(new GameStoragePaths(files), component));
        } else if (id.startsWith("glibc_wine_") || id.startsWith("glibc_proton_")) {
            delete(new File(glibc, id));
        } else if (NativeBox64Versions.isBuiltIn(id)) {
            delete(new File(glibc, NativeBox64Versions.relativeDirectory(id)));
        }
        delete(new File(storage.getInstallDirectory(), id));
        for (String root : new String[]{"termux-box/package-manager/installed", "opt/package-manager/installed"}) {
            for (String suffix : new String[]{"", "_lists", "_md5"}) delete(new File(glibc, root + "/" + id + suffix));
        }
    }

    /** Explicit replacement updates prepared PRoot bindings without touching the prefix. */
    public void refreshProotBindings(String id) throws IOException {
        GameStoragePaths paths = new GameStoragePaths(files);
        File configurations = new File(paths.getRuntimeDirectory(), "proot-bindings/configurations");
        File[] entries = configurations.listFiles();
        if (entries == null) {
            if (configurations.exists()) throw new IOException("proot_bindings_unreadable");
            return;
        }
        com.termux.ui.wine.data.ProotBindingStore store =
            com.termux.ui.wine.runtime.ProotPreparedRuntime.configurations(paths);
        com.termux.ui.wine.runtime.ProotBindingResolver resolver =
            new com.termux.ui.wine.runtime.ProotBindingResolver(storage.getInstallDirectory());
        for (File entry : entries) {
            if (!entry.getName().endsWith(".bindings")) continue;
            String name = entry.getName().substring(0, entry.getName().length() - 9);
            com.termux.ui.wine.domain.ProotBindingSnapshot snapshot = store.read(name);
            java.util.List<com.termux.ui.wine.domain.ProotComponentBinding> bindings = new java.util.ArrayList<>();
            boolean replaced = false;
            for (com.termux.ui.wine.domain.ProotComponentBinding binding : snapshot.getBindings()) {
                if (id.equals(binding.getComponentId())) {
                    if (!replaced) {
                        InstalledComponent active = new ComponentInstallationReader(storage.getInstallDirectory())
                            .read(id).getActive().orElseThrow(() -> new IOException("component_installation_missing:" + id));
                        bindings.addAll(resolver.bind(active, snapshot.getTranslator()));
                        replaced = true;
                    }
                } else bindings.add(binding);
            }
            if (replaced) store.write(name, new com.termux.ui.wine.domain.ProotBindingSnapshot(
                snapshot.getWinePackage(), snapshot.getDxWrapper(), snapshot.getTranslator(),
                snapshot.getBox64ComponentId(), snapshot.getRecipeSha256(), bindings));
        }
    }

    /** Publication only; immutable sources and other IDs remain available for rollback. */
    public void removeOpenGLPublication(String id) throws IOException {
        if (!com.termux.ui.wine.domain.OpenGLComponents.contains(id)) throw new IOException("opengl_component_unknown");
        delete(com.termux.ui.wine.domain.OpenGLComponents.publishedDirectory(files, id));
        File glibc = new File(files, "usr/glibc");
        for (String root : new String[]{"termux-box/package-manager/installed", "opt/package-manager/installed"})
            for (String suffix : new String[]{"", "_lists", "_md5"}) delete(new File(glibc, root + "/" + id + suffix));
    }

    public void clearExpandedVariant(String id) throws IOException {
        if (variantArchive(id) == null) throw new IOException("native_variant_invalid");
        delete(new File(files, "usr/glibc/components/" + id));
    }

    public void clearDownload(String id, File downloads) throws IOException {
        requireManageable(id);
        clearOwnedDownload(id, downloads);
    }

    private void clearOwnedDownload(String id, File downloads) throws IOException {
        String source = sourceId(id);
        if (Files.isSymbolicLink(downloads.toPath())) throw new IOException("component_path_escape");
        File[] entries = downloads.listFiles();
        if (entries == null) {
            if (downloads.exists()) throw new IOException("component_downloads_unreadable");
            return;
        }
        for (File entry : entries) {
            String name = entry.getName();
            if (name.matches(java.util.regex.Pattern.quote(source) + "-[0-9]+\\.(archive|part)")) {
                if (!entry.delete() && entry.exists()) throw new IOException("component_cache_cleanup_failed");
            }
        }
    }

    void delete(File target) throws IOException {
        requireChild(files, target);
        com.termux.ui.files.PrivateTreeDeletion.delete(files, target, "component");
    }

    static void requireChild(File root, File target) throws IOException {
        File parent = target.getAbsoluteFile().getParentFile();
        File cursor = parent;
        File absoluteRoot = root.getAbsoluteFile();
        while (cursor != null && !cursor.equals(absoluteRoot)) {
            if (Files.isSymbolicLink(cursor.toPath())) throw new IOException("component_path_escape");
            cursor = cursor.getParentFile();
        }
        if (cursor == null) throw new IOException("component_path_escape");
        String base = root.getCanonicalPath() + File.separator;
        if (parent == null || !parent.getCanonicalPath().startsWith(base)) throw new IOException("component_path_escape");
    }
}
