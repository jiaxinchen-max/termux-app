package com.termux.ui.components.install;

import com.termux.ui.components.DownloadControl;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.tukaani.xz.XZInputStream;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class SafeTarXzExtractor {

    /** Extract an already decompressed TAR stream. The caller owns and closes the stream. */
    public static void extractTar(InputStream input, File staging, DownloadControl control,
                                  ArchiveFileOperations operations, int maxEntries, long maxBytes) throws IOException {
        new SafeTarXzExtractor(operations, maxEntries, maxBytes).extractTar(input, staging, control);
    }

    static final class Result {
        final int entries;
        final long bytes;

        Result(int entries, long bytes) {
            this.entries = entries;
            this.bytes = bytes;
        }
    }

    private final ArchiveFileOperations fileOperations;
    private final int maxEntries;
    private final long maxBytes;
    private final List<String> allowedAbsoluteLinkPrefixes;

    SafeTarXzExtractor(ArchiveFileOperations fileOperations, int maxEntries, long maxBytes) {
        this(fileOperations, maxEntries, maxBytes, java.util.Collections.emptyList());
    }

    /**
     * @param allowedAbsoluteLinkPrefixes absolute prefixes a symbolic link may point at. Empty
     *     means every absolute target is rejected. Runtime packages built for a fixed install
     *     location (the GLIBC prefix) ship absolute links that only resolve once installed there,
     *     so the caller opts in per package instead of relaxing this for every archive.
     */
    SafeTarXzExtractor(ArchiveFileOperations fileOperations, int maxEntries, long maxBytes,
                       List<String> allowedAbsoluteLinkPrefixes) {
        this.fileOperations = fileOperations;
        this.maxEntries = maxEntries;
        this.maxBytes = maxBytes;
        this.allowedAbsoluteLinkPrefixes = allowedAbsoluteLinkPrefixes == null
            ? java.util.Collections.emptyList()
            : java.util.Collections.unmodifiableList(
                new ArrayList<>(allowedAbsoluteLinkPrefixes));
    }

    Result extract(File archive, File destination, DownloadControl control) throws IOException {
        try (BufferedInputStream fileInput = new BufferedInputStream(new FileInputStream(archive));
             InputStream payload = openPayload(fileInput)) {
            return extractTar(payload, destination, control);
        } catch (ComponentInstallException e) {
            throw e;
        } catch (IOException e) {
            throw ExtractionDiagnostic.failure("open_archive", null, e);
        }
    }

    private Result extractTar(InputStream payload, File destination, DownloadControl control) throws IOException {
        String root = destination.getCanonicalPath() + File.separator;
        int entries = 0;
        long totalBytes = 0;
        Set<String> seenPaths = new HashSet<>();
        List<DirectoryMode> directoryModes = new ArrayList<>();
        String phase = "read_archive";
        String entryName = null;
        try {
            TarArchiveInputStream tarInput = new TarArchiveInputStream(payload);
            TarArchiveEntry entry;
            byte[] buffer = new byte[32 * 1024];
            while ((entry = tarInput.getNextTarEntry()) != null) {
                entryName = entry.getName();
                phase = "validate_entry";
                checkControl(control);
                entries++;
                if (entries > maxEntries) throw failure("archive_limit", "Too many archive entries");
                File output = safeEntry(destination, root, entry.getName());
                ensureNoSymlinkAncestor(destination, output);
                String outputPath = output.getCanonicalPath();
                if (!seenPaths.add(outputPath) && !entry.isDirectory()) {
                    throw failure("duplicate_entry", "Duplicate archive entry");
                }
                if (output.getCanonicalPath().equals(new File(destination,
                    ".wine-component.properties").getCanonicalPath())) {
                    throw failure("reserved_entry", "Archive uses reserved receipt path");
                }
                if (entry.isDirectory()) {
                    phase = "create_directory";
                    ensureDirectory(output);
                    if (!output.getCanonicalPath().equals(destination.getCanonicalPath())) {
                        directoryModes.add(new DirectoryMode(output, entry.getMode()));
                    }
                } else if (entry.isSymbolicLink()) {
                    phase = "prepare_parent";
                    ensureParent(output);
                    validateLinkTarget(output.getParentFile(), root, entry.getLinkName());
                    phase = "create_symlink";
                    fileOperations.createSymbolicLink(entry.getLinkName(), output);
                } else if (entry.isLink()) {
                    phase = "prepare_parent";
                    ensureParent(output);
                    File target = safeEntry(destination, root, entry.getLinkName());
                    if (!target.isFile()) {
                        throw failure("invalid_hard_link", "Hard-link target is unavailable");
                    }
                    phase = "create_hardlink";
                    fileOperations.createHardLink(target, output);
                } else if (entry.isFile()) {
                    long size = entry.getSize();
                    if (size < 0 || size > maxBytes - totalBytes) {
                        throw failure("archive_limit", "Expanded archive exceeds byte limit");
                    }
                    phase = "prepare_parent";
                    ensureParent(output);
                    long written = 0;
                    phase = "create_file";
                    try (OutputStream stream = new BufferedOutputStream(
                        new FileOutputStream(output, false))) {
                        while (written < size) {
                            checkControl(control);
                            phase = "read_payload";
                            int count = tarInput.read(buffer, 0,
                                (int) Math.min(buffer.length, size - written));
                            if (count < 0) throw failure("truncated_archive", "Archive entry is truncated");
                            phase = "write_file";
                            stream.write(buffer, 0, count);
                            written += count;
                        }
                    }
                    totalBytes += written;
                    phase = "apply_mode";
                    fileOperations.applyMode(output, entry.getMode());
                } else {
                    throw failure("unsupported_entry", "Unsupported archive entry type");
                }
                phase = "read_entry";
                entryName = null;
            }
            for (int i = directoryModes.size() - 1; i >= 0; i--) {
                DirectoryMode mode = directoryModes.get(i);
                phase = "apply_directory_mode";
                entryName = destination.toURI().relativize(mode.file.toURI()).getPath();
                fileOperations.applyMode(mode.file, mode.mode);
            }
        } catch (ComponentInstallException e) {
            if ("storage_error".equals(e.getErrorCode())) {
                throw ExtractionDiagnostic.failure(phase, entryName, e);
            }
            throw e;
        } catch (IOException e) {
            throw ExtractionDiagnostic.failure(phase, entryName, e);
        }
        if (entries == 0) throw failure("empty_archive", "Component archive is empty");
        return new Result(entries, totalBytes);
    }

    /** Source components may be upstream plain tar or gzip tarballs; packaged components remain
     *  tar.xz. Detect by magic bytes so a mislabeled extension cannot pick the wrong decoder. */
    private static InputStream openPayload(BufferedInputStream input) throws IOException {
        input.mark(6);
        byte[] magic = new byte[6];
        int count = input.read(magic);
        input.reset();
        boolean xz = count >= 6 &&
            (magic[0] & 0xff) == 0xfd && magic[1] == 0x37 && magic[2] == 0x7a &&
            magic[3] == 0x58 && magic[4] == 0x5a && magic[5] == 0x00;
        if (xz) return new XZInputStream(input);
        boolean gzip = count >= 2 && (magic[0] & 0xff) == 0x1f && (magic[1] & 0xff) == 0x8b;
        return gzip ? new GzipCompressorInputStream(input) : input;
    }

    /**
     * Whether this archive is one the unified extractor can expand: xz- or gzip-compressed, or a
     * plain POSIX/GNU tar (identified by the {@code ustar} magic at offset 257). Everything else
     * (e.g. a single Debian {@code .deb}, which is an {@code ar} archive) is a raw payload the
     * {@link ComponentInstaller} publishes as-is for a shell step to install.
     */
    static boolean isExtractableArchive(File archive) throws IOException {
        try (java.io.InputStream input = new BufferedInputStream(new FileInputStream(archive))) {
            byte[] head = new byte[2];
            int headCount = readFully(input, head);
            if (headCount >= 2 && (head[0] & 0xff) == 0x1f && (head[1] & 0xff) == 0x8b) return true;
            byte[] rest = new byte[261];
            int restCount = readFully(input, rest);
            if (headCount >= 2 && (head[0] & 0xff) == 0xfd && head[1] == 0x37 &&
                restCount >= 4 && rest[0] == 0x7a && rest[1] == 0x58 && rest[2] == 0x5a &&
                rest[3] == 0x00) {
                return true;
            }
            // "ustar" lives at byte 257; we have already consumed 2 head bytes, so it is at
            // index 255 of rest.
            return restCount >= 260 && rest[255] == 'u' && rest[256] == 's' && rest[257] == 't' &&
                rest[258] == 'a' && rest[259] == 'r';
        }
    }

    private static int readFully(java.io.InputStream input, byte[] buffer) throws IOException {
        int total = 0;
        while (total < buffer.length) {
            int read = input.read(buffer, total, buffer.length - total);
            if (read < 0) break;
            total += read;
        }
        return total;
    }

    private static File safeEntry(File destination, String root, String name) throws IOException {
        if (name == null || name.isEmpty() || new File(name).isAbsolute()) {
            throw failure("path_traversal", "Invalid archive path");
        }
        File output = new File(destination, name);
        String path = output.getCanonicalPath();
        String rootDirectory = root.substring(0, root.length() - File.separator.length());
        if (!path.equals(rootDirectory) && !path.startsWith(root)) {
            throw failure("path_traversal", "Archive path escapes staging");
        }
        return output;
    }

    private void ensureNoSymlinkAncestor(File destination, File output) throws IOException {
        File current = output.getParentFile();
        String root = destination.getAbsolutePath();
        while (current != null && !current.getAbsolutePath().equals(root)) {
            if (fileOperations.isSymbolicLink(current)) {
                throw failure("link_traversal", "Archive entry traverses a symbolic link");
            }
            current = current.getParentFile();
        }
        if (current == null) throw failure("path_traversal", "Archive path escapes staging");
    }

    private void validateLinkTarget(File parent, String root, String target)
        throws IOException {
        if (target == null || target.isEmpty()) {
            throw failure("link_traversal", "Invalid symbolic-link target");
        }
        if (new File(target).isAbsolute()) {
            for (String prefix : allowedAbsoluteLinkPrefixes) {
                if (target.startsWith(prefix)) return;
            }
            throw failure("link_traversal", "Invalid symbolic-link target");
        }
        String path = new File(parent, target).getCanonicalPath();
        if (!path.startsWith(root)) throw failure("link_traversal", "Link escapes staging");
    }

    private static void ensureParent(File file) throws IOException {
        ensureDirectory(file.getParentFile());
    }

    private static void ensureDirectory(File file) throws IOException {
        if (file == null || ((!file.isDirectory() && !file.mkdirs()) || !file.isDirectory())) {
            throw failure("storage_error", "Unable to create staging directory");
        }
    }

    private static ComponentInstallException failure(String code, String message) {
        return new ComponentInstallException(code, message);
    }

    private static void checkControl(DownloadControl control) throws InstallInterruptedException {
        DownloadControl.Decision decision = control.currentDecision();
        if (decision == DownloadControl.Decision.PAUSE ||
            decision == DownloadControl.Decision.CANCEL) {
            throw new InstallInterruptedException(decision);
        }
    }

    private static final class DirectoryMode {
        final File file;
        final int mode;

        DirectoryMode(File file, int mode) {
            this.file = file;
            this.mode = mode;
        }
    }
}
