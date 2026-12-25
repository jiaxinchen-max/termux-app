package com.termux.ui.components.install;

import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.wine.data.FileGameContainerRepository;
import com.termux.ui.wine.data.FileRuntimeProfileRepository;
import com.termux.ui.wine.data.ProotBindingStore;
import com.termux.ui.wine.data.RuntimeProfileBinding;
import com.termux.ui.wine.domain.GameContainer;
import com.termux.ui.wine.domain.GameRuntimeBackendType;
import com.termux.ui.wine.runtime.NativePrebuiltPrefixes;
import com.termux.ui.wine.runtime.ProotPreparedRuntime;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Engine-owned C drives and replaceable assets. Never traverses a Wine drive symlink. */
public final class WineComponentCleanup {
    public static final String HANGOVER = "rootfs_hangover_11.16";
    private final File files;
    private final GameStoragePaths paths;
    private final String wine;
    private final Set<File> targets = new LinkedHashSet<>();
    private final Set<File> prefixes = new LinkedHashSet<>();

    public static boolean isWine(String id) {
        return validId(id) && (id.matches("(?:glibc_(?:wine|proton)_|rootfs_(?:wine|proton)_|custom-wine-)[A-Za-z0-9._-]+")
            || HANGOVER.equals(id));
    }

    public static List<String> componentIds(String wine) {
        if (!isWine(wine) || !validId(wine)) throw new IllegalArgumentException("invalid_wine_component");
        List<String> ids = new ArrayList<>();
        ids.add(wine);
        if (NativePrebuiltPrefixes.WINES.contains(wine)) ids.add(NativePrebuiltPrefixes.componentId(wine));
        switch (wine) {
            case "rootfs_wine_10.0": ids.add("rootfs_prefix_wine10_wow64_ubuntu2604"); break;
            case "rootfs_proton_11.0": ids.add("rootfs_prefix_proton11_wow64_ubuntu2604"); break;
            case HANGOVER: ids.add("rootfs_prefix_hangover_pdb2_ubuntu2604"); break;
            default: break;
        }
        return Collections.unmodifiableList(ids);
    }

    public WineComponentCleanup(File files, String wine) throws IOException {
        componentIds(wine);
        this.files = files;
        this.paths = new GameStoragePaths(files);
        this.wine = wine;
        discover();
        // Validate every known parent before the first destructive operation.
        for (File target : targets) ComponentMaintenance.requireChild(files, target);
    }

    public List<File> prefixDirectories() { return new ArrayList<>(prefixes); }

