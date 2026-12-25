package com.termux.ui.components.install;

import com.termux.ui.components.ComponentStoragePaths;
import com.termux.ui.components.index.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Properties;

/** Current installer receipt/layout shared by offline visibility and preparation regressions. */
public final class RestoredComponentFixture {
    public static ComponentIndex index() throws IOException {
        try (InputStream input = RestoredComponentFixture.class.getClassLoader()
                .getResourceAsStream("termux-app-packages/index-v1.json")) {
            return new ComponentIndexParser().parse(input);
        }
    }

    public static File restore(File files, String id) throws Exception {
        ComponentDescriptor descriptor = index().find(id).get();
        File root = new File(new ComponentStoragePaths(files).getInstallDirectory(), id);
        File version = new File(root, "versions/v" + descriptor.getVersion());
        version.mkdirs();
        Properties receipt = new Properties();
        receipt.setProperty("schemaVersion", "1");
        receipt.setProperty("packageName", id);
        receipt.setProperty("version", Integer.toString(descriptor.getVersion()));
        receipt.setProperty("sha256", descriptor.getSha256());
        receipt.setProperty("taskId", "offline.current");
        store(new File(version, ".wine-component.properties"), receipt);
        Properties pointer = new Properties();
        pointer.setProperty("schemaVersion", "1"); pointer.setProperty("active", version.getName());
        pointer.setProperty("previous", ""); store(new File(root, "active.properties"), pointer);
        return version;
    }

    public static void hostPayload(File root) throws IOException {
        elf(new File(root, "bin/virgl_test_server")); elf(new File(root, "lib/libvirglrenderer.so"));
    }

    public static void elf(File file) throws IOException {
        byte[] value = new byte[128];
        value[0] = 0x7f; value[1] = 'E'; value[2] = 'L'; value[3] = 'F';
        value[4] = 2; value[5] = 1; value[16] = 3; value[18] = (byte)183;
        write(file, value);
    }

    public static void dxvkPayload(File root) throws IOException {
        for (String bits : new String[]{"x64", "x32"})
            for (String name : new String[]{"d3d9", "d3d11", "dxgi"}) {
                byte[] value = new byte[160]; value[0] = 'M'; value[1] = 'Z';
                value[0x3c] = 64; value[64] = 'P'; value[65] = 'E';
                int machine = bits.equals("x64") ? 0x8664 : 0x14c;
                value[68] = (byte)machine; value[69] = (byte)(machine >> 8);
                write(new File(root, bits + "/" + name + ".dll"), value);
            }
    }

    public static void write(File file, String value) throws IOException {
        write(file, value.getBytes(StandardCharsets.UTF_8));
    }
    public static void write(File file, byte[] value) throws IOException {
        file.getParentFile().mkdirs(); Files.write(file.toPath(), value);
    }
    private static void store(File file, Properties value) throws IOException {
        file.getParentFile().mkdirs();
        try (OutputStream output = new FileOutputStream(file)) { value.store(output, null); }
    }
}
