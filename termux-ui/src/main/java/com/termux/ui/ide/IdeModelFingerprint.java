package com.termux.ui.ide;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Content identity of local Gradle inputs. Computed on IO workers, never on the UI thread. */
public final class IdeModelFingerprint {
    private static final int MAX_FILES = 100000;
    private static final long MAX_BYTES = 32L * 1024 * 1024;
    private IdeModelFingerprint() { }

    public static String capture(File project) throws Exception {
        File root = project.getCanonicalFile();
        if (!root.isDirectory()) throw new IOException("Project does not exist: " + root);
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        ArrayDeque<File> pending = new ArrayDeque<>(); pending.add(root);
        TreeMap<String, File> inputs = new TreeMap<>();
        int visited = 0;
        while (!pending.isEmpty()) {
            checkCancelled();
            File directory = pending.removeFirst();
            File[] children = directory.listFiles();
            if (children == null) throw new IOException("Cannot inspect Gradle inputs: " + directory);
            for (File child : children) {
                if (++visited > MAX_FILES) throw new IOException("Too many project files to validate Gradle inputs");
                String name = child.getName();
                if (name.equals(".git") || name.equals(".gradle") || name.equals(".idea")
                        || name.equals("node_modules")) continue;
                // Do not follow directory aliases or permit a scan to escape the project.
                if (!child.getAbsoluteFile().equals(child.getCanonicalFile())) {
                    if (child.isDirectory() || configuration(root, child)) throw new IOException("Linked Gradle input is unsupported: " + child);
                    continue;
                }
                if (child.isDirectory()) {
                    // A Java package named 'build' is not a Gradle output directory.
                    if (name.equals("build") && (new File(directory, "build.gradle").isFile()
                            || new File(directory, "build.gradle.kts").isFile())) continue;
                    pending.add(child);
                } else if (child.isFile() && configuration(root, child)) {
                    inputs.put(root.toPath().relativize(child.toPath()).toString().replace('\\', '/'), child);
                }
            }
        }
        long bytes = 0;
        for (Map.Entry<String, File> input : inputs.entrySet()) {
            frame(digest, input.getKey());
            MessageDigest content = MessageDigest.getInstance("SHA-256");
            try (InputStream stream = new FileInputStream(input.getValue())) {
                byte[] buffer = new byte[8192]; int count;
                while ((count = stream.read(buffer)) != -1) {
                    checkCancelled(); bytes += count;
                    if (bytes > MAX_BYTES) throw new IOException("Gradle configuration exceeds validation limit");
                    content.update(buffer, 0, count);
                }
            }
            digest.update(content.digest());
        }
        return hex(digest.digest());
    }
    private static boolean configuration(File root, File file) {
        String name = file.getName();
        String path = root.toPath().relativize(file.toPath()).toString().replace('\\', '/');
        return name.endsWith(".gradle") || name.endsWith(".gradle.kts") || name.endsWith(".toml")
            || name.endsWith(".properties") || name.equals("gradle-wrapper.jar")
            || name.equals("gradlew") || name.equals("gradlew.bat")
            || ((path.startsWith("buildSrc/") || path.startsWith("build-logic/")
                || path.contains("/buildSrc/") || path.contains("/build-logic/"))
                && (name.endsWith(".java") || name.endsWith(".kt")));
    }
    static void frame(MessageDigest digest, String text) {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        digest.update(new byte[] {(byte)(data.length >>> 24), (byte)(data.length >>> 16),
            (byte)(data.length >>> 8), (byte)data.length});
        digest.update(data);
    }
    static String hex(byte[] bytes) {
        StringBuilder result = new StringBuilder();
        for (byte value : bytes) result.append(String.format(Locale.ROOT, "%02x", value & 255));
        return result.toString();
    }
    static void checkCancelled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Project indexing cancelled");
    }
}
