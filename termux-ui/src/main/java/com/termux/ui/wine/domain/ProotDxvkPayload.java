package com.termux.ui.wine.domain;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Locale;

/** Windows DLL ABI selection, independent of Wine's native Unix architecture. */
public final class ProotDxvkPayload {
    private ProotDxvkPayload() { }

    public static boolean uses(String id) {
        return id != null && (id.startsWith("rootfs_dxvk_") ||
            id.startsWith("custom-dxvk-") || SharedDxvkComponents.isBuiltIn(id));
    }

    /** Returns the selected 64-bit and 32-bit directories from one immutable package. */
    public static File[] resolve(File directory, RuntimeTranslator translator) throws IOException {
        File root = directory.getCanonicalFile(), selected = null;
        if (hasPayload(root)) selected = root;
        File[] children = root.listFiles();
        if (children == null) throw new IOException("rootfs_dxvk_payload_unreadable");
        for (File child : children) {
            if (child.isDirectory() && hasPayload(child)) {
                if (selected != null) throw new IOException("rootfs_dxvk_payload_ambiguous");
                selected = child;
            }
        }
        if (selected == null || !selected.equals(selected.getCanonicalFile()))
            throw new IOException("rootfs_dxvk_payload_missing");
        if (new File(selected, "x32").exists() && new File(selected, "x86").exists())
            throw new IOException("rootfs_dxvk_payload_ambiguous");
        File high = new File(selected, translator == RuntimeTranslator.HANGOVER &&
            new File(selected, "arm64ec").exists() ? "arm64ec" : "x64");
        File low = new File(selected, new File(selected, "x32").exists() ? "x32" : "x86");
        if (!high.isDirectory() && new File(selected, "arm64ec").exists())
            throw new IOException("dxvk_arm64ec_requires_hangover");
        String actual = validateDirectory(high, true, translator);
        if (!high.getName().equals(actual)) throw new IOException("rootfs_dxvk_architecture_mismatch");
        validateDirectory(low, false, translator);
        return new File[]{high, low};
    }

    private static boolean hasPayload(File root) {
        return new File(root, "x64/d3d11.dll").isFile() ||
            new File(root, "arm64ec/d3d11.dll").isFile();
    }

    public static String validateDirectory(File directory, boolean high,
                                          RuntimeTranslator translator) throws IOException {
        if (!directory.isDirectory() || !directory.getAbsoluteFile().equals(directory.getCanonicalFile()))
            throw new IOException("rootfs_dxvk_payload_missing_or_link");
        for (String required : new String[]{"d3d11.dll", "dxgi.dll"})
            if (!new File(directory, required).isFile())
                throw new IOException("rootfs_dxvk_payload_incomplete");
        File[] dlls = directory.listFiles((dir, name) -> name.toLowerCase(Locale.ROOT).endsWith(".dll"));
        if (dlls == null) throw new IOException("rootfs_dxvk_payload_unreadable");
        String architecture = null;
        for (File dll : dlls) {
            int machine = machine(dll);
            String actual;
            if (!high && machine == 0x14c) actual = "x86";
            else if (high && machine == 0x8664) actual = "x64";
            else if (high && translator == RuntimeTranslator.HANGOVER &&
                    (machine == 0xa641 || machine == 0xa64e)) actual = "arm64ec";
            else throw new IOException("rootfs_dxvk_architecture_mismatch");
            if (architecture != null && !architecture.equals(actual))
                throw new IOException("rootfs_dxvk_mixed_architectures");
            architecture = actual;
        }
        return architecture;
    }

    private static int machine(File dll) throws IOException {
        if (!dll.isFile() || !dll.getAbsoluteFile().equals(dll.getCanonicalFile()))
            throw new IOException("rootfs_dxvk_payload_missing_or_link");
        try (RandomAccessFile input = new RandomAccessFile(dll, "r")) {
            if (input.length() < 88 || input.readUnsignedShort() != 0x4d5a)
                throw new IOException("rootfs_dxvk_invalid_pe");
            input.seek(0x3c);
            long offset = Integer.toUnsignedLong(Integer.reverseBytes(input.readInt()));
            if (offset < 64 || offset > input.length() - 24)
                throw new IOException("rootfs_dxvk_invalid_pe");
            input.seek(offset);
            if (input.readInt() != 0x50450000) throw new IOException("rootfs_dxvk_invalid_pe");
            int machine = Short.toUnsignedInt(Short.reverseBytes(input.readShort()));
            input.seek(offset + 22);
            if ((Short.toUnsignedInt(Short.reverseBytes(input.readShort())) & 0x2000) == 0)
                throw new IOException("rootfs_dxvk_not_dll");
            return machine;
        }
    }
}
