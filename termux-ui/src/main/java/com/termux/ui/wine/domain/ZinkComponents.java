package com.termux.ui.wine.domain;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Independent ARM64 GLIBC OpenGL selection; never an alias for a Vulkan driver. */
public final class ZinkComponents {
    public static final String KEY = "GAMES_ZINK_COMPONENT_ID";
    /** Internal absence marker for non-Turnip renderers; never a selectable value. */
    public static final String DISABLED = "disabled";
    public static final String DEFAULT_ID = "mesa-zink-27.0.0-devel-20261129-r1";
    public static final String VORTEK_ID = "mesa-zink-vortek-24.1.7-20261228-r1";

    private ZinkComponents() { }

    public static boolean isBuiltIn(String id) { return DEFAULT_ID.equals(id) || VORTEK_ID.equals(id); }

    public static String defaultForDriver(String driver) {
        if (VortekComponents.uses(driver)) return VORTEK_ID;
        if (TurnipComponents.uses(driver)) return DEFAULT_ID;
        return DISABLED;
    }

    public static boolean matchesDriver(String driver, String id) {
        return supports(driver) && defaultForDriver(driver).equals(id);
    }

    public static String version(String id) {
        validateValue(id);
        return VORTEK_ID.equals(id) ? "24.1.7" : "27.0.0-devel";
    }

    public static void validateValue(String id) {
        if (!isBuiltIn(id))
            throw new IllegalArgumentException("zink_selection_invalid");
    }

    public static boolean supports(String driver) { return TurnipComponents.uses(driver) || VortekComponents.uses(driver); }

    /** VirGL/software renderers cannot inherit private Zink libraries from their profile. */
    public static String selected(RuntimeProfile profile) {
        if (!supports(profile.getGraphicsDriver())) return DISABLED;
        String id = profile.getEnvironment().get(KEY);
        if (id == null) throw new IllegalArgumentException("zink_selection_required");
        validateValue(id);
        if (!matchesDriver(profile.getGraphicsDriver(), id))
            throw new IllegalArgumentException("zink_selection_invalid");
        return id;
    }

    public static boolean enabled(RuntimeProfile profile) { return !DISABLED.equals(selected(profile)); }

    /** Archive SHA256 is pinned by the catalog; this manifest also detects damaged runtime copies. */
    public static void validatePayload(File root, String id) throws IOException {
        if (!isBuiltIn(id)) throw new IOException("zink_component_unknown");
        File canonical = root.getCanonicalFile();
        if (!root.getAbsoluteFile().equals(canonical)) throw new IOException("zink_payload_link");
        File manifest = regular(canonical, "SHA256SUMS");
        if (manifest.length() > 32768) throw new IOException("zink_manifest_invalid");
        Set<String> paths = new HashSet<>();
        for (String line : new String(Files.readAllBytes(manifest.toPath()), StandardCharsets.US_ASCII).split("\n")) {
            if (!line.matches("[0-9a-f]{64}  (?:native/lib|lib|share)/[A-Za-z0-9/._+-]+"))
                throw new IOException("zink_manifest_invalid");
            String path = line.substring(66);
            if (!paths.add(path) || paths.size() > 128 || path.contains("..") || path.contains("//"))
                throw new IOException("zink_manifest_invalid");
            File file = regular(canonical, path);
            if (!line.substring(0, 64).equals(sha256(file))) throw new IOException("zink_payload_digest_mismatch:" + path);
            if (path.startsWith("lib/") || path.startsWith("native/lib/")) OpenGLComponents.validateElf(file);
        }
        if (!paths.containsAll(Arrays.asList("lib/libGL.so.1",
                "lib/dri/zink_dri.so", "lib/libvulkan.so.1", "native/lib/libxcb.so.1",
                "lib/libGLX_mesa.so.0", "lib/libEGL_mesa.so.0", "lib/libEGL.so.1", "lib/libGLX.so.0",
                "lib/libOpenGL.so.0", "lib/libGLdispatch.so.0", "share/glvnd/egl_vendor.d/50_mesa.json",
                "share/build.properties", "share/licenses/mesa.txt", "share/licenses/native-libxcb.txt")))
            throw new IOException("zink_payload_incomplete");
        if (DEFAULT_ID.equals(id) && !paths.contains("lib/libgallium-27.0.0-devel.so"))
            throw new IOException("zink_payload_incomplete");
        java.util.Properties build = new java.util.Properties();
        try (java.io.InputStream input = Files.newInputStream(new File(canonical, "share/build.properties").toPath())) {
            build.load(input);
        } catch (IllegalArgumentException invalid) {
            throw new IOException("zink_build_metadata_invalid", invalid);
        }
        String[][] required = {{"componentId", id}, {"architecture", "aarch64"}, {"libc", "glibc"},
            {"sourceCommit", VORTEK_ID.equals(id) ? "c096106587dda93e7d80ebef08a61702556c14a9" : "406c855703729224ee9eb2cbe9334f687167f99d"}, {"version", version(id)},
            {"minimumGlibc", "2.38"}, {"galliumDrivers", "zink"}, {"llvm", "disabled"},
            {"glvnd", "enabled"}, {"egl", "enabled"}, {"glx", "dri"}, {"nativeXcbVersion", "1.17.0"},
            {"nativeXcbSocketPrefix", "/data/data/com.termux/files/usr/tmp/.X11-unix/X"},
            {"nativeXcbSourceSha256", "2c69287424c9e2128cb47ffe92171e10417041ec2963bceafb65cb3fcf8f0b85"}};
        for (String[] entry : required) {
            if (!entry[1].equals(build.getProperty(entry[0])))
                throw new IOException("zink_build_metadata_mismatch:" + entry[0]);
        }
        java.util.ArrayDeque<File> pending = new java.util.ArrayDeque<>();
        pending.add(canonical);
        int count = 0;
        while (!pending.isEmpty()) {
            File file = pending.removeFirst();
            if (++count > 256 || !file.getAbsoluteFile().equals(file.getCanonicalFile()))
                throw new IOException("zink_payload_link_or_limit");
            if (file.isDirectory()) {
                File[] children = file.listFiles();
                if (children == null) throw new IOException("zink_payload_unreadable");
                java.util.Collections.addAll(pending, children);
            } else {
                String relative = canonical.toPath().relativize(file.toPath()).toString();
                if (!paths.contains(relative) && !relative.equals("SHA256SUMS") && !relative.equals(".wine-component.properties"))
                    throw new IOException("zink_payload_unlisted:" + relative);
            }
        }
    }

    private static File regular(File root, String path) throws IOException {
        File file = new File(root, path);
        if (!file.getAbsoluteFile().equals(file.getCanonicalFile()) || !file.isFile() ||
                file.length() == 0 || file.length() > 128L * 1024 * 1024 ||
                !file.getCanonicalPath().startsWith(root.getPath() + File.separator))
            throw new IOException("zink_payload_missing_or_link:" + path);
        return file;
    }

    private static String sha256(File file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (java.io.InputStream input = Files.newInputStream(file.toPath())) {
                byte[] buffer = new byte[32768]; int count;
                while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
            }
            StringBuilder text = new StringBuilder();
            for (byte value : digest.digest()) text.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
            return text.toString();
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
}