    private void discover() throws IOException {
        FileGameContainerRepository containers = new FileGameContainerRepository(paths.getContainersDirectory());
        ProotBindingStore bindings = ProotPreparedRuntime.configurations(paths);
        for (File directory : children(paths.getContainersDirectory())) {
            String id = directory.getName();
            if (!validId(id) || "templates".equals(id) || id.endsWith(".properties")) continue;
            // A directory symlink may lead outside the application. Do not inspect its children.
            if (Files.isSymbolicLink(directory.toPath())) throw new IOException("component_path_escape");
            if (!directory.isDirectory()) continue;
            File nativePrefix = new File(directory, "native-prefixes/" + wine);
            if (!wine.startsWith("rootfs_")) prefix(nativePrefix);
            String selected = "";
            GameRuntimeBackendType backend = null;
            GameContainer container = containers.find(id).orElse(null);
            if (container != null) { selected = container.getWinePackage(); backend = container.getBackendType(); }
            File binding = new File(paths.getRuntimeDirectory(), "proot-bindings/configurations/" + id + ".bindings");
            if (binding.exists()) {
                ComponentMaintenance.requireChild(files, binding);
                if (Files.isSymbolicLink(binding.toPath())) throw new IOException("component_path_escape");
                String bound = bindings.read(id).getWinePackage();
                if (wine.equals(bound)) {
                    selected = bound;
                    backend = GameRuntimeBackendType.ROOTFS_PROOT;
                    targets.add(binding);
                }
            }
            File proot = paths.getContainerPrefixDirectory(id, GameRuntimeBackendType.ROOTFS_PROOT);
            if (owned(proot, backend == GameRuntimeBackendType.ROOTFS_PROOT ? selected : "")) {
                // Home must be removed first so a retry can still discover ownership from prefix.
                targets.add(paths.getContainerHomeDirectory(id, GameRuntimeBackendType.ROOTFS_PROOT));
                prefix(proot);
            }
            File legacy = paths.getContainerPrefixDirectory(id);
            if (owned(legacy, backend == GameRuntimeBackendType.GLIBC_TERMUX_BOX ? selected : "")) prefix(legacy);
        }
        // A previous partial uninstall may have removed the container before its binding.
        for (File binding : children(new File(paths.getRuntimeDirectory(), "proot-bindings/configurations"))) {
            if (!binding.getName().endsWith(".bindings")) continue;
            String id = binding.getName().substring(0, binding.getName().length() - 9);
            if (!validId(id) || !wine.equals(bindings.read(id).getWinePackage())) continue;
            File proot = paths.getContainerPrefixDirectory(id, GameRuntimeBackendType.ROOTFS_PROOT);
            if (owned(proot, wine)) {
                targets.add(paths.getContainerHomeDirectory(id, GameRuntimeBackendType.ROOTFS_PROOT));
                prefix(proot);
            }
            targets.add(binding);
        }
        FileRuntimeProfileRepository profiles = new FileRuntimeProfileRepository(paths.getProfilesDirectory());
        for (String game : profiles.listProfileIds()) {
            RuntimeProfileBinding profile = profiles.findBinding(game).orElse(null);
            if (profile == null || !wine.equals(profile.getWinePackage())) continue;
            File current = paths.getContainerPrefixDirectory(profile.getContainerId(), profile.getRuntimeBackendType());
            if (owned(current, wine)) {
                if (profile.getRuntimeBackendType() == GameRuntimeBackendType.ROOTFS_PROOT)
                    targets.add(paths.getContainerHomeDirectory(profile.getContainerId(), profile.getRuntimeBackendType()));
                prefix(current);
            }
            File legacy = paths.getGamePrefixDirectory(game, profile.getRuntimeBackendType());
            if (owned(legacy, wine)) prefix(legacy);
            targets.add(paths.getGameCacheDirectory(game));
        }
        // Include orphaned old per-game prefixes that no longer have a profile.
        for (File old : children(paths.getPrefixesDirectory())) {
            if ("rootfs_proot".equals(old.getName())) {
                for (File nested : children(old)) if (owned(nested, "")) prefix(nested);
            } else if (owned(old, "")) prefix(old);
        }
        // Prefix caches are reproducible; the shared image's validity record is not a prefix.
        // Installation admission ensures no publisher is using them during uninstall.
        if (wine.startsWith("rootfs_") || isCustomProot()) {
            for (File cache : children(paths.getTemplateArchiveCacheDirectory())) {
                if (!"wine-rootfs-base.recipe".equals(cache.getName())) targets.add(cache);
            }
            targets.add(paths.getRuntimeRecipeDirectory());
        }
        discoverPreparationCopies();
    }

    private boolean isCustomProot() throws IOException {
        if (!wine.startsWith("custom-wine-")) return false;
        com.termux.ui.domain.CustomRuntimeComponent custom = new com.termux.ui.data.FileCustomRuntimeComponentRepository(
            paths.getCustomRuntimeComponentsDirectory()).find(wine).orElse(null);
        return custom != null && custom.getBackendType() == GameRuntimeBackendType.ROOTFS_PROOT;
    }

    private void discoverPreparationCopies() throws IOException {
        for (com.termux.ui.wine.domain.PrefixSetupTask task : new com.termux.ui.wine.data.FilePrefixSetupTaskRepository(
            paths.getPrefixSetupTasksDirectory()).list()) {
            if (wine.equals(task.getWinePackage())) targets.add(new File(paths.getPrefixSetupSpecsDirectory(), task.getTaskId() + ".conf"));
        }
        File taskBindingRoot = new File(paths.getRuntimeSetupDirectory(), "bindings");
        ProotBindingStore taskBindings = new ProotBindingStore(taskBindingRoot);
        for (File binding : children(taskBindingRoot)) {
            if (!binding.getName().endsWith(".bindings")) continue;
            String task = binding.getName().substring(0, binding.getName().length() - 9);
            if (!validId(task) || !wine.equals(taskBindings.read(task).getWinePackage())) continue;
            targets.add(new File(paths.getRuntimeSetupStagingDirectory(), task));
            targets.add(new File(paths.getRuntimeSetupDirectory(), "selections/" + task));
            targets.add(new File(paths.getRuntimeSetupSpecsDirectory(), task + ".setupspec"));
            targets.add(binding);
        }
        for (File selection : children(new File(paths.getRuntimeSetupDirectory(), "selections"))) {
            if (!validId(selection.getName())) continue;
            ComponentMaintenance.requireChild(files, new File(selection, "probe"));
            for (GameContainer container : new FileGameContainerRepository(selection).list()) {
                if (!wine.equals(container.getWinePackage())) continue;
                targets.add(new File(paths.getRuntimeSetupStagingDirectory(), selection.getName()));
                targets.add(new File(paths.getRuntimeSetupSpecsDirectory(), selection.getName() + ".setupspec"));
                targets.add(selection);
            }
        }
        for (com.termux.ui.domain.CustomComponentInstallTask task : new com.termux.ui.data.FileCustomComponentInstallTaskRepository(
            paths.getCustomComponentInstallTasksDirectory()).list()) {
            if (!wine.equals(task.getComponentId())) continue;
            targets.add(new File(paths.getCustomComponentStagingDirectory(), task.getTaskId() + ".payload"));
            targets.add(new File(paths.getCustomComponentInstallSpecsDirectory(), task.getTaskId() + ".installspec"));
        }
    }

