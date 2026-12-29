package com.termux.ui.wine.domain;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;

/** GLIBC Vulkan RPC client for the matching in-app Android Vortek server. */
public final class VortekComponents {
    public static final String ID = "shared-vortek-client-r4";
    public static final String SOURCE_COMMIT = "b1730c5def9b575672e671aee11d79ae7adc63d1";
    private static final Set<String> FILES = new HashSet<>(Arrays.asList(
        "lib/libvulkan_vortek.so", "bin/vortek-probe", "build.properties", "LICENSE"));

    private VortekComponents() { }
    public static boolean uses(String id) { return ID.equals(id); }
    public static String guestDirectory() { return "/opt/games-runtime/" + ID; }

    public static void validateCombination(RuntimeProfile profile) {
        if (uses(profile.getGraphicsDriver()) && OpenGLComponents.usesWineD3d(profile.getDxWrapper()))
            throw new IllegalArgumentException("runtime_combination_unsupported:vortek_opengl");
    }

    public static boolean isReady(File root) {
        try { validatePayload(root); return true; }
        catch (IOException invalid) { return false; }
    }

    public static void validatePayload(File root) throws IOException {
        File canonical = root.getCanonicalFile();
        if (!root.getAbsoluteFile().equals(canonical)) throw new IOException("vortek_payload_link");
        File sums = regular(canonical, "SHA256SUMS");
        if (sums.length() > 4096) throw new IOException("vortek_manifest_invalid");
        Set<String> found = new HashSet<>();
        for (String line : new String(Files.readAllBytes(sums.toPath()), StandardCharsets.US_ASCII).split("\n")) {
            if (!line.matches("[0-9a-f]{64}  [A-Za-z0-9/._-]+")) throw new IOException("vortek_manifest_invalid");
            String name = line.substring(66);
            if (!FILES.contains(name) || !found.add(name)) throw new IOException("vortek_manifest_invalid");
            File payload = regular(canonical, name);
            if (!line.substring(0, 64).equals(sha256(payload))) throw new IOException("vortek_payload_digest_mismatch:" + name);
            if (name.startsWith("lib/") || name.startsWith("bin/")) OpenGLComponents.validateElf(payload);
        }
        if (!found.equals(FILES)) throw new IOException("vortek_payload_incomplete");
        Properties build = new Properties();
        try (InputStream input = Files.newInputStream(regular(canonical, "build.properties").toPath())) {
            build.load(input);
        }
        for (String[] entry : new String[][]{{"commit", SOURCE_COMMIT}, {"protocol", "termux-v1"},
                {"clientRevision", "4"}, {"loaderInterface", "5"},
                {"architecture", "aarch64"}, {"libc", "glibc"}})
            if (!entry[1].equals(build.getProperty(entry[0]))) throw new IOException("vortek_metadata_mismatch:" + entry[0]);
        java.util.ArrayDeque<File> pending = new java.util.ArrayDeque<>();
        pending.add(canonical);
        int entries = 0;
        while (!pending.isEmpty()) {
            File file = pending.removeFirst();
            if (++entries > 16 || !file.getAbsoluteFile().equals(file.getCanonicalFile()))
                throw new IOException("vortek_payload_link_or_limit");
            if (file.isDirectory()) {
                File[] children = file.listFiles();
                if (children == null) throw new IOException("vortek_payload_unreadable");
                java.util.Collections.addAll(pending, children);
            } else {
                String name = canonical.toPath().relativize(file.toPath()).toString();
                if (!FILES.contains(name) && !name.equals("SHA256SUMS") && !name.equals(".wine-component.properties"))
                    throw new IOException("vortek_payload_unlisted:" + name);
            }
        }
    }

    private static File regular(File root, String name) throws IOException {
        File file = new File(root, name);
        if (!file.getAbsoluteFile().equals(file.getCanonicalFile()) || !file.isFile() ||
            file.length() == 0 || file.length() > 8L * 1024 * 1024 ||
            !file.getCanonicalPath().startsWith(root.getPath() + File.separator))
            throw new IOException("vortek_payload_missing_or_link:" + name);
        return file;
    }

    private static String sha256(File file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input = Files.newInputStream(file.toPath())) {
                byte[] buffer = new byte[32768]; int count;
                while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
            }
            StringBuilder text = new StringBuilder();
            for (byte value : digest.digest()) text.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
            return text.toString();
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
}
