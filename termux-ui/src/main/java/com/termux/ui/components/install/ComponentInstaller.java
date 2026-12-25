package com.termux.ui.components.install;

import com.termux.ui.components.DownloadControl;
import com.termux.ui.data.ComponentTaskRepository;
import com.termux.ui.domain.ComponentTask;
import com.termux.ui.domain.ComponentTaskState;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.Optional;
import java.util.Properties;

/** Transactional installer for verified component archives. */
public final class ComponentInstaller {

    private static final String RECEIPT = ".wine-component.properties";
    private static final int DEFAULT_MAX_ENTRIES = 100_000;
    private static final long DEFAULT_MAX_EXPANDED_BYTES = 8L * 1024 * 1024 * 1024;

    private final ComponentTaskRepository repository;
    private final File installRoot;
    private final ArchiveFileOperations fileOperations;
    private final SafeTarXzExtractor extractor;
    private RuntimeComponentActivator activator = RuntimeComponentActivator.NONE;
    private RuntimeComponentActivator publisher = RuntimeComponentActivator.NONE;
    private File openGLTools;
    public interface Replacement {
        File beforeInstall(ComponentTask task, File archive, DownloadControl control) throws IOException;
        void installed(ComponentTask task, File directory) throws IOException;
        default void failed(ComponentTask task) throws IOException { }
    }
    private Replacement replacement;
    public void setReplacement(Replacement value) { replacement = value; }

    public void setOpenGLToolsDirectory(File tools) { openGLTools = tools; }

    /** Runs after publishing the active pointer, before reporting installation complete. */
    public void setInstallationPublisher(RuntimeComponentActivator value) {
        publisher = value == null ? RuntimeComponentActivator.NONE : value;
    }

    /** Installs components into the launcher-visible runtime after each version is published. */
    public void setRuntimeComponentActivator(RuntimeComponentActivator value) {
        this.activator = value == null ? RuntimeComponentActivator.NONE : value;
    }

    public ComponentInstaller(ComponentTaskRepository repository, File installRoot,
                              ArchiveFileOperations fileOperations) throws IOException {
        this(repository, installRoot, fileOperations, DEFAULT_MAX_ENTRIES,
            DEFAULT_MAX_EXPANDED_BYTES, java.util.Collections.emptyList());
    }

    /**
     * @param allowedAbsoluteLinkPrefixes absolute prefixes symbolic links may point at; empty
     *     rejects every absolute target. Runtime packages built for a fixed install location
     *     ship links that only resolve once installed there.
     */
    public ComponentInstaller(ComponentTaskRepository repository, File installRoot,
                              ArchiveFileOperations fileOperations,
                              java.util.List<String> allowedAbsoluteLinkPrefixes)
        throws IOException {
        this(repository, installRoot, fileOperations, DEFAULT_MAX_ENTRIES,
            DEFAULT_MAX_EXPANDED_BYTES, allowedAbsoluteLinkPrefixes);
    }

    ComponentInstaller(ComponentTaskRepository repository, File installRoot,
                       ArchiveFileOperations fileOperations, int maxEntries,
                       long maxExpandedBytes) throws IOException {
        this(repository, installRoot, fileOperations, maxEntries, maxExpandedBytes,
            java.util.Collections.emptyList());
    }

    ComponentInstaller(ComponentTaskRepository repository, File installRoot,
                       ArchiveFileOperations fileOperations, int maxEntries,
                       long maxExpandedBytes,
                       java.util.List<String> allowedAbsoluteLinkPrefixes) throws IOException {
        if (repository == null || installRoot == null || fileOperations == null) {
            throw new IllegalArgumentException("installer dependencies must not be null");
        }
        this.repository = repository;
        this.installRoot = installRoot;
        this.fileOperations = fileOperations;
        this.extractor = new SafeTarXzExtractor(fileOperations, maxEntries, maxExpandedBytes,
            allowedAbsoluteLinkPrefixes);
        ensureDirectory(installRoot);
        ensureDirectory(stagingRoot());
    }

    public synchronized InstalledComponent install(ComponentTask initialTask, File archive,
                                                   ComponentInstallListener listener)
        throws IOException {
        return install(initialTask, archive, DownloadControl.CONTINUE, listener);
    }

    public synchronized InstalledComponent install(ComponentTask initialTask, File archive,
                                                   DownloadControl control,
                                                   ComponentInstallListener listener)
        throws IOException {
        return install(initialTask, archive, control, listener, false);
    }

