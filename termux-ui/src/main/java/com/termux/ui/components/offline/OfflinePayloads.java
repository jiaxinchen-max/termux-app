package com.termux.ui.components.offline;

import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;

/** Streaming verification, including the actual contents of this batch's committed versions. */
public final class OfflinePayloads {
    public interface Check { void run() throws IOException; }
    private OfflinePayloads() { }

    public static String digest(File file, Check check) throws IOException {
        MessageDigest digest = OfflineBundleArchive.sha256();
        try (InputStream input = new FileInputStream(file)) {
            byte[] buffer = new byte[128 * 1024]; int n;
            while ((n = input.read(buffer)) != -1) { check.run(); digest.update(buffer, 0, n); }
        }
        return OfflineBundleArchive.hex(digest.digest());
    }

    public static void verify(File file, long size, String sha, Check check) throws IOException {
        if (!sha.matches("[a-f0-9]{64}") || !file.isFile() || file.length() != size ||
                !sha.equals(digest(file, check))) throw new IOException("offline_payload_mismatch");
    }

    public static String fingerprint(File directory, Check check) throws IOException {
        MessageDigest digest = OfflineBundleArchive.sha256();
        long[] budget = {0, 0};
        fingerprint(directory.toPath(), directory.toPath(), digest, budget, check);
        return OfflineBundleArchive.hex(digest.digest());
    }

    private static void fingerprint(Path root, Path file, MessageDigest digest, long[] budget, Check check) throws IOException {
        check.run();
        if (++budget[0] > 100_010) throw new IOException("offline_installed_entry_limit");
        String type = Files.isSymbolicLink(file) ? "L" : Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS) ? "D" : "F";
        String value = root.relativize(file).toString();
        update(digest, type); update(digest, value);
        if (type.equals("L")) update(digest, Files.readSymbolicLink(file).toString());
        else if (type.equals("D")) {
            File[] children = file.toFile().listFiles();
            if (children == null) throw new IOException("offline_installed_unreadable");
            Arrays.sort(children, Comparator.comparing(File::getName));
            for (File child : children) fingerprint(root, child.toPath(), digest, budget, check);
        } else {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) throw new IOException("offline_installed_file_type");
            long size = Files.size(file); budget[1] += size;
            if (size < 0 || budget[1] > 8L * 1024 * 1024 * 1024) throw new IOException("offline_installed_size_limit");
            update(digest, Long.toString(size)); update(digest, file.toFile().canExecute() ? "x" : "-");
            update(digest, digest(file.toFile(), check));
        }
    }

    private static void update(MessageDigest digest, String value) {
        byte[] bytes = value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        digest.update(java.nio.ByteBuffer.allocate(4).putInt(bytes.length).array()); digest.update(bytes);
    }
}
