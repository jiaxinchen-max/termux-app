package com.termux.ui.ide;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class IdeNativeCompilationDatabaseTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test public void choosesOwningModuleExactVariantAndPreferredAbi() throws Exception {
        File root = temporary.getRoot().getCanonicalFile();
        File source = fixture(root, "features/native/src/main/cpp/demo.cpp");
        File chosen = fixture(root, "features/native/.cxx/tools/freeDebug/arm64-v8a/compile_commands.json");
        fixture(root, "features/native/.cxx/tools/freeDebug/x86_64/compile_commands.json");
        fixture(root, "features/native/.cxx/tools/freeRelease/arm64-v8a/compile_commands.json");
        fixture(root, "features/.cxx/tools/freeDebug/arm64-v8a/compile_commands.json");
        JSONObject model = model(module(root, "features", "freeDebug"), module(root, "features/native", "freeDebug"));
        assertEquals(chosen, IdeNativeCompilationDatabase.fromModel(root, source, model, new String[] {"arm64-v8a", "x86_64"}));
        assertNull(IdeNativeCompilationDatabase.fromModel(root, source, model, new String[] {"x86"}));
    }

    @Test public void usesOnlyPublishedFilesForTheSelectedVariant() throws Exception {
        File root = temporary.getRoot().getCanonicalFile();
        File source = fixture(root, "app/src/main/cpp/demo.c");
        fixture(root, "app/.cxx/tools/release/arm64-v8a/compile_commands.json");
        fixture(root, "app/.cxx/Debug/oldHash/arm64-v8a/compile_commands.json");
        JSONObject model = model(module(root, "app", "debug"));
        assertNull(IdeNativeCompilationDatabase.fromModel(root, source, model, new String[] {"arm64-v8a"}));
        File crossAbi = fixture(root, "app/.cxx/tools/debug/x86_64/compile_commands.json");
        assertEquals(crossAbi, IdeNativeCompilationDatabase.fromModel(root, source, model, new String[] {"arm64-v8a"}));
    }

    @Test public void explicitDatabaseSearchStillPrefersTheNearestProjectDirectory() throws Exception {
        File root = temporary.getRoot().getCanonicalFile();
        File source = fixture(root, "app/src/main/cpp/demo.cpp");
        File top = fixture(root, "compile_commands.json");
        assertEquals(top, IdeNativeCompilationDatabase.explicit(root, source));
        File app = fixture(root, "app/build/termux-native/compile_commands.json");
        assertEquals(app, IdeNativeCompilationDatabase.explicit(root, source));
    }

    private static File fixture(File root, String path) throws Exception {
        File file = new File(root, path);
        Files.createDirectories(file.getParentFile().toPath());
        Files.write(file.toPath(), "[]\n".getBytes(StandardCharsets.UTF_8));
        return file;
    }

    private static JSONObject module(File root, String name, String variant) throws Exception {
        return new JSONObject().put("type", "Android").put("variant", variant)
            .put("metadata", new JSONObject().put("projectPath", ":" + name.replace('/', ':'))
                .put("projectDir", new File(root, name).getPath()))
            .put("selectedSourceSets", new JSONArray().put(new JSONObject()));
    }

    private static JSONObject model(JSONObject... modules) throws Exception {
        JSONArray all = new JSONArray();
        for (JSONObject module : modules) all.put(module);
        return new JSONObject().put("modules", all);
    }
}
