package com.termux.ui.ide;

import android.content.Context;
import android.os.Build;
import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.json.JSONObject;

/** Selects explicit databases or the selected Android module's AGP-published database. */
final class IdeNativeCompilationDatabase {
    static final long MAX_BYTES = 8L * 1024 * 1024;
    private static final String[] ABIS = {"arm64-v8a", "armeabi-v7a", "x86_64", "x86", "riscv64"};

    static File find(Context context, IdeToolchain toolchain, File project, File source) throws Exception {
        File explicit = explicit(project, source);
        if (explicit != null) return explicit;
        if (!hasAgpPublications(project, source)) return null;
        JSONObject model = new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project, toolchain.identity());
        return fromModel(project, source, model, Build.SUPPORTED_ABIS);
    }

    static File explicit(File project, File source) throws IOException {
        if (IdeLinuxProject.isWindows(project) && in(project, source)) {
            File windows = database(project, new File(project, IdeLinuxProject.WINDOWS_BUILD + "/compile_commands.json"));
            if (windows != null) return windows;
        }
        for (File directory = source.getParentFile(); directory != null && in(project, directory); directory = directory.getParentFile()) {
            for (String path : new String[] {"compile_commands.json", "build/compile_commands.json", "build/termux-native/compile_commands.json"}) {
                File candidate = database(project, new File(directory, path));
                if (candidate != null) return candidate;
            }
        }
        return null;
    }

    private static boolean hasAgpPublications(File project, File source) throws IOException {
        for (File directory = source.getParentFile(); directory != null && in(project, directory); directory = directory.getParentFile()) {
            File tools = new File(directory, ".cxx/tools").getCanonicalFile();
            if (in(directory, tools) && tools.isDirectory()) return true;
        }
        return false;
    }

    static File fromModel(File project, File source, JSONObject model, String[] preferredAbis) throws Exception {
        IdeModuleContexts.Module module = new IdeModuleContexts(model).forFile(source);
        if (module == null || !"Android".equals(module.type) || !module.variant.matches("[A-Za-z0-9_]+")) return null;
        File directory = module.directory.getCanonicalFile();
        if (!in(project, directory)) return null;
        // AGP republishes here for IDEs. Its hashed build directories can outlive a variant change.
        File staging = new File(directory, ".cxx").getCanonicalFile();
        File variant = new File(staging, "tools/" + module.variant).getCanonicalFile();
        if (!in(directory, staging) || !in(staging, variant)) return null;
        Map<String, File> available = new LinkedHashMap<>();
        for (String abi : ABIS) {
            File candidate = database(staging, new File(variant, abi + "/compile_commands.json"));
            if (candidate != null) available.put(abi, candidate);
        }
        for (String abi : preferredAbis) {
            File preferred = available.get(abi);
            if (preferred != null) return preferred;
        }
        return available.size() == 1 ? available.values().iterator().next() : null;
    }

    private static File database(File root, File file) throws IOException {
        File canonical = file.getCanonicalFile();
        return in(root, canonical) && canonical.isFile() && canonical.length() > 0 && canonical.length() <= MAX_BYTES
            ? canonical : null;
    }

    private static boolean in(File root, File file) {
        return root.equals(file) || file.getPath().startsWith(root.getPath() + File.separator);
    }

    private IdeNativeCompilationDatabase() { }
}
