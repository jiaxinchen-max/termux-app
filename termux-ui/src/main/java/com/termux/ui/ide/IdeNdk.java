package com.termux.ui.ide;

import android.content.Context;
import android.os.Build;

import com.termux.ui.R;
import com.termux.ui.components.ComponentDownloadResult;
import com.termux.ui.components.ComponentDownloader;
import com.termux.ui.components.DownloadControl;
import com.termux.ui.components.install.ComponentInstaller;
import com.termux.ui.components.install.SafeTarXzExtractor;
import com.termux.ui.data.FileComponentTaskRepository;
import com.termux.ui.domain.ComponentTask;
import com.termux.ui.domain.ComponentTaskState;
import com.termux.ui.service.AndroidArchiveFileOperations;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Arrays;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

/** Installs the pinned Android-hosted NDK in Gradle's side-by-side SDK layout. */
public final class IdeNdk {
    public static final String VERSION = "28.2.13676358";
    private static final String RELEASES = "https://github.com/HomuHomu833/android-ndk-custom/releases/download/";
    private static final long MAX_TAR_BYTES = 4L * 1024 * 1024 * 1024;
    private static final long EXTRA_DISK_SPACE = 64L * 1024 * 1024;
    private static final String HOST = "linux-arm64";
    private static final String HOST_ALIAS = "linux-aarch64";

    public static boolean supportsDevice() {
        return Arrays.asList(Build.SUPPORTED_64_BIT_ABIS).contains("arm64-v8a");
    }

    public static String status(Context context, File sdk) {
        File directory = new File(sdk, "ndk/" + VERSION);
        if (isUsable(directory, VERSION)) return context.getString(R.string.ide_ndk_installed, directory);
        return context.getString(R.string.ide_ndk_missing, VERSION);
    }