    public synchronized InstalledComponent install(ComponentTask initialTask, File archive,
            DownloadControl control, ComponentInstallListener listener, boolean fresh) throws IOException {
        return install(initialTask, archive, control, listener, fresh, true);
    }

    /** Publishes a private version and receipt without changing the host runtime. */
    public synchronized InstalledComponent installLocal(ComponentTask task, File archive,
            DownloadControl control, ComponentInstallListener listener) throws IOException {
        return install(task, archive, control, listener, true, false);
    }

    private InstalledComponent install(ComponentTask initialTask, File archive,
            DownloadControl control, ComponentInstallListener listener, boolean fresh, boolean publishRuntime) throws IOException {
        if (initialTask == null || archive == null || control == null || listener == null) {
            throw new IllegalArgumentException("install arguments must not be null");
        }
        if (initialTask.getState() == ComponentTaskState.CANCELLED) {
            throw new ComponentInstallException("task_cancelled", "Cancelled task cannot install");
        }
        Optional<InstalledComponent> current = Optional.empty();

        ComponentTask task = initialTask;
        File staging = new File(stagingRoot(), task.getTaskId());
        boolean activated = false;
        boolean publicationStarted = false;
        ActivePointer originalPointer = null;
        File unpublished = null;
        boolean pointerRestored = true;
        boolean controlledOpenGL = com.termux.ui.wine.domain.OpenGLComponents.contains(task.getPackageName());
        boolean turnip = com.termux.ui.wine.domain.TurnipComponents.isBuiltIn(task.getPackageName());
        boolean replacementPrepared = false;
        try {
            checkControl(control);
            if (replacement != null) {
                archive = replacement.beforeInstall(task, archive, control);
                replacementPrepared = true;
            }
            // Resolve after removal: malformed old receipts must not prevent explicit cleanup.
            current = findActive(task.getPackageName());
            if (!fresh && task.getState() == ComponentTaskState.INSTALLED && current.isPresent() && matches(current.get(), task)) return current.get();
            String verifiedSha256 = identifyArchive(archive, task);
            if (!verifiedSha256.equals(task.getSha256())) {
                task = task.withVerifiedSha256(verifiedSha256);
            }
            task = transition(task, ComponentTaskState.INSTALLING, "", "", listener);
            deleteTree(staging);
            ensureDirectory(staging);

            File packageRoot = packageRoot(task.getPackageName());
            File versions = new File(packageRoot, "versions");
            ensureDirectory(versions);
            String versionDirectoryName = versionDirectoryName(task);
            File versionDirectory = new File(versions, versionDirectoryName);
            if (!fresh && versionDirectory.exists() && validReceipt(versionDirectory, task)) {
                deleteTree(staging);
            } else {
                SafeTarXzExtractor.Result result = controlledOpenGL || turnip
                    ? new OpenGLComponentExtractor(openGLTools, fileOperations).extract(archive, staging, task.getPackageName(), control)
                    : SafeTarXzExtractor.isExtractableArchive(archive)
                    ? extractor.extract(archive, staging, control)
                    : copyRawPayload(archive, staging, task, control);
                writeReceipt(staging, task, result);
                checkControl(control);
                if (versionDirectory.exists() || fileOperations.isSymbolicLink(versionDirectory)) {
                    if (publishRuntime) activator.beforeReplace(task);
                    // Detach before deleting: a failed replacement must not expose a partial tree.
                    ActivePointer pointer = readPointer(packageRoot);
                    if (versionDirectoryName.equals(pointer.activeDirectory)) {
                        writePointer(packageRoot, new ActivePointer(
                            versionDirectoryName.equals(pointer.previousDirectory) ? "" : pointer.previousDirectory, ""));
                    } else if (versionDirectoryName.equals(pointer.previousDirectory)) {
                        writePointer(packageRoot, new ActivePointer(pointer.activeDirectory, ""));
                    }
                    current = findActive(task.getPackageName());
                    deleteTree(versionDirectory);
                }
                if (!staging.renameTo(versionDirectory)) {
                    throw new ComponentInstallException("publish_failed",
                        "Unable to publish staged component version");
                }
                unpublished = versionDirectory;
            }

            // Reviewed Turnip bundles are normalized before the immutable version is published;
            // the original nested archive is retained for native GLIBC activation.

            // Publish into the launcher-visible runtime before the active pointer moves.
            // The catalog reports INSTALLED purely from that pointer, so activating first keeps
            // a component that never reached the launcher from showing up as installed.
            // `activated` also stays false until this succeeds, so the task still fails.
            originalPointer = readPointer(packageRoot);
            checkControl(control);
            publicationStarted = publishRuntime;
            if (publishRuntime) activator.activate(task, versionDirectory);

            ActivePointer pointer = readPointer(packageRoot);
            if (!controlledOpenGL) checkControl(control);
            if (!versionDirectoryName.equals(pointer.activeDirectory)) {
                writePointer(packageRoot, new ActivePointer(versionDirectoryName,
                    pointer.activeDirectory));
            }
            if (publishRuntime) publisher.activate(task, versionDirectory);
            if (replacement != null) replacement.installed(task, versionDirectory);
            activated = true;
            task = transition(task, ComponentTaskState.INSTALLED, "", "", listener);
            return installed(versionDirectory, task);
        } catch (IOException error) {
            if (!activated && originalPointer != null) {
                try { writePointer(packageRoot(task.getPackageName()), originalPointer); }
                catch (IOException restoreError) { pointerRestored = false; error.addSuppressed(restoreError); }
            }
            if (controlledOpenGL && publicationStarted && !activated) {
                try {
                    if (originalPointer != null) writePointer(packageRoot(task.getPackageName()), originalPointer);
                    activator.restore(task, current.orElse(null));
                } catch (IOException restoreError) { error.addSuppressed(restoreError); }
            }
            try {
                deleteTree(staging);
                if (!activated && pointerRestored && unpublished != null) deleteTree(unpublished);
            } catch (IOException cleanupError) {
                error.addSuppressed(cleanupError);
            }
            if (replacementPrepared && !activated) {
                try { replacement.failed(task); }
                catch (IOException cleanupError) { error.addSuppressed(cleanupError); }
            }
            if (!activated && !task.getState().isTerminal()) {
                ComponentTaskState failedState = ComponentTaskState.FAILED;
                if (error instanceof InstallInterruptedException) {
                    failedState = ((InstallInterruptedException) error).getDecision() ==
                        DownloadControl.Decision.PAUSE
                        ? ComponentTaskState.PAUSED : ComponentTaskState.CANCELLED;
                }
                String code = error instanceof ComponentInstallException
                    ? ((ComponentInstallException) error).getErrorCode() : "install_io_error";
                try {
                    transition(task, failedState,
                        failedState == ComponentTaskState.FAILED ? code : "",
                        failedState == ComponentTaskState.FAILED ? safeMessage(error) : "",
                        listener);
                } catch (IOException persistenceError) {
                    error.addSuppressed(persistenceError);
                }
            }
            throw error;
        }
    }

