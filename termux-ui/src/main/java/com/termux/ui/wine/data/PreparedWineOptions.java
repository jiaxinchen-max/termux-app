package com.termux.ui.wine.data;

import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.wine.domain.GameRuntimeBackendType;
import com.termux.ui.wine.domain.LaunchSpec;
import com.termux.ui.wine.domain.RuntimeProfile;

import java.io.File;
import java.io.FileOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Frozen input for the persistent settings of a Wine prefix. Session options stay in LaunchSpec. */
public final class PreparedWineOptions {
    private static final String[] OPTIONS = {
        "GAMES_MOUSE_WARP", "GAMES_WINE_DPI", "GAMES_WINE_FONT", "GAMES_WINE_BACKGROUND",
        "GAMES_WINE_THEME", "GAMES_WINDOWS_VERSION", "GAMES_DRIVE_D", "GAMES_DRIVE_E"
    };
    private static final int MAX_OPTIONS_BYTES = 65536;
    private static final String ERROR = "wine_configuration_prepare_required";

    private PreparedWineOptions() {}

    public static File input(File spec) {
        return new File(spec.getPath() + ".wine-options");
    }

    public static String owner(RuntimeProfile profile) {
        return profile.getRuntimeBackendType() == GameRuntimeBackendType.GLIBC_TERMUX_BOX
            ? profile.getId() : profile.getContainerId();
    }

    public static void writeInput(File spec, RuntimeProfile profile) throws IOException {
        File file = input(spec);
        File parent = file.getParentFile();
        if (!parent.isDirectory() && !parent.mkdirs()) throw new IOException("wine_options_directory_failed");
        byte[] snapshot = encode(profile);
        if (snapshot.length > MAX_OPTIONS_BYTES) throw new IOException("wine_configuration_too_large");
        File temporary = File.createTempFile("wine-options-", ".tmp", parent);
        try {
            try (FileOutputStream stream = new FileOutputStream(temporary)) {
                stream.write(snapshot);
                stream.getFD().sync();
            }
            if (!temporary.renameTo(file)) throw new IOException("wine_options_publish_failed");
        } finally {
            temporary.delete();
        }
    }

    public static boolean isReady(GameStoragePaths paths, RuntimeProfile profile) throws IOException {
        return matches(receipt(prefix(paths, profile), owner(profile)), encode(profile));
    }

    public static boolean hasPreparation(GameStoragePaths paths, RuntimeProfile profile) throws IOException {
        return receipt(prefix(paths, profile), owner(profile)).isFile();
    }

    public static void require(GameStoragePaths paths, RuntimeProfile profile) throws IOException {
        if (!isReady(paths, profile)) throw new IOException(ERROR);
    }

    public static void requireLaunchInput(File spec, LaunchSpec launch) throws IOException {
        File prefix = new File(launch.getPrefixPath()).getCanonicalFile();
        String owner = launch.getRuntimeBackendType() == GameRuntimeBackendType.GLIBC_TERMUX_BOX
            ? launch.getGameId() : prefix.getParentFile().getName();
        File input = input(spec);
        if (!matches(receipt(prefix, owner), read(input))) throw new IOException(ERROR);
    }

    private static byte[] read(File file) throws IOException {
        if (!file.isFile() || !file.equals(file.getCanonicalFile()) || file.length() > MAX_OPTIONS_BYTES)
            throw new IOException(ERROR);
        try (FileInputStream stream = new FileInputStream(file)) {
            byte[] bytes = new byte[(int) file.length()];
            int offset = 0;
            while (offset < bytes.length) {
                int length = stream.read(bytes, offset, bytes.length - offset);
                if (length < 0) throw new IOException(ERROR);
                offset += length;
            }
            return bytes;
        }
    }

    private static File prefix(GameStoragePaths paths, RuntimeProfile profile) throws IOException {
        return paths.getContainerPrefixDirectory(profile.getContainerId(),
            profile.getRuntimeBackendType(), profile.getWinePackage()).getCanonicalFile();
    }

    private static File receipt(File prefix, String owner) {
        return new File(prefix, ".games-runtime/wine-options/" + owner);
    }

    private static boolean matches(File file, byte[] expected) throws IOException {
        return file.isFile() && file.length() == expected.length
            && java.util.Arrays.equals(expected, read(file));
    }

    private static byte[] encode(RuntimeProfile profile) {
        StringBuilder text = new StringBuilder("version=1\n");
        field(text, "backend", profile.getRuntimeBackendType().getStorageValue());
        field(text, "wine", profile.getWinePackage());
        field(text, "dx", profile.getDxWrapper());
        Map<String, String> environment = profile.getEnvironment();
        for (String name : OPTIONS) field(text, name, environment.getOrDefault(name, ""));
        return text.toString().getBytes(StandardCharsets.US_ASCII);
    }

    private static void field(StringBuilder text, String name, String value) {
        text.append(name).append('=')
            .append(Base64Text.encode(value.getBytes(StandardCharsets.UTF_8))).append('\n');
    }
}
