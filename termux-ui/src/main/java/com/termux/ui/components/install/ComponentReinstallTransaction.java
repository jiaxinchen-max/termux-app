package com.termux.ui.components.install;

import com.termux.ui.components.ComponentStoragePaths;
import com.termux.ui.components.offline.OfflinePayloads;
import java.io.*;
import java.nio.file.*;
import java.util.Properties;

/** Durable, current-operation-only remove-before-install boundary. Inputs outlive old caches. */
public final class ComponentReinstallTransaction {
    public interface Action { void run() throws IOException; }
    private final File files, root, record, payload;
    private final String operation, owner;

    public ComponentReinstallTransaction(File files, String operation, String owner) throws IOException {
        if (!valid(operation) || !valid(owner)) throw new IOException("component_operation_invalid");
        this.files = files; this.operation = operation; this.owner = owner;
        root = new File(new ComponentStoragePaths(files).getRoot(), "reinstall/" + operation);
        ComponentMaintenance.requireChild(files, new File(root, "state.properties"));
        if (!root.isDirectory() && !root.mkdirs()) throw new IOException("component_operation_directory_failed");
        record = new File(root, "state.properties"); payload = new File(root, "payload.archive");
        if (Files.isSymbolicLink(record.toPath()) || Files.isSymbolicLink(payload.toPath()))
            throw new IOException("component_path_escape");
    }