    public synchronized Optional<InstalledComponent> findActive(String packageName)
        throws IOException {
        File packageRoot = packageRoot(packageName);
        ActivePointer pointer = readPointer(packageRoot);
        if (pointer.activeDirectory.isEmpty()) return Optional.empty();
        File directory = new File(new File(packageRoot, "versions"), pointer.activeDirectory);
        InstalledComponent component = readReceipt(directory);
        requirePackage(component, packageName);
        return Optional.of(component);
    }

    /** Reclaims only this batch's abandoned, unpublished work after an interrupted process. */
    public synchronized void cleanupLocalBatch(String batchId) throws IOException {
        if (!batchId.matches("[a-f0-9-]{36}")) throw new IOException("offline_batch_id");
        String prefix = "offline." + batchId + ".";
        for (ComponentTask task : repository.list()) {
            if (!task.getTaskId().startsWith(prefix)) continue;
            deleteTree(new File(stagingRoot(), task.getTaskId()));
            if (task.getState() == ComponentTaskState.INSTALLED) continue;
            File root = packageRoot(task.getPackageName()); ActivePointer pointer = readPointer(root);
            File version = new File(root, "versions/" + versionDirectoryName(task));
            if (version.isDirectory() && !fileOperations.isSymbolicLink(version) &&
                    !version.getName().equals(pointer.activeDirectory) && !version.getName().equals(pointer.previousDirectory)) {
                InstalledComponent component = readReceipt(version);
                if (component.getPackageName().equals(task.getPackageName()) && component.getVersion() == task.getVersion() &&
                        component.getSha256().equals(task.getSha256()) && new ComponentInstallationReader(installRoot)
                        .isInstalledBy(component, task.getTaskId())) deleteTree(version);
            }
            if (!task.getState().isTerminal()) repository.save(task.transition(ComponentTaskState.CANCELLED,
                task.getDownloadedBytes(), "", "", "", ""));
        }
    }