    private void prefix(File prefix) {
        prefixes.add(prefix);
        targets.add(new File(prefix.getPath() + ".prebuilt-stage"));
        targets.add(new File(prefix.getPath() + ".prebuilt-lock"));
        targets.add(new File(prefix.getPath() + ".bootstrap.lock"));
        targets.add(prefix);
    }

    private boolean owned(File prefix, String fallback) throws IOException {
        ComponentMaintenance.requireChild(files, prefix);
        if (Files.isSymbolicLink(prefix.toPath())) return wine.equals(fallback);
        String identity = marker(new File(prefix, ".games-runtime/runtime"));
        if (!identity.isEmpty()) return identity.endsWith("|" + wine);
        identity = marker(new File(prefix, ".termux-box-wine-package"));
        return identity.isEmpty() ? wine.equals(fallback) : wine.equals(identity);
    }

    private String marker(File file) throws IOException {
        ComponentMaintenance.requireChild(files, file);
        if (Files.isSymbolicLink(file.toPath())) throw new IOException("component_path_escape");
        if (!file.exists()) return "";
        if (!file.isFile() || file.length() > 4096) throw new IOException("wine_cleanup_marker_invalid");
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).trim();
    }

    private File[] children(File directory) throws IOException {
        ComponentMaintenance.requireChild(files, directory);
        if (Files.isSymbolicLink(directory.toPath())) throw new IOException("component_path_escape");
        File[] entries = directory.listFiles();
        if (entries == null && directory.exists()) {
            IOException error = new IOException("wine_cleanup_directory_unreadable");
            com.termux.ui.diagnostics.DiagnosticLog.pathFailure(files, directory, "uninstall-discovery", error);
            throw error;
        }
        return entries == null ? new File[0] : entries;
    }

    public void begin() throws IOException {
        File marker = pendingFile(files, wine);
        ComponentMaintenance.requireChild(files, marker);
        if (Files.isSymbolicLink(marker.toPath())) throw new IOException("component_path_escape");
        if (!marker.getParentFile().isDirectory() && !marker.getParentFile().mkdirs()) throw new IOException("wine_cleanup_record_failed");
        try (FileOutputStream output = new FileOutputStream(marker)) {
            output.write("removing\n".getBytes(StandardCharsets.US_ASCII));
            output.getFD().sync();
        }
    }

    void removeData(ComponentMaintenance maintenance) throws IOException {
        // Bindings are ownership evidence for retries: remove them after the C drives.
        for (File target : targets) if (!target.getName().endsWith(".bindings")) maintenance.delete(target);
        for (File target : targets) if (target.getName().endsWith(".bindings")) maintenance.delete(target);
    }

    public void complete(ComponentMaintenance maintenance) throws IOException { maintenance.delete(pendingFile(files, wine)); }

    private static File pendingFile(File files, String wine) {
        if (!validId(wine) || !isWine(wine)) throw new IllegalArgumentException("invalid_wine_component");
        return new File(new GameStoragePaths(files).getRuntimeDirectory(), "wine-uninstall/" + wine + ".pending");
    }

    public static List<String> pendingIds(File files) throws IOException {
        File directory = new File(new GameStoragePaths(files).getRuntimeDirectory(), "wine-uninstall");
        ComponentMaintenance.requireChild(files, directory);
        if (Files.isSymbolicLink(directory.toPath())) throw new IOException("component_path_escape");
        File[] entries = directory.listFiles();
        if (entries == null && directory.exists()) {
            IOException error = new IOException("wine_cleanup_directory_unreadable");
            com.termux.ui.diagnostics.DiagnosticLog.pathFailure(files, directory, "uninstall-discovery", error);
            throw error;
        }
        List<String> ids = new ArrayList<>();
        if (entries != null) for (File entry : entries) if (entry.getName().endsWith(".pending")) {
            String id = entry.getName().substring(0, entry.getName().length() - 8);
            if (!validId(id) || !isWine(id)) throw new IOException("wine_cleanup_record_invalid");
            ids.add(id);
        }
        Collections.sort(ids);
        return ids;
    }

    public static void requireAvailable(File files) throws IOException {
        java.util.List<String> pending = pendingIds(files);
        if (!pending.isEmpty()) {
            IOException error = new IOException("wine_uninstall_incomplete");
            com.termux.ui.diagnostics.DiagnosticLog.event(files, "install", "admission", "", "blocked",
                "pendingComponents=" + pending, error);
            throw error;
        }
    }

    private static boolean validId(String id) { return id != null && id.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}"); }
}
