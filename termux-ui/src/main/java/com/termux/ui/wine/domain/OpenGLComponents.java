package com.termux.ui.wine.domain;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Exact, reviewed payload identities. Windows wrappers, GLIBC clients and Bionic hosts differ. */
public final class OpenGLComponents {
    public static final String HOST_KEY = "GAMES_VIRGL_RENDERER_ID";
    public static final String DEFAULT_HOST = "virglrenderer-host-1.3.0-3";
    public static final List<String> WINED3D = Collections.unmodifiableList(Arrays.asList(
        "shared-wined3d-10.0", "shared-wined3d-8.20", "shared-wined3d-8.0.2",
        "shared-wined3d-7.21", "shared-wined3d-7.8", "shared-wined3d-7.2",
        "shared-wined3d-4.21", "shared-wined3d-4.13"));
    public static final List<String> CLIENTS = Collections.unmodifiableList(Arrays.asList(
        "mesa-virgl-24.0.0-devel", "mesa-virgl-22.1.7", "mesa-virgl-19.1.8", "mesa-virgl-18.3.0-devel"));
    public static final List<String> HOSTS = Collections.unmodifiableList(Arrays.asList(
        DEFAULT_HOST, "virglrenderer-host-1.1.1-5", "virglrenderer-host-1.1.0-19"));
    public static final List<String> DLLS = Collections.unmodifiableList(Arrays.asList(
        "d3d8", "d3d9", "d3d10", "d3d10_1", "d3d10core", "d3d11", "dxgi", "ddraw", "wined3d"));

    private OpenGLComponents() { }
    public static boolean isWineD3d(String id) { return WINED3D.contains(id); }
    public static boolean isClient(String id) { return CLIENTS.contains(id); }
    public static boolean isHost(String id) { return HOSTS.contains(id); }
    public static boolean contains(String id) { return isWineD3d(id) || isClient(id) || isHost(id) || ZinkComponents.isBuiltIn(id) || VortekComponents.uses(id); }
    public static boolean usesVirgl(String id) {
        return isClient(id) || "virgl".equals(id) || "virgl-mesa".equals(id) || "rootfs-virgl-mesa".equals(id);
    }
    public static boolean usesWineD3d(String id) {
        return isWineD3d(id) || "wined3d".equals(id) || "rootfs-wined3d".equals(id);
    }
    public static String host(RuntimeProfile profile) {
        String value = profile.getEnvironment().get(HOST_KEY);
        if (value == null || value.isEmpty()) return isClient(profile.getGraphicsDriver()) ? DEFAULT_HOST : "";
        if (!isHost(value)) throw new IllegalArgumentException("virgl_host_selection_invalid");
        return value;
    }
    public static void validateCombination(RuntimeProfile profile) {
        ZinkComponents.selected(profile);
        VortekComponents.validateCombination(profile);
        if (usesVirgl(profile.getGraphicsDriver()) && !usesWineD3d(profile.getDxWrapper()))
            throw new IllegalArgumentException("runtime_combination_unsupported:virgl_vulkan");
        if (isWineD3d(profile.getDxWrapper()) && profile.getRuntimeBackendType() == GameRuntimeBackendType.ROOTFS_PROOT &&
            profile.getWinePackage().startsWith("rootfs_hangover_"))
            throw new IllegalArgumentException("wined3d_hangover_architecture_unsupported");
        if (usesVirgl(profile.getGraphicsDriver())) host(profile);
    }

    public static File publishedDirectory(File files, String id) {
        if (!contains(id)) throw new IllegalArgumentException("opengl_component_unknown");
        return new File(files, isHost(id) ? "usr/opt/virglrenderer/" + id : "usr/glibc/components/" + id);
    }

    /** Validate the normalized, link-free payload without executing imported code. */
    public static void validatePayload(File directory, String id) throws IOException {
        if (!contains(id)) throw new IOException("opengl_component_unknown");
        if (VortekComponents.uses(id)) {
            VortekComponents.validatePayload(directory);
        } else if (ZinkComponents.isBuiltIn(id)) {
            ZinkComponents.validatePayload(directory, id);
        } else if (isWineD3d(id)) {
            for (String bits : new String[]{"system32", "syswow64"}) {
                for (String dll : DLLS) validatePe(file(directory, bits + "/" + dll + ".dll"),
                    "system32".equals(bits) ? 0x8664 : 0x14c);
            }
        } else if (isClient(id)) {
            validateElf(file(directory, "lib/libGL.so.1"));
            validateElf(file(directory, "lib/libglapi.so.0"));
            ClientElfSearchPath.validate(file(directory, "lib/libGL.so.1"));
            ClientElfSearchPath.validate(file(directory, "lib/libglapi.so.0"));
        } else {
            validateElf(file(directory, "bin/virgl_test_server"));
            validateElf(file(directory, "lib/libvirglrenderer.so"));
        }
    }

    private static File file(File directory, String relative) throws IOException {
        File root = directory.getCanonicalFile(), value = new File(directory, relative);
        if (!directory.getAbsoluteFile().equals(root) || !value.getAbsoluteFile().equals(value.getCanonicalFile()) ||
            !value.isFile() || value.length() < 24 || !value.getCanonicalPath().startsWith(root.getPath() + File.separator))
            throw new IOException("opengl_payload_missing_or_link:" + relative);
        return value;
    }
    static void validateElf(File file) throws IOException {
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            if (input.readInt() != 0x7f454c46 || input.readUnsignedByte() != 2 || input.readUnsignedByte() != 1)
                throw new IOException("opengl_elf_class_mismatch");
            input.seek(18);
            if (Short.toUnsignedInt(Short.reverseBytes(input.readShort())) != 183)
                throw new IOException("opengl_elf_machine_mismatch");
        }
    }
    private static void validatePe(File file, int machine) throws IOException {
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            if (input.length() < 64 || input.readUnsignedShort() != 0x4d5a) throw new IOException("wined3d_invalid_pe");
            input.seek(0x3c);
            long offset = Integer.toUnsignedLong(Integer.reverseBytes(input.readInt()));
            if (offset < 64 || offset > input.length() - 6) throw new IOException("wined3d_invalid_pe");
            input.seek(offset);
            if (input.readInt() != 0x50450000 || Short.toUnsignedInt(Short.reverseBytes(input.readShort())) != machine)
                throw new IOException("wined3d_pe_architecture_mismatch");
        }
    }
}
