package com.termux.ui.wine.domain;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Upstream Windows DLL releases shared by the two Wine backends, never ELF drivers. */
public final class SharedDxvkComponents {
    private static final List<String> IDS = Collections.unmodifiableList(Arrays.asList(
        "shared-dxvk-verteck-1.10.3",
        "shared-dxvk-3.2.1",
        "shared-dxvk-3.1.1",
        "shared-dxvk-3.0.2",
        "shared-dxvk-2.7.1",
        "shared-dxvk-2.6.2",
        "shared-dxvk-2.5.3",
        "shared-dxvk-2.4.1",
        "shared-dxvk-2.3.1",
        "shared-dxvk-2.2",
        "shared-dxvk-2.1",
        "shared-dxvk-2.0",
        "shared-dxvk-gplasync-3.1.1-1",
        "shared-dxvk-gplasync-3.0-1",
        "shared-dxvk-gplasync-2.7.1-1",
        "shared-dxvk-gplasync-2.6.2-1",
        "shared-dxvk-gplasync-2.5.3-1",
        "shared-dxvk-gplasync-2.4.1-1",
        "shared-dxvk-gplasync-2.3.1-1",
        "shared-dxvk-gplasync-2.1-4"));

    private SharedDxvkComponents() { }
    public static boolean isBuiltIn(String id) { return IDS.contains(id); }
    public static List<String> ids() { return IDS; }

    /** Accept exactly one upstream layout, with or without its single wrapper directory. */
    public static File payloadRoot(File directory) throws IOException {
        File root = directory.getCanonicalFile();
        File selected = null;
        if (new File(root, "x64/d3d11.dll").isFile()) selected = root;
        File[] children = root.listFiles();
        if (children == null) throw new IOException("shared_dxvk_payload_unreadable");
        for (File child : children) {
            if (child.isDirectory() && new File(child, "x64/d3d11.dll").isFile()) {
                if (selected != null) throw new IOException("shared_dxvk_payload_ambiguous");
                selected = child;
            }
        }
        if (selected == null || !selected.equals(selected.getCanonicalFile())) {
            throw new IOException("shared_dxvk_payload_missing");
        }
        validateArchitecture(selected, "x64", 0x8664);
        validateArchitecture(selected, "x32", 0x14c);
        return selected;
    }

    private static void validateArchitecture(File root, String bits, int machine) throws IOException {
        File directory = new File(root, bits);
        if (!directory.equals(directory.getCanonicalFile())) throw new IOException("shared_dxvk_payload_link");
        for (String name : new String[]{"d3d9.dll", "d3d11.dll", "dxgi.dll"}) {
            if (!new File(directory, name).isFile()) throw new IOException("shared_dxvk_payload_incomplete:" + bits);
        }
        File[] dlls = directory.listFiles((dir, name) -> name.endsWith(".dll"));
        if (dlls == null) throw new IOException("shared_dxvk_payload_unreadable");
        for (File dll : dlls) {
            if (!dll.equals(dll.getCanonicalFile()) || !dll.isFile()) throw new IOException("shared_dxvk_payload_link");
            try (RandomAccessFile file = new RandomAccessFile(dll, "r")) {
                if (file.length() < 64 || file.readUnsignedByte() != 'M' || file.readUnsignedByte() != 'Z') {
                    throw new IOException("shared_dxvk_invalid_pe");
                }
                file.seek(0x3c);
                long offset = Integer.toUnsignedLong(Integer.reverseBytes(file.readInt()));
                if (offset < 64 || offset > file.length() - 6) throw new IOException("shared_dxvk_invalid_pe");
                file.seek(offset);
                if (file.readInt() != 0x50450000 || Short.toUnsignedInt(Short.reverseBytes(file.readShort())) != machine) {
                    throw new IOException("shared_dxvk_architecture_mismatch:" + bits);
                }
            }
        }
    }
}
