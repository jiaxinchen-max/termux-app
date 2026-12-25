package com.termux.ui.wine.runtime;

import android.os.Build;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;

/** Initial defaults only. Launches always consume the saved profile. */
public enum WineDevicePlatform {
    QUALCOMM, MALI, OTHER;

    public static WineDevicePlatform current() {
        String hardware = text(Build.HARDWARE);
        String device = text(Build.DEVICE) + " " + text(Build.PRODUCT) + " " + text(Build.MODEL);
        String soc = Build.VERSION.SDK_INT >= 31
            ? text(Build.SOC_MANUFACTURER) + " " + text(Build.SOC_MODEL) : "";
        StringBuilder gpu = new StringBuilder();
        for (String path : new String[]{"/sys/class/kgsl/kgsl-3d0/gpu_model",
                "/sys/class/misc/mali0/device/gpuinfo"}) {
            File file = new File(path);
            try {
                if (file.isFile() && file.canRead()) {
                    try (java.io.InputStream input = Files.newInputStream(file.toPath())) {
                        byte[] buffer = new byte[256];
                        int size = input.read(buffer);
                        if (size > 0) gpu.append(' ').append(new String(buffer, 0, size, StandardCharsets.UTF_8));
                    }
                }
            } catch (java.io.IOException | SecurityException ignored) { }
        }
        // These are the system GPU libraries, never a downloaded game/Termux Mesa tree.
        for (String path : new String[]{"/vendor/lib64/egl", "/vendor/lib/egl",
                "/vendor/lib64/hw", "/vendor/lib/hw"}) {
            try {
                String[] names = new File(path).list();
                if (names != null) for (String name : names) {
                    String value = text(name);
                    if (value.contains("mali") || value.contains("adreno") || value.contains("immortalis"))
                        gpu.append(' ').append(value);
                }
            } catch (SecurityException ignored) { }
        }
        return classify(hardware, device, soc, gpu.toString());
    }

    public static WineDevicePlatform classify(String hardware, String device, String soc, String gpu) {
        hardware = text(hardware);
        device = text(device);
        soc = text(soc);
        gpu = text(gpu);
        if (hardware.matches(".*(ranchu|goldfish|cuttlefish|cutf_cvm|vbox|qemu).*" ) ||
                device.matches(".*(sdk_gphone|sdk_google|sdk_phone|emulator|cuttlefish|generic_x86|vsoc_).*"))
            return OTHER;
        boolean mali = gpu.contains("mali") || gpu.contains("immortalis");
        boolean adreno = gpu.contains("adreno") || gpu.contains("freedreno");
        if (mali && adreno) return OTHER;
        if (mali) return MALI;
        if (adreno) return QUALCOMM;
        if ((soc + " " + hardware).matches(".*(?:^|[^a-z0-9])(qualcomm|qcom|msm[0-9]+|sdm[0-9]+|sm[0-9]+)(?:[^a-z0-9]|$).*"))
            return QUALCOMM;
        return OTHER;
    }

    private static String text(String value) { return value == null ? "" : value.toLowerCase(Locale.ROOT); }
}
