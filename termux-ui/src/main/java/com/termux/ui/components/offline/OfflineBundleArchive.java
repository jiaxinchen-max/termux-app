package com.termux.ui.components.offline;

import com.termux.ui.components.index.ComponentDescriptor;
import com.termux.ui.components.index.ComponentIndex;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.*;

/** Bounded, streaming outer-archive reader. Native 7z can only write to stdout. */
public final class OfflineBundleArchive {
    public interface Monitor {
        void check() throws IOException;
        void progress(String component, long bytes, long total) throws IOException;
        default void itemProgress(String component, long bytes, long total, boolean verified) throws IOException { }
    }
    public static final long RESERVE_BYTES = 64L * 1024 * 1024;
    private final ComponentIndex index;
    private final File sevenZip;
    private final Monitor monitor;

    public OfflineBundleArchive(ComponentIndex index, File sevenZip, Monitor monitor) {
        this.index = index; this.sevenZip = sevenZip; this.monitor = monitor;
    }

    public static void space(File directory, long additional) throws IOException {
        if (additional < 0 || additional > Long.MAX_VALUE - RESERVE_BYTES ||
                directory.getUsableSpace() < additional + RESERVE_BYTES) throw new IOException("offline_storage_insufficient");
    }

    public OfflineBundleManifest inspect(File source, File output) throws IOException {
        return read(source, output, Collections.emptySet(), true);
    }
    public OfflineBundleManifest stage(File source, File output) throws IOException {
        return read(source, output, null, false);
    }
    public OfflineBundleManifest stage(File source, File output, Collection<String> selected) throws IOException {
        if (selected.isEmpty()) throw new IOException("offline_selection_empty");
        return read(source, output, new LinkedHashSet<>(selected), false);
    }
    private OfflineBundleManifest read(File source, File output, Set<String> selected, boolean inspect) throws IOException {
        if (source.length() > OfflineBundleManifest.maxArchiveBytes(index)) throw new IOException("offline_archive_limit");
        monitor.check();
        if (!output.mkdir()) throw new IOException("offline_staging_exists");
        try {
            byte[] magic = new byte[6];
            try (DataInputStream input = new DataInputStream(new FileInputStream(source))) { input.readFully(magic); }
            byte[] manifest;
            Set<String> paths = new HashSet<>();
            if (Arrays.equals(magic, new byte[]{0x37, 0x7a, (byte)0xbc, (byte)0xaf, 0x27, 0x1c})) {
                manifest = sevenZip(source, output, paths, selected);
            } else if (magic[0] == 'P' && magic[1] == 'K' && magic[2] == 3 && magic[3] == 4) {
                manifest = zip(source, output, paths, selected);
            } else throw new IOException("offline_archive_format");
            OfflineBundleManifest parsed = OfflineBundleManifest.parse(manifest, index);
            Set<String> expected = new HashSet<>(); expected.add("bundle.json");
            for (ComponentDescriptor descriptor : parsed.components) expected.add(OfflineBundleManifest.path(descriptor));
            if (!expected.equals(paths)) throw new IOException("offline_manifest_payload_set");
            Files.write(new File(output, "bundle.json").toPath(), manifest);
            if (inspect || selected == null) return parsed;
            OfflineBundleManifest result = parsed.select(selected);
            if (!result.ids().equals(selected)) throw new IOException("offline_selection_not_closed");
            return result;
        } catch (IOException | RuntimeException error) {
            try { delete(output); } catch (IOException cleanup) { error.addSuppressed(cleanup); }
            throw error;
        }
    }

