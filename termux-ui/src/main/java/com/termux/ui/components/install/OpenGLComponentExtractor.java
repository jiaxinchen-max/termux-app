package com.termux.ui.components.install;

import com.termux.ui.components.DownloadControl;
import com.termux.ui.wine.domain.OpenGLComponents;
import org.apache.commons.compress.archivers.ar.ArArchiveEntry;
import org.apache.commons.compress.archivers.ar.ArArchiveInputStream;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

/** Decodes reviewed upstream formats into one normalized, validated, immutable payload. */
public final class OpenGLComponentExtractor {
    private static final long LIMIT = 256L * 1024 * 1024;
    private final File tools;
    private final ArchiveFileOperations operations;
    public OpenGLComponentExtractor(File tools, ArchiveFileOperations operations) {
        this.tools = tools; this.operations = operations;
    }

    SafeTarXzExtractor.Result extract(File archive, File destination, String id, DownloadControl control) throws IOException {
        check(control);
        File raw = new File(destination, ".decode");
        if (!raw.mkdir()) throw new IOException("opengl_staging_failed");
        byte[] magic = new byte[8];
        try (InputStream input = new FileInputStream(archive)) {
            if (input.read(magic) < 6) throw new IOException("opengl_archive_truncated");
        }
        if (com.termux.ui.wine.domain.ZinkComponents.isBuiltIn(id) || com.termux.ui.wine.domain.VortekComponents.uses(id)) {
            unpackTar(archive, destination, control);
        } else if (com.termux.ui.wine.domain.TurnipComponents.isBuiltIn(id)) {
            unpackTar(archive, raw, control);
            String nestedName = "glibc/opt/libs/mesa/" + id.substring(7) + ".7z";
            File nested = new File(raw.getCanonicalFile(), nestedName);
            if (!nested.isFile() || !nested.getAbsoluteFile().equals(nested.getCanonicalFile()))
                throw new IOException("turnip_archive_missing");
            extractSevenZip(nested, destination, raw, id, control);
            copy(raw, nestedName, destination, nestedName, 0644);
        } else if (magic[0] == 0x37 && magic[1] == 0x7a && (magic[2] & 255) == 0xbc) {
            extractSevenZip(archive, destination, raw, id, control);
        } else if (magic[0] == 0x28 && (magic[1] & 255) == 0xb5 && magic[2] == 0x2f && (magic[3] & 255) == 0xfd) {
            unpackTar(archive, raw, control);
            normalize(raw, destination, id);
        } else if (new String(magic, StandardCharsets.US_ASCII).equals("!<arch>\n") && OpenGLComponents.isHost(id)) {
            File data = null;
            try (ArArchiveInputStream input = new ArArchiveInputStream(new FileInputStream(archive))) {
                ArArchiveEntry entry;
                while ((entry = input.getNextArEntry()) != null) {
                    check(control);
                    if (!entry.getName().matches("data\\.tar(?:\\.(?:xz|gz|zst))?")) continue;
                    if (data != null || entry.getLength() > LIMIT) throw new IOException("opengl_deb_data_invalid");
                    data = new File(destination, ".data.tar");
                    copyBounded(input, data, entry.getLength(), control);
                }
            }
            if (data == null) throw new IOException("opengl_deb_data_missing");
            unpackTar(data, raw, control);
            normalize(raw, destination, id);
            Files.delete(data.toPath());
        } else throw new IOException("opengl_archive_format_unsupported");
        remove(raw);
        if (OpenGLComponents.isClient(id)) {
            for (String library : new String[]{"libGL.so.1", "libglapi.so.0"})
                com.termux.ui.wine.domain.ClientElfSearchPath.relocate(new File(destination, "lib/" + library));
        }
        if (com.termux.ui.wine.domain.TurnipComponents.isBuiltIn(id)) {
            File api = new File(destination, "lib/vulkan-api-version");
            if (!api.exists()) {
                if (com.termux.ui.wine.runtime.NativeTurnipVersions.MESA_27.equals(id))
                    throw new IOException("turnip_api_metadata_missing");
                Files.write(api.toPath(), "1.3.255\n".getBytes(StandardCharsets.US_ASCII));
            }
            com.termux.ui.wine.domain.TurnipComponents.validatePayload(destination);
        } else OpenGLComponents.validatePayload(destination, id);
        long bytes = 0; int entries = 0;
        ArrayDeque<File> pending = new ArrayDeque<>(); pending.add(destination);
        while (!pending.isEmpty()) {
            File file = pending.removeFirst();
            if (file.isDirectory()) {
                File[] children = file.listFiles();
                if (children == null) throw new IOException("opengl_staging_unreadable");
                Collections.addAll(pending, children);
            } else { bytes += file.length(); entries++; }
        }
        check(control);
        return new SafeTarXzExtractor.Result(entries, bytes);
    }