    public synchronized InstalledComponent rollback(String packageName) throws IOException {
        File packageRoot = packageRoot(packageName);
        ActivePointer pointer = readPointer(packageRoot);
        if (pointer.previousDirectory.isEmpty()) {
            throw new ComponentInstallException("rollback_unavailable", "No previous component version");
        }
        File previous = new File(new File(packageRoot, "versions"), pointer.previousDirectory);
        InstalledComponent component = readReceipt(previous);
        requirePackage(component, packageName);
        writePointer(packageRoot, new ActivePointer(pointer.previousDirectory,
            pointer.activeDirectory));
        return component;
    }

    private ComponentTask transition(ComponentTask task, ComponentTaskState state,
                                     String errorCode, String errorMessage,
                                     ComponentInstallListener listener) throws IOException {
        ComponentTask updated = task.transition(state, task.getExpectedSize(), task.getEtag(),
            task.getLastModified(), errorCode, errorMessage);
        repository.save(updated);
        try {
            listener.onTaskUpdated(updated);
        } catch (RuntimeException ignored) {
            // Notification/UI observers cannot change the persisted install outcome.
        }
        return updated;
    }

    /** Checks archive size and computes the identity recorded in the installation receipt. */
    private static String identifyArchive(File archive, ComponentTask task) throws IOException {
        if (!archive.isFile() || archive.length() != task.getExpectedSize()) {
            throw new ComponentInstallException("archive_size_mismatch",
                "Component archive size changed");
        }
        String actual = sha256(archive);
        if (com.termux.ui.wine.domain.OpenGLComponents.contains(task.getPackageName()) && !actual.equals(task.getSha256()))
            throw new ComponentInstallException("archive_digest_mismatch", "Reviewed OpenGL archive SHA256 does not match");
        return actual;
    }

    private void writeReceipt(File directory, ComponentTask task,
                              SafeTarXzExtractor.Result result) throws IOException {
        Properties receipt = new Properties();
        receipt.setProperty("schemaVersion", "1");
        receipt.setProperty("packageName", task.getPackageName());
        receipt.setProperty("version", String.valueOf(task.getVersion()));
        receipt.setProperty("sha256", task.getSha256());
        receipt.setProperty("taskId", task.getTaskId());
        receipt.setProperty("entries", String.valueOf(result.entries));
        receipt.setProperty("expandedBytes", String.valueOf(result.bytes));
        writeProperties(new File(directory, RECEIPT), receipt);
    }

    /** Publishes a non-archive component (e.g. a single Debian {@code .deb}, which is an {@code ar}
     *  archive the tar extractor cannot read) verbatim into the staging dir. A later shell step
     *  installs it; the same download/sha256/version-dir/receipt transaction still applies. */
    private SafeTarXzExtractor.Result copyRawPayload(File archive, File staging, ComponentTask task,
                                                     DownloadControl control) throws IOException {
        ensureDirectory(staging);
        File target = new File(staging, rawPayloadName(task));
        long total = 0;
        byte[] buffer = new byte[32 * 1024];
        try (InputStream input = new BufferedInputStream(new FileInputStream(archive));
             java.io.OutputStream output = new java.io.BufferedOutputStream(
                 new FileOutputStream(target, false))) {
            int read;
            while ((read = input.read(buffer)) >= 0) {
                checkControl(control);
                output.write(buffer, 0, read);
                total += read;
            }
        }
        return new SafeTarXzExtractor.Result(1, total);
    }

    /** A safe, extension-preserving file name for a raw payload, derived from the download URL
     *  (so a {@code .deb} stays a {@code .deb} for the in-guest installer to recognise). */
    private static String rawPayloadName(ComponentTask task) {
        String url = task.getUrl();
        String candidate = "";
        if (url != null) {
            int slash = url.lastIndexOf('/');
            candidate = slash >= 0 ? url.substring(slash + 1) : url;
            int query = candidate.indexOf('?');
            if (query >= 0) candidate = candidate.substring(0, query);
            candidate = percentDecode(candidate);
        }
        if (!candidate.matches("[A-Za-z0-9._+-]{1,128}") || candidate.equals(RECEIPT)) {
            candidate = task.getPackageName() + ".payload";
        }
        return candidate;
    }