    private byte[] zip(File source, File output, Set<String> paths, Set<String> selected) throws IOException {
        Map<String, ComponentDescriptor> allowed = OfflineBundleManifest.allowedPaths(index);
        zipDirectoryBounds(source, allowed.size() + 1);
        try (ZipFile archive = new ZipFile(source)) {
            if (archive.size() > allowed.size() + 1) throw new IOException("offline_archive_entry_limit");
            List<? extends ZipEntry> entries = Collections.list(archive.entries()); long total = 0;
            for (ZipEntry entry : entries) {
                validate(entry.getName(), entry.getSize(), paths, allowed);
                if (entry.isDirectory() || entry.getMethod() != ZipEntry.STORED) throw new IOException("offline_zip_method");
                total = sum(total, entry.getSize());
            }
            long retained = 0;
            for (ZipEntry entry : entries) if (selected == null || "bundle.json".equals(entry.getName()) ||
                    selected.contains(allowed.get(entry.getName()).getId())) retained = sum(retained, entry.getSize());
            space(output, retained); byte[] manifest = null; long completed = 0;
            for (ZipEntry entry : entries) {
                if (selected != null && !"bundle.json".equals(entry.getName()) && !selected.contains(allowed.get(entry.getName()).getId())) continue;
                try (InputStream input = archive.getInputStream(entry)) {
                    byte[] value = copyEntry(input, output, entry.getName(), entry.getSize(), allowed.get(entry.getName()), completed, total, selected);
                    if (value != null) manifest = value;
                    if (input.read() != -1) throw new IOException("offline_entry_size");
                }
                completed += entry.getSize();
            }
            if (manifest == null) throw new IOException("offline_manifest_missing");
            return manifest;
        }
    }

    /** Bound central-directory allocation before ZipFile parses untrusted metadata. */
    private static void zipDirectoryBounds(File source, int entryLimit) throws IOException {
        try (RandomAccessFile input = new RandomAccessFile(source, "r")) {
            long length = input.length(); int count = (int)Math.min(length, 65557);
            byte[] tail = new byte[count]; input.seek(length - count); input.readFully(tail);
            int end = -1;
            for (int i = count - 22; i >= 0; i--) {
                if (u32(tail, i) == 0x06054b50L && i + 22 + u16(tail, i + 20) == count) { end = i; break; }
            }
            if (end < 0 || u16(tail, end + 4) != 0 || u16(tail, end + 6) != 0) throw new IOException("offline_zip_directory");
            long entries = u16(tail, end + 10), diskEntries = u16(tail, end + 8);
            long bytes = u32(tail, end + 12), offset = u32(tail, end + 16), boundary = length - count + end;
            if (entries == 65535 || bytes == 0xffffffffL || offset == 0xffffffffL) {
                long locator = boundary - 20; byte[] record = new byte[56];
                if (locator < 0) throw new IOException("offline_zip64_directory");
                input.seek(locator); byte[] value = new byte[20]; input.readFully(value);
                long position = i64(value, 8);
                if (u32(value, 0) != 0x07064b50L || u32(value, 4) != 0 || u32(value, 16) != 1 || position < 0 || position > locator - 56)
                    throw new IOException("offline_zip64_directory");
                input.seek(position); input.readFully(record); long recordSize = i64(record, 4);
                if (u32(record, 0) != 0x06064b50L || recordSize < 44 || recordSize > 1024 || position + 12 + recordSize != locator ||
                        u32(record, 16) != 0 || u32(record, 20) != 0) throw new IOException("offline_zip64_directory");
                diskEntries = i64(record, 24); entries = i64(record, 32); bytes = i64(record, 40); offset = i64(record, 48); boundary = position;
            }
            if (entries < 1 || entries > entryLimit || entries != diskEntries || bytes < 0 || bytes > OfflineBundleManifest.MAX_BYTES ||
                    offset < 0 || offset > boundary || bytes > boundary - offset) throw new IOException("offline_zip_directory_limit");
        }
    }
    private static int u16(byte[] value, int offset) { return (value[offset] & 255) | ((value[offset + 1] & 255) << 8); }
    private static long u32(byte[] value, int offset) { return (u16(value, offset) & 65535L) | ((long)u16(value, offset + 2) << 16); }
    private static long i64(byte[] value, int offset) { return u32(value, offset) | (u32(value, offset + 4) << 32); }