    /** No deletion is reachable until the new input and prerequisites have been checked. */
    public File prepare(String id, long size, String sha, File source, Action preflight,
                        Action uninstall) throws IOException {
        if (!valid(id) || !sha.matches("[a-f0-9]{64}")) throw new IOException("component_operation_invalid");
        Properties state = record.isFile() ? read(record) : new Properties();
        if (!state.isEmpty() && (!id.equals(state.getProperty("componentId")) ||
                !sha.equals(state.getProperty("sha256")) || !owner.equals(state.getProperty("owner"))))
            throw new IOException("component_operation_mismatch");
        if (state.isEmpty()) {
            state.setProperty("schemaVersion", "1"); state.setProperty("componentId", id);
            state.setProperty("sha256", sha); state.setProperty("owner", owner);
            state.setProperty("phase", "PREPARING"); write(state);
        }
        if (!payload.isFile()) {
            OfflinePayloads.verify(source, size, sha, () -> {});
            if (root.getUsableSpace() < size + 8L * 1024 * 1024) throw new IOException("component_operation_space");
            File temporary = new File(root, "payload.tmp");
            if (Files.isSymbolicLink(temporary.toPath())) throw new IOException("component_path_escape");
            try (InputStream input = new FileInputStream(source); FileOutputStream output = new FileOutputStream(temporary)) {
                byte[] buffer = new byte[128 * 1024]; int n;
                while ((n = input.read(buffer)) != -1) { interrupted(); output.write(buffer, 0, n); }
                output.getFD().sync();
            }
            OfflinePayloads.verify(temporary, size, sha, ComponentReinstallTransaction::interrupted);
            Files.move(temporary.toPath(), payload.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        OfflinePayloads.verify(payload, size, sha, ComponentReinstallTransaction::interrupted);
        requireArchiveTools(files, id, payload);
        preflight.run(); interrupted();
        String phase = state.getProperty("phase", "PREPARING");
        if ("INSTALLED".equals(phase)) {
            File directory = new File(required(state, "directory"));
            ComponentMaintenance.requireChild(files, directory);
            try {
                if (directory.isDirectory() && required(state, "fingerprint").equals(
                        OfflinePayloads.fingerprint(directory, ComponentReinstallTransaction::interrupted))) return payload;
            } catch (IOException damaged) { interrupted(); }
            phase = "REMOVING";
        }
        if (!"REMOVED".equals(phase)) {
            state.setProperty("schemaVersion", "1"); state.setProperty("componentId", id);
            state.setProperty("sha256", sha); state.setProperty("owner", owner);
            state.setProperty("phase", "REMOVING"); write(state);
            try { uninstall.run(); } // A thrown cleanup failure MUST prevent installation.
            catch (IOException | RuntimeException error) {
                com.termux.ui.diagnostics.DiagnosticLog.event(files, "install", "component_reinstall", operation,
                    "REMOVING_FAILED", "componentId=" + id + " owner=" + owner, error);
                throw error;
            }
            state.setProperty("phase", "REMOVED"); write(state);
        }
        return payload;
    }

    /** Written before reporting task success, so a lost UI/batch update cannot repeat removal. */
    public void installed(File directory) throws IOException {
        Properties state = read(record);
        ComponentMaintenance.requireChild(files, directory);
        state.setProperty("directory", directory.getCanonicalPath());
        state.setProperty("fingerprint", OfflinePayloads.fingerprint(directory, ComponentReinstallTransaction::interrupted));
        state.setProperty("phase", "INSTALLED"); write(state);
    }

    public void discardInput() throws IOException {
        Files.deleteIfExists(payload.toPath());
        Files.deleteIfExists(new File(root, "payload.tmp").toPath());
    }

    public String committedFingerprint() throws IOException {
        Properties state = read(record);
        if (!"INSTALLED".equals(state.getProperty("phase"))) throw new IOException("component_install_incomplete");
        return required(state, "fingerprint");
    }

    /** A failed new publication is removed too; interrupted cleanup remains retryable. */
    public void installationFailed(Action cleanup) throws IOException {
        Properties state = read(record);
        state.setProperty("phase", "REMOVING"); write(state);
        cleanup.run();
        state.remove("directory"); state.remove("fingerprint");
        state.setProperty("phase", "REMOVED"); write(state);
    }

    public static void discardOwnedInputs(File files, String owner) throws IOException {
        File[] operations = new File(new ComponentStoragePaths(files).getRoot(), "reinstall").listFiles();
        if (operations == null) return;
        for (File operation : operations) {
            File record = new File(operation, "state.properties");
            ComponentMaintenance.requireChild(files, record);
            if (record.isFile() && !Files.isSymbolicLink(record.toPath()) && owner.equals(read(record).getProperty("owner")))
                new ComponentReinstallTransaction(files, operation.getName(), owner).discardInput();
        }
    }

    public static void requireArchiveTools(File files, String id, File archive) throws IOException {
        byte[] magic = new byte[8]; int count;
        try (InputStream input = new FileInputStream(archive)) { count = input.read(magic); }
        boolean sevenZip = com.termux.ui.wine.domain.TurnipComponents.isBuiltIn(id) ||
            (count >= 2 && magic[0] == 0x37 && magic[1] == 0x7a);
        boolean zstd = count >= 4 && (magic[0] & 255) == 0x28 && (magic[1] & 255) == 0xb5 && magic[2] == 0x2f && (magic[3] & 255) == 0xfd;
        for (String tool : new String[]{sevenZip ? "7z" : "", zstd ? "zstd" : ""})
            if (!tool.isEmpty() && !new File(files, "usr/bin/" + tool).canExecute()) throw new IOException("component_tool_missing:" + tool);
    }

    public static void requireCleanupSlot(File files, String owner) throws IOException {
        for (String wine : WineComponentCleanup.pendingIds(files)) {
            boolean owned = false;
            File[] operations = new File(new ComponentStoragePaths(files).getRoot(), "reinstall").listFiles();
            if (owner != null && operations != null) for (File operation : operations) {
                if (!valid(operation.getName())) continue;
                File record = new File(operation, "state.properties");
                ComponentMaintenance.requireChild(files, record);
                if (!record.isFile() || Files.isSymbolicLink(record.toPath())) continue;
                Properties state = read(record);
                if (owner.equals(state.getProperty("owner")) && wine.equals(state.getProperty("componentId")) &&
                        "REMOVING".equals(state.getProperty("phase"))) owned = true;
            }
            if (!owned) throw new IOException("wine_uninstall_incomplete");
        }
    }

    /** A new explicit retry of this exact component may finish its prior partial removal. */
    public static void requireCleanupTarget(File files, String componentId) throws IOException {
        if (!valid(componentId)) throw new IOException("component_operation_invalid");
        for (String pending : WineComponentCleanup.pendingIds(files))
            if (!pending.equals(componentId)) throw new IOException("wine_uninstall_incomplete");
    }

    private void write(Properties state) throws IOException {
        File temporary = new File(root, "state.tmp");
        if (Files.isSymbolicLink(temporary.toPath())) throw new IOException("component_path_escape");
        try (FileOutputStream output = new FileOutputStream(temporary)) { state.store(output, "Component reinstall " + operation); output.getFD().sync(); }
        Files.move(temporary.toPath(), record.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        com.termux.ui.diagnostics.DiagnosticLog.event(files, "install", "component_reinstall", operation,
            state.getProperty("phase"), "componentId=" + state.getProperty("componentId") + " owner=" + owner, null);
    }
    private static Properties read(File file) throws IOException {
        Properties result = new Properties();
        if (file.length() > 16384) throw new IOException("component_operation_invalid");
        try (InputStream input = new FileInputStream(file)) { result.load(input); }
        if (!"1".equals(result.getProperty("schemaVersion"))) throw new IOException("component_operation_invalid");
        required(result, "componentId"); required(result, "sha256"); required(result, "owner");
        String phase = required(result, "phase");
        if (!phase.equals("PREPARING") && !phase.equals("REMOVING") && !phase.equals("REMOVED") && !phase.equals("INSTALLED")) throw new IOException("component_operation_invalid");
        return result;
    }
    private static String required(Properties p, String key) throws IOException {
        String value = p.getProperty(key); if (value == null || value.isEmpty()) throw new IOException("component_operation_invalid"); return value;
    }
    private static boolean valid(String value) { return value != null && value.matches("[A-Za-z0-9._-]{1,128}") && !value.equals(".") && !value.equals(".."); }
    private static void interrupted() throws IOException { if (Thread.currentThread().isInterrupted()) throw new IOException("component_operation_interrupted"); }
}