    static void install(Context context, IdeToolchain tools, File sdk, String version, IdeToolingLog log,
                        DownloadControl control, IdeToolingRuntime.Progress progress) throws Exception {
        if (!supportsDevice()) throw new IOException(context.getString(R.string.ide_ndk_arm64));
        if (!version.matches("[0-9]+\\.[0-9]+\\.[0-9]+(?:-[a-zA-Z0-9]+)?"))
            throw new IOException(context.getString(R.string.ide_ndk_unavailable, version));
        Path root = new File(sdk, "ndk").getCanonicalFile().toPath();
        Path destination = root.resolve(version);
        Path staging = root.resolve(".termux-ide-ndk-" + version);
        if (isUsable(destination.toFile(), version)) {
            logLine(log, "Reusing " + destination);
            return;
        }
        if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS))
            throw new IOException(context.getString(R.string.ide_ndk_incompatible, destination));
        Properties catalog = new Properties();
        try (InputStream input = context.getAssets().open("ide/ndk-releases.properties")) { catalog.load(input); }
        String entry = catalog.getProperty(version);
        if (entry == null) throw new IOException(context.getString(R.string.ide_ndk_unavailable, version));
        Release release = new Release(entry);
        File xz = new File(tools.prefix, "bin/xz");
        if (!xz.canExecute()) throw new IOException(context.getString(R.string.ide_ndk_xz_missing));

        File cache = new File(context.getCacheDir(), "ide-ndk");
        Files.createDirectories(cache.toPath());
        Files.createDirectories(root);
        deleteStaging(staging);
        if (cache.getUsableSpace() < release.bytes)
            throw new IOException(context.getString(R.string.ide_ndk_space, (release.bytes + 999_999) / 1_000_000));
        check(control);
        File archive = download(cache, release, control, progress);
        try {
            if (!release.sha256.equals(ComponentInstaller.sha256(archive))) throw new IOException("NDK archive SHA-256 mismatch");
            check(control);
            long tarBytes = expandedSize(xz, archive);
            if (root.toFile().getUsableSpace() < tarBytes + EXTRA_DISK_SPACE)
                throw new IOException(context.getString(R.string.ide_ndk_expand_space, (tarBytes + EXTRA_DISK_SPACE + 999_999) / 1_000_000));
            Files.createDirectory(staging);
            try {
                logLine(log, "Extracting verified NDK " + version);
                expand(xz, archive, staging, tarBytes, control);
                Path extracted = staging.resolve("android-ndk-" + release.name);
                addHostAliases(extracted);
                if (!isUsable(extracted.toFile(), version)) throw new IOException("Unexpected NDK revision or ARM64 toolchain layout");
                check(control);
                Files.move(extracted, destination);
                logLine(log, "Installed NDK " + version + " in " + destination);
            } finally {
                deleteStaging(staging);
            }
        } finally {
            Files.deleteIfExists(archive.toPath());
        }
    }

    private static final class Release {
        final String name, url, sha256;
        final long bytes;
        Release(String entry) throws IOException {
            String[] fields = entry.split(",", -1);
            if (fields.length != 3 || !fields[0].matches("r[0-9]+[a-z]?")
                    || !fields[1].matches("[0-9]{1,9}") || !fields[2].matches("[0-9a-f]{64}"))
                throw new IOException("Invalid NDK release entry");
            name = fields[0];
            bytes = Long.parseLong(fields[1]);
            sha256 = fields[2];
            url = RELEASES + name.replaceFirst("[a-z]$", "") + "/android-ndk-" + name + "-aarch64-linux-android.tar.xz";
        }
    }

    private static ProcessBuilder xzCommand(File xz, String... arguments) {
        ProcessBuilder command = new ProcessBuilder(xz.getPath());
        command.command().addAll(Arrays.asList(arguments));
        command.environment().remove("LD_LIBRARY_PATH");
        command.environment().remove("XZ_OPT");
        command.environment().remove("XZ_DEFAULTS");
        return command;
    }

    private static long expandedSize(File xz, File archive) throws Exception {
        Process listing = xzCommand(xz, "--robot", "--list", "--", archive.getPath()).redirectErrorStream(true).start();
        try {
            if (!listing.waitFor(10, TimeUnit.SECONDS) || listing.exitValue() != 0)
                throw new IOException("Cannot read NDK archive size");
            try (java.io.BufferedReader output = new java.io.BufferedReader(new java.io.InputStreamReader(
                    listing.getInputStream(), java.nio.charset.StandardCharsets.UTF_8))) {
                for (String line; (line = output.readLine()) != null;) {
                    String[] fields = line.split("\t");
                    if (fields.length > 4 && fields[0].equals("totals")) {
                        long bytes = Long.parseLong(fields[4]);
                        if (bytes > 0 && bytes <= MAX_TAR_BYTES) return bytes;
                    }
                }
            }
        } finally {
            listing.destroyForcibly();
            listing.waitFor(5, TimeUnit.SECONDS);
        }
        throw new IOException("Unexpected expanded NDK archive size");
    }

    private static void expand(File xz, File archive, Path staging, long tarBytes, DownloadControl control) throws Exception {
        // Upstream's LZMA2 dictionary is larger than the Android app heap.
        File errors = staging.resolve(".xz-error").toFile();
        ProcessBuilder command = xzCommand(xz, "-dc", "--memlimit-decompress=320MiB", "--", archive.getPath())
            .redirectError(errors);
        Process decoder = command.start();
        try (InputStream tar = new BufferedInputStream(decoder.getInputStream())) {
            decoder.getOutputStream().close();
            SafeTarXzExtractor.extractTar(tar, staging.toFile(), control, new AndroidArchiveFileOperations(),
                65_536, tarBytes);
            // Drain the TAR record padding so xz can finish and verify its compressed stream.
            byte[] padding = new byte[8192];
            int remaining = 1024 * 1024;
            for (int count; (count = tar.read(padding)) != -1;) {
                check(control);
                remaining -= count;
                if (remaining < 0) throw new IOException("Unexpected data after NDK archive entries");
            }
            if (!decoder.waitFor(10, TimeUnit.SECONDS) || decoder.exitValue() != 0)
                throw new IOException("Native xz could not decompress the NDK archive");
        } finally {
            decoder.destroyForcibly();
            decoder.waitFor(5, TimeUnit.SECONDS);
        }
    }

    private static File download(File cache, Release release, DownloadControl control, IdeToolingRuntime.Progress progress) throws Exception {
        FileComponentTaskRepository repository = new FileComponentTaskRepository(new File(cache, "tasks"));
        ComponentTask task = ComponentTask.queued("ide-ndk-" + release.sha256, "ide-ndk-" + release.sha256, 1,
            release.url, release.bytes, release.sha256);
        ComponentDownloader downloader = new ComponentDownloader(repository, new File(cache, "downloads"),
            url -> (HttpURLConnection) url.openConnection());
        ComponentDownloadResult result = downloader.download(task, control, update -> {
            try { progress.update(update.getDownloadedBytes(), release.bytes); }
            catch (IOException ignored) { /* Download progress is advisory. */ }
        });
        if (result.getTask().getState() != ComponentTaskState.VERIFIED || result.getArtifact() == null) {
            check(control);
            throw new IOException("NDK download did not finish");
        }
        return result.getArtifact();
    }

    private static void addHostAliases(Path root) throws IOException {
        for (String group : new String[]{"toolchains/llvm/prebuilt", "prebuilt", "shader-tools"}) {
            Path directory = root.resolve(group);
            Path alias = directory.resolve(HOST_ALIAS);
            if (Files.isDirectory(directory.resolve(HOST)) && !Files.exists(alias, LinkOption.NOFOLLOW_LINKS))
                Files.createSymbolicLink(alias, Paths.get(HOST));
        }
    }

    private static boolean isUsable(File directory, String version) {
        File properties = new File(directory, "source.properties");
        if (!properties.isFile() || properties.length() > 8192
                || !new File(directory, "build/cmake/android.toolchain.cmake").isFile()) return false;
        try (FileInputStream input = new FileInputStream(properties)) {
            Properties metadata = new Properties();
            metadata.load(input);
            File bin = new File(directory, "toolchains/llvm/prebuilt/" + HOST_ALIAS + "/bin");
            File clang = new File(bin, "clang");
            if (!version.equals(metadata.getProperty("Pkg.Revision")) || !clang.canExecute()
                    || !new File(bin, "clang++").canExecute()) return false;
            try (DataInputStream elf = new DataInputStream(new FileInputStream(clang))) {
                byte[] header = new byte[20];
                elf.readFully(header);
                // ELF64, little-endian, AArch64.
                return header[0] == 127 && header[1] == 'E' && header[2] == 'L' && header[3] == 'F'
                    && header[4] == 2 && header[5] == 1 && (header[18] & 255) == 183 && header[19] == 0;
            }
        } catch (IOException | IllegalArgumentException ignored) {
            return false;
        }
    }

    private static void deleteStaging(Path staging) throws IOException {
        if (!Files.exists(staging, LinkOption.NOFOLLOW_LINKS)) return;
        Files.walkFileTree(staging, new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override public FileVisitResult postVisitDirectory(Path directory, IOException error) throws IOException {
                if (error != null) throw error;
                Files.delete(directory);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void check(DownloadControl control) throws InterruptedException {
        if (Thread.currentThread().isInterrupted() || control.currentDecision() != DownloadControl.Decision.CONTINUE)
            throw new InterruptedException("NDK installation cancelled");
    }

    private static void logLine(IdeToolingLog log, String line) throws IOException {
        byte[] bytes = (line + "\n").getBytes(java.nio.charset.StandardCharsets.UTF_8);
        log.write(bytes, bytes.length);
    }

    private IdeNdk() {}
}