    private byte[] sevenZip(File source, File output, Set<String> paths, Set<String> selected) throws IOException {
        if (sevenZip == null || !sevenZip.canExecute()) throw new IOException("offline_tool_missing:7z");
        Map<String, ComponentDescriptor> allowed = OfflineBundleManifest.allowedPaths(index);
        ByteArrayOutputStream listing = new ByteArrayOutputStream();
        run(source, output, input -> bounded(input, listing, OfflineBundleManifest.MAX_BYTES),
            "l", "-slt", "-ba", "-sccUTF-8", "-bd", "--", source.getAbsolutePath());
        List<Map<String, String>> entries = parseSevenZipListing(listing.toString("UTF-8"));
        if (entries.size() > allowed.size() + 1) throw new IOException("offline_archive_entry_limit");
        long total = 0;
        for (Map<String, String> entry : entries) {
            String path = entry.get("Path"); long size = size(entry);
            validate(path, size, paths, allowed);
            if (!"-".equals(entry.get("Encrypted")) ||
                    !entry.getOrDefault("Method", "").matches("LZMA2:(?:[0-9]|1[0-9]|2[0-8])") ||
                    !entry.getOrDefault("Attributes", "").matches("A [\\-rwx]{10}") ||
                    entry.containsKey("Symbolic Link") || entry.containsKey("Hard Link"))
                throw new IOException("offline_7z_method_or_attributes");
            total = sum(total, size);
        }
        if (selected != null && selected.isEmpty()) {
            ByteArrayOutputStream manifest = new ByteArrayOutputStream();
            run(source, output, input -> bounded(input, manifest, OfflineBundleManifest.MAX_BYTES),
                "x", "-so", "-y", "-bd", "-bsp0", "--", source.getAbsolutePath(), "bundle.json");
            return manifest.toByteArray();
        }
        long retained = 0;
        for (Map<String, String> entry : entries) if (selected == null || "bundle.json".equals(entry.get("Path")) ||
                selected.contains(allowed.get(entry.get("Path")).getId())) retained = sum(retained, size(entry));
        space(output, retained); final long allBytes = total;
        final byte[][] manifest = new byte[1][];
        run(source, output, input -> {
            long completed = 0;
            for (Map<String, String> entry : entries) {
                String path = entry.get("Path"); long size = size(entry);
                byte[] value = copyEntry(input, output, path, size, allowed.get(path), completed, allBytes, selected);
                if (value != null) manifest[0] = value;
                completed += size;
            }
            if (input.read() != -1) throw new IOException("offline_7z_extra_bytes");
        }, "x", "-so", "-y", "-bd", "-bsp0", "--", source.getAbsolutePath());
        if (manifest[0] == null) throw new IOException("offline_manifest_missing");
        return manifest[0];
    }

    /** Listing is data too: reject duplicate fields, incomplete records and embedded controls. */
    static List<Map<String, String>> parseSevenZipListing(String text) throws IOException {
        List<Map<String, String>> result = new ArrayList<>(); Map<String, String> record = new LinkedHashMap<>();
        for (String line : (text + "\n\n").split("\r?\n", -1)) {
            if (line.isEmpty()) {
                if (!record.isEmpty()) { if (!record.containsKey("Path") || !record.containsKey("Size"))
                    throw new IOException("offline_7z_listing"); result.add(record); record = new LinkedHashMap<>(); }
                continue;
            }
            int separator = line.indexOf(" = ");
            if (separator < 1 || line.length() > 1024 || line.chars().anyMatch(ch -> ch < 32)) throw new IOException("offline_7z_listing");
            if (record.put(line.substring(0, separator), line.substring(separator + 3)) != null)
                throw new IOException("offline_7z_duplicate_field");
        }
        return result;
    }

    private void validate(String path, long size, Set<String> seen, Map<String, ComponentDescriptor> allowed) throws IOException {
        if (path == null || !seen.add(path)) throw new IOException("offline_duplicate_path");
        if ("bundle.json".equals(path)) {
            if (size < 1 || size > OfflineBundleManifest.MAX_BYTES) throw new IOException("offline_manifest_limit");
        } else {
            ComponentDescriptor descriptor = allowed.get(path);
            if (descriptor == null || size != descriptor.getSize()) throw new IOException("offline_payload_identity:" + path);
        }
    }