    private void unpackTar(File archive, File raw, DownloadControl control) throws IOException {
        try (InputStream input = new FileInputStream(archive)) {
            byte[] magic = new byte[4]; input.read(magic);
            if (magic[0] == 0x28 && (magic[1] & 255) == 0xb5 && magic[2] == 0x2f && (magic[3] & 255) == 0xfd) {
                run(raw, control, stream -> SafeTarXzExtractor.extractTar(stream, raw, control, operations, 10000, LIMIT),
                    tool("zstd"), "-dc", "--", archive.getAbsolutePath());
            } else new SafeTarXzExtractor(operations, 10000, LIMIT).extract(archive, raw, control);
        }
    }

    private void extractSevenZip(File archive, File destination, File raw, String id, DownloadControl control) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        run(raw, control, stream -> {
            byte[] buffer = new byte[4096]; int n;
            while ((n = stream.read(buffer)) != -1) {
                if (output.size() + n > 1024 * 1024) throw new IOException("opengl_archive_listing_limit");
                output.write(buffer, 0, n);
            }
        }, tool("7z"), "l", "-slt", "-ba", "--", archive.getAbsolutePath());
        Set<String> names = new HashSet<>(); long total = 0;
        for (String block : output.toString("UTF-8").replace("\r\n", "\n").split("\n\n")) {
            Map<String, String> fields = new HashMap<>();
            for (String line : block.split("\n")) {
                int split = line.indexOf(" = ");
                if (split > 0 && fields.put(line.substring(0, split), line.substring(split + 3)) != null)
                    throw new IOException("opengl_archive_listing_duplicate");
            }
            String name = fields.get("Path");
            if (name == null) continue;
            if (!name.matches("[A-Za-z0-9._/-]+") || name.startsWith("/") || Arrays.asList(name.split("/")).contains("..") ||
                fields.containsKey("Symbolic Link") || fields.containsKey("Hard Link") ||
                fields.getOrDefault("Attributes", "").contains("L") || !names.add(name) || names.size() > 10000)
                throw new IOException("opengl_archive_unsafe_entry");
            if ("+".equals(fields.get("Folder")) || fields.getOrDefault("Attributes", "").startsWith("D")) continue;
            long size;
            try { size = Long.parseLong(fields.getOrDefault("Size", "-1")); }
            catch (NumberFormatException error) { throw new IOException("opengl_archive_size_invalid", error); }
            if (size < 0 || size > LIMIT - total) throw new IOException("opengl_archive_limit");
            total += size;
            // Never let 7z create paths or links. Only selected bytes leave stdout.
            String normalized = name;
            if (!(normalized.matches("(?:system32|syswow64)/[a-z0-9_]+\\.dll") ||
                normalized.equals("lib/libGL.so.1") || normalized.equals("lib/libglapi.so.0") ||
                (com.termux.ui.wine.domain.TurnipComponents.isBuiltIn(id) &&
                    (normalized.equals("lib/libvulkan_freedreno.so") || normalized.equals("lib/vulkan-api-version"))))) continue;
            if (OpenGLComponents.isWineD3d(id) && !OpenGLComponents.DLLS.contains(
                normalized.substring(normalized.indexOf('/') + 1).replace(".dll", ""))) continue;
            File target = new File(destination, normalized);
            if (!target.getParentFile().isDirectory() && !target.getParentFile().mkdirs()) throw new IOException("opengl_staging_failed");
            run(raw, control, stream -> copyBounded(stream, target, size, control),
                tool("7z"), "x", "-so", "-y", "--", archive.getAbsolutePath(), name);
            operations.applyMode(target, 0644);
        }
    }

    private void normalize(File raw, File destination, String id) throws IOException {
        if (OpenGLComponents.isWineD3d(id)) {
            for (String bits : new String[]{"system32", "syswow64"})
                for (String dll : OpenGLComponents.DLLS) copy(raw, bits + "/" + dll + ".dll", destination, bits + "/" + dll + ".dll", 0644);
        } else if (OpenGLComponents.isHost(id)) {
            String prefix = "data/data/com.termux/files/usr/";
            boolean modern = id.equals("virglrenderer-host-1.3.0-3");
            String host = modern ? prefix + "libexec/virglrenderer/" : prefix + "bin/";
            copy(raw, host + "virgl_test_server", destination, "bin/virgl_test_server", 0755);
            String library = modern ? prefix + "libexec/virglrenderer/libvirglrenderer.so" :
                prefix + "lib/libvirglrenderer.so." + (id.equals("virglrenderer-host-1.1.1-5") ? "1.9.1" : "1.9.0");
            copy(raw, library, destination, "lib/libvirglrenderer.so", 0755);
            copy(raw, library, destination, "lib/libvirglrenderer.so.1", 0755);
        } else throw new IOException("opengl_client_layout_unsupported");
    }

    private void copy(File root, String name, File destination, String target, int mode) throws IOException {
        File source = new File(root, name), output = new File(destination, target);
        if (!source.isFile() || !source.getAbsoluteFile().equals(source.getCanonicalFile())) throw new IOException("opengl_payload_missing_or_link:" + name);
        if (!output.getParentFile().isDirectory() && !output.getParentFile().mkdirs()) throw new IOException("opengl_staging_failed");
        Files.copy(source.toPath(), output.toPath()); operations.applyMode(output, mode);
    }
    private static void copyBounded(InputStream input, File target, long size, DownloadControl control) throws IOException {
        try (OutputStream output = new FileOutputStream(target)) {
            byte[] buffer = new byte[32768]; long total = 0; int n;
            while ((n = input.read(buffer)) != -1) {
                check(control);
                if (n > size - total) throw new IOException("opengl_archive_size_mismatch");
                output.write(buffer, 0, n); total += n;
            }
            if (total != size) throw new IOException("opengl_archive_truncated");
        }
    }
    private String tool(String name) throws IOException {
        File file = tools == null ? null : new File(tools, name);
        if (file == null || !file.canExecute()) throw new IOException("opengl_extractor_tool_missing:" + name + "; install the Termux 7zip/zstd extraction tools");
        return file.getAbsolutePath();
    }
    private interface Reader { void read(InputStream input) throws IOException; }
    private void run(File raw, DownloadControl control, Reader reader, String... command) throws IOException {
        File errorFile = File.createTempFile("decode-", ".log", raw);
        ProcessBuilder builder = new ProcessBuilder(command).redirectError(errorFile);
        builder.environment().remove("LD_PRELOAD");
        Process process = builder.start();
        AtomicReference<IOException> stopped = new AtomicReference<>();
        Thread watchdog = new Thread(() -> {
            long until = System.nanoTime() + 120_000_000_000L;
            try {
                while (!Thread.currentThread().isInterrupted()) {
                    check(control);
                    if (System.nanoTime() > until) throw new IOException("opengl_decode_timeout");
                    Thread.sleep(100);
                }
            } catch (IOException error) { stopped.set(error); process.destroy(); }
            catch (InterruptedException done) { Thread.currentThread().interrupt(); }
        }, "OpenGLDecodeControl");
        watchdog.setDaemon(true); watchdog.start();
        try (InputStream input = process.getInputStream()) {
            reader.read(input);
            int code = process.waitFor();
            if (stopped.get() != null) throw stopped.get();
            check(control);
            if (code != 0) throw new IOException("opengl_decode_failed:" + code + ":" + command[0]);
        } catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new IOException("opengl_decode_interrupted", error); }
        finally { watchdog.interrupt(); process.destroy(); errorFile.delete(); }
    }
    private static void check(DownloadControl control) throws IOException {
        DownloadControl.Decision value = control.currentDecision();
        if (value != DownloadControl.Decision.CONTINUE) throw new InstallInterruptedException(value);
    }
    private static void remove(File file) throws IOException {
        if (!Files.isSymbolicLink(file.toPath()) && file.isDirectory()) {
            File[] children = file.listFiles();
            if (children == null) throw new IOException("opengl_staging_unreadable");
            for (File child : children) remove(child);
        }
        Files.delete(file.toPath());
    }
}