    /** Decodes percent-encoded octets in a URL path segment (e.g. {@code %2B} -> {@code +}).
     *  Escapes any literal {@code +} first so {@link java.net.URLDecoder} -- which treats
     *  {@code +} as an encoded space, a query-string convention that does not apply to path
     *  segments -- does not corrupt it. Falls back to the original value on malformed escapes;
     *  the safety regex in {@link #rawPayloadName} rejects it the same as any other bad name. */
    private static String percentDecode(String value) {
        try {
            return java.net.URLDecoder.decode(value.replace("+", "%2B"), "UTF-8");
        } catch (java.io.UnsupportedEncodingException | IllegalArgumentException error) {
            return value;
        }
    }

    private boolean validReceipt(File directory, ComponentTask task) {
        try {
            return matches(readReceipt(directory), task);
        } catch (IOException e) {
            return false;
        }
    }

    private InstalledComponent readReceipt(File directory) throws IOException {
        Properties receipt = readProperties(new File(directory, RECEIPT));
        if (!"1".equals(receipt.getProperty("schemaVersion"))) {
            throw new ComponentInstallException("invalid_receipt", "Unsupported install receipt");
        }
        try {
            String packageName = required(receipt, "packageName");
            int version = Integer.parseInt(required(receipt, "version"));
            String sha256 = required(receipt, "sha256");
            if (!directory.isDirectory() || !packageName.matches("[A-Za-z0-9._-]+") ||
                version < 1 || !sha256.matches("[0-9a-f]{64}")) {
                throw new ComponentInstallException("invalid_receipt", "Invalid install receipt");
            }
            return new InstalledComponent(packageName, version, sha256, directory);
        } catch (NumberFormatException e) {
            throw new ComponentInstallException("invalid_receipt", "Invalid install receipt", e);
        }
    }

    private static InstalledComponent installed(File directory, ComponentTask task) {
        return new InstalledComponent(task.getPackageName(), task.getVersion(),
            task.getSha256(), directory);
    }

    /** Reuse requires the same payload identity and applicable readiness checks. */
    private static boolean matches(InstalledComponent component, ComponentTask task) {
        if (!component.getPackageName().equals(task.getPackageName()) ||
            component.getVersion() != task.getVersion() || !component.getSha256().equals(task.getSha256())) {
            return false;
        }
        if (com.termux.ui.wine.domain.TurnipComponents.isBuiltIn(task.getPackageName()) &&
                (!component.getSha256().equals(task.getSha256()) ||
                    !com.termux.ui.wine.domain.TurnipComponents.isReady(component.getDirectory()))) return false;
        if (com.termux.ui.wine.domain.OpenGLComponents.contains(task.getPackageName())) {
            if (!component.getSha256().equals(task.getSha256())) return false;
            try { com.termux.ui.wine.domain.OpenGLComponents.validatePayload(component.getDirectory(), task.getPackageName()); }
            catch (IOException error) { return false; }
        }
        return true;
    }

    private static void requirePackage(InstalledComponent component, String packageName)
        throws ComponentInstallException {
        if (!packageName.equals(component.getPackageName())) {
            throw new ComponentInstallException("invalid_receipt",
                "Install receipt does not match package directory");
        }
    }

    private ActivePointer readPointer(File packageRoot) throws IOException {
        File pointerFile = new File(packageRoot, "active.properties");
        recoverBackup(pointerFile);
        if (!pointerFile.isFile()) return new ActivePointer("", "");
        Properties value = readProperties(pointerFile);
        if (!"1".equals(value.getProperty("schemaVersion"))) {
            throw new ComponentInstallException("invalid_active_pointer",
                "Unsupported active pointer schema");
        }
        return new ActivePointer(safeDirectory(value.getProperty("active", "")),
            safeDirectory(value.getProperty("previous", "")));
    }

    private void writePointer(File packageRoot, ActivePointer pointer) throws IOException {
        ensureDirectory(packageRoot);
        Properties value = new Properties();
        value.setProperty("schemaVersion", "1");
        value.setProperty("active", pointer.activeDirectory);
        value.setProperty("previous", pointer.previousDirectory);
        writePropertiesAtomic(new File(packageRoot, "active.properties"), value);
    }