    private byte[] copyEntry(InputStream input, File output, String path, long size, ComponentDescriptor descriptor,
                             long completed, long total, Set<String> selected) throws IOException {
        monitor.check(); MessageDigest digest = sha256();
        ByteArrayOutputStream manifest = descriptor == null ? new ByteArrayOutputStream() : null;
        boolean keep = descriptor != null && (selected == null || selected.contains(descriptor.getId()));
        File target = !keep ? null : new File(output, descriptor.getId() + ".archive");
        if (keep) monitor.itemProgress(descriptor.getId(), 0, size, false);
        OutputStream discard = new OutputStream() { public void write(int value) { } public void write(byte[] value, int offset, int length) { } };
        try (OutputStream sink = manifest != null ? manifest : keep ? new FileOutputStream(target) : discard) {
            byte[] buffer = new byte[128 * 1024]; long read = 0;
            while (read < size) {
                monitor.check(); if (keep || manifest != null) space(output, Math.min(size - read, buffer.length));
                int n = input.read(buffer, 0, (int)Math.min(buffer.length, size - read));
                if (n < 0) throw new IOException("offline_payload_truncated:" + path);
                if (n == 0) continue;
                sink.write(buffer, 0, n); if (keep) digest.update(buffer, 0, n); read += n;
                monitor.progress(descriptor == null ? "bundle.json" : descriptor.getId(), completed + read, total);
                if (keep) monitor.itemProgress(descriptor.getId(), read, size, false);
            }
        }
        if (keep && !hex(digest.digest()).equals(descriptor.getSha256()))
            throw new IOException("offline_payload_sha256:" + descriptor.getId());
        if (keep) monitor.itemProgress(descriptor.getId(), size, size, true);
        return manifest == null ? null : manifest.toByteArray();
    }

    private interface Reader { void read(InputStream input) throws IOException; }
    private void run(File source, File output, Reader reader, String... args) throws IOException {
        List<String> command = new ArrayList<>(); command.add(sevenZip.getAbsolutePath()); Collections.addAll(command, args);
        File errors = new File(output, ".7z-errors");
        ProcessBuilder builder = new ProcessBuilder(command).redirectError(errors);
        builder.environment().remove("LD_PRELOAD"); builder.environment().put("LC_ALL", "C.UTF-8");
        Process process = builder.start(); AtomicReference<IOException> failure = new AtomicReference<>();
        process.getOutputStream().close(); // Never wait for an interactive password/confirmation.
        Thread watchdog = new Thread(() -> {
            long until = System.nanoTime() + 30L * 60 * 1_000_000_000;
            try {
                while (!Thread.currentThread().isInterrupted()) {
                    monitor.check();
                    if (System.nanoTime() > until || errors.length() > 128 * 1024) throw new IOException("offline_7z_limit");
                    Thread.sleep(100);
                }
            } catch (IOException error) { failure.set(error); process.destroy(); }
            catch (InterruptedException finished) { Thread.currentThread().interrupt(); }
        }, "OfflineBundleDecodeControl");
        watchdog.setDaemon(true); watchdog.start();
        try (InputStream input = process.getInputStream()) {
            reader.read(input);
            int code = process.waitFor();
            if (failure.get() != null) throw failure.get();
            monitor.check();
            if (code != 0) throw new IOException("offline_7z_failed:" + code);
        } catch (IOException error) {
            if (failure.get() != null) throw failure.get();
            throw error;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt(); throw new IOException("offline_interrupted", error);
        } finally { watchdog.interrupt(); process.destroy(); Files.deleteIfExists(errors.toPath()); }
    }

    private void bounded(InputStream input, OutputStream output, int max) throws IOException {
        byte[] buffer = new byte[32768]; int count = 0, n;
        while ((n = input.read(buffer)) != -1) {
            monitor.check(); if (n > max - count) throw new IOException("offline_listing_limit");
            output.write(buffer, 0, n); count += n;
        }
    }
    private static long size(Map<String, String> entry) throws IOException {
        try { long size = Long.parseLong(entry.get("Size")); if (size >= 0) return size; }
        catch (RuntimeException ignored) { }
        throw new IOException("offline_7z_entry_size");
    }
    private static long sum(long left, long right) throws IOException {
        if (right < 0 || right > Long.MAX_VALUE - left) throw new IOException("offline_size_overflow");
        return left + right;
    }
    public static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException error) { throw new AssertionError(error); }
    }
    public static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder(); for (byte value : bytes) result.append(String.format(Locale.US, "%02x", value & 255));
        return result.toString();
    }
    public static void delete(File root) throws IOException {
        if (!Files.exists(root.toPath(), LinkOption.NOFOLLOW_LINKS)) return;
        Files.walkFileTree(root.toPath(), new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException { Files.delete(file); return FileVisitResult.CONTINUE; }
            @Override public FileVisitResult postVisitDirectory(Path directory, IOException error) throws IOException {
                if (error != null) throw error; Files.delete(directory); return FileVisitResult.CONTINUE;
            }
        });
    }
}
