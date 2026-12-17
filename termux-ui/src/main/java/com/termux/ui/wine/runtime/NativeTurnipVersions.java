package com.termux.ui.wine.runtime;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Explicit native glibc/KGSL versions; selecting a version never substitutes another. */
public final class NativeTurnipVersions {
    public static final String MESA_27 = "native-turnip-mesa-27.0.0-20261129-r1";
    public static final List<String> IDS = Collections.unmodifiableList(Arrays.asList(
        "native-turnip-v2", "native-turnip-v3.5", "native-turnip-v4", "native-turnip-v5",
        "native-turnip-v6.5", MESA_27));

    private NativeTurnipVersions() { }

    public static boolean contains(String id) { return IDS.contains(id); }

    public static String displayName(String id) {
        if (!contains(id)) throw new IllegalArgumentException("renderer_unsupported:" + id);
        if ("native-turnip-v6.5".equals(id)) return "Mesa 24.1-devel (Turnip v6.5)";
        if (MESA_27.equals(id)) return "Mesa 27.0-devel (20261129-r1)";
        return id.substring("native-".length());
    }
}