    private static void writePropertiesAtomic(File target, Properties properties)
        throws IOException {
        File temporary = new File(target.getPath() + ".tmp");
        File backup = new File(target.getPath() + ".bak");
        deleteFile(temporary);
        writeProperties(temporary, properties);
        deleteFile(backup);
        boolean hadTarget = target.isFile();
        if (hadTarget && !target.renameTo(backup)) {
            throw new IOException("Unable to stage active pointer");
        }
        if (!temporary.renameTo(target)) {
            if (hadTarget) backup.renameTo(target);
            throw new IOException("Unable to replace active pointer");
        }
        deleteFile(backup);
    }

    private static void recoverBackup(File target) throws IOException {
        File backup = new File(target.getPath() + ".bak");
        if (!target.exists() && backup.isFile() && !backup.renameTo(target)) {
            throw new IOException("Unable to recover active pointer");
        }
    }

    private static void writeProperties(File file, Properties properties) throws IOException {
        ensureDirectory(file.getParentFile());
        try (FileOutputStream output = new FileOutputStream(file, false)) {
            properties.store(output, "Games component install metadata");
            output.flush();
            output.getFD().sync();
        }
    }

    private static Properties readProperties(File file) throws IOException {
        if (!file.isFile()) throw new IOException("Missing metadata: " + file.getName());
        Properties value = new Properties();
        try (InputStream input = new BufferedInputStream(new FileInputStream(file))) {
            value.load(input);
        }
        return value;
    }

    private File packageRoot(String packageName) {
        if (packageName == null || !packageName.matches("[A-Za-z0-9._-]+")) {
            throw new IllegalArgumentException("invalid packageName");
        }
        return new File(installRoot, packageName);
    }

    private File stagingRoot() {
        return new File(installRoot, ".staging");
    }

    private static String versionDirectoryName(ComponentTask task) {
        return "v" + task.getVersion();
    }

    private static String safeDirectory(String value) throws IOException {
        if (value.isEmpty()) return value;
        if (!value.matches("[A-Za-z0-9._-]+")) {
            throw new ComponentInstallException("invalid_active_pointer",
                "Invalid version directory in active pointer");
        }
        return value;
    }

    private void deleteTree(File file) throws IOException {
        if (!file.exists() && !fileOperations.isSymbolicLink(file)) return;
        if (file.isDirectory() && !fileOperations.isSymbolicLink(file)) {
            File[] children = file.listFiles();
            if (children == null) throw new IOException("Unable to list " + file.getName());
            for (File child : children) deleteTree(child);
        }
        if ((file.exists() || fileOperations.isSymbolicLink(file)) && !file.delete()) {
            throw new IOException("Unable to delete " + file.getName());
        }
    }

    private static void deleteFile(File file) throws IOException {
        if (file.exists() && !file.delete()) throw new IOException("Unable to delete " + file.getName());
    }

    private static void ensureDirectory(File file) throws IOException {
        if (file == null || ((!file.isDirectory() && !file.mkdirs()) || !file.isDirectory())) {
            throw new IOException("Unable to create directory");
        }
    }

    private static String required(Properties properties, String key) throws IOException {
        String value = properties.getProperty(key);
        if (value == null || value.trim().isEmpty()) throw new IOException("Missing " + key);
        return value;
    }

    public static String sha256(File file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 unavailable", e);
        }
        try (InputStream input = new BufferedInputStream(new FileInputStream(file))) {
            byte[] buffer = new byte[32 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        StringBuilder value = new StringBuilder(64);
        for (byte item : digest.digest()) {
            value.append(String.format(Locale.US, "%02x", item & 0xff));
        }
        return value.toString();
    }

    private static String safeMessage(IOException error) {
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }

    private static void checkControl(DownloadControl control) throws InstallInterruptedException {
        DownloadControl.Decision decision = control.currentDecision();
        if (decision == DownloadControl.Decision.PAUSE ||
            decision == DownloadControl.Decision.CANCEL) {
            throw new InstallInterruptedException(decision);
        }
    }

    private static final class ActivePointer {
        final String activeDirectory;
        final String previousDirectory;

        ActivePointer(String activeDirectory, String previousDirectory) {
            this.activeDirectory = activeDirectory;
            this.previousDirectory = previousDirectory;
        }
    }
}
