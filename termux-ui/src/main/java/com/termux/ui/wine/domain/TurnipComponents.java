package com.termux.ui.wine.domain;

import com.termux.ui.wine.runtime.NativeTurnipVersions;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/** ARM64 GLIBC/KGSL ICDs, shared by native Wine and the Ubuntu guest, never Bionic ICDs. */
public final class TurnipComponents {
    private TurnipComponents() { }
    public static boolean isBuiltIn(String id) { return NativeTurnipVersions.contains(id); }
    public static boolean uses(String id) {
        return isBuiltIn(id) || (id != null && id.matches("custom-turnip-[A-Za-z0-9._-]+"));
    }
    public static String guestLibraryDirectory(String id) {
        if (!uses(id)) throw new IllegalArgumentException("turnip_component_unsupported");
        return "/opt/games-runtime/" + id + "/lib";
    }
    public static boolean isReady(File directory) {
        try { validatePayload(directory); return true; }
        catch (IOException invalid) { return false; }
    }

    public static void validatePayload(File directory) throws IOException {
        directory = directory.getCanonicalFile();
        File file = new File(directory, "lib/libvulkan_freedreno.so");
        if (!file.isFile() || file.length() < 64 || !file.getAbsoluteFile().equals(file.getCanonicalFile()) ||
                !file.getCanonicalPath().startsWith(directory.getCanonicalPath() + File.separator))
            throw new IOException("turnip_selected_library_missing");
        File api = new File(directory, "lib/vulkan-api-version");
        if (!api.isFile() || api.length() > 16 || !api.getAbsoluteFile().equals(api.getCanonicalFile()))
            throw new IOException("turnip_api_metadata_invalid");
        String value = new String(java.nio.file.Files.readAllBytes(api.toPath()), java.nio.charset.StandardCharsets.US_ASCII);
        if (!value.matches("1\\.[0-4]\\.[0-9]{1,5}\\n?")) throw new IOException("turnip_api_metadata_invalid");
        try (RandomAccessFile input = new RandomAccessFile(file, "r")) {
            if (input.readInt() != 0x7f454c46 || input.readUnsignedByte() != 2 || input.readUnsignedByte() != 1)
                throw new IOException("turnip_elf_class_mismatch");
            input.seek(16);
            if (Short.toUnsignedInt(Short.reverseBytes(input.readShort())) != 3)
                throw new IOException("turnip_not_shared_library");
            if (Short.toUnsignedInt(Short.reverseBytes(input.readShort())) != 183)
                throw new IOException("turnip_elf_machine_mismatch");
        }
    }
}
