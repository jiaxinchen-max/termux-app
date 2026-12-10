package com.termux.ui.ide;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import org.json.JSONArray;

/** Independent Algorithm recipes reuse the console build backends in a private staging project. */
@androidx.annotation.RequiresApi(26)
public final class IdeAlgorithmTemplate {
    public static final String MARKER = ".termux-ide-algorithm.json";
    private IdeAlgorithmTemplate() { }

    public static String language(String type) throws IOException {
        switch (type) {
            case "algorithm-java": return "java";
            case "algorithm-c": return "c";
            case "algorithm-cpp": return "cpp";
            default: throw new IOException("Unsupported Algorithm language.");
        }
    }

    public static String summary(String type) throws IOException {
        String language = language(type);
        return "Algorithm · " + ("java".equals(language) ? "Java · Gradle" : "c".equals(language) ? "C · CMake" : "C++ · CMake") + " · Hot 100";
    }

    public static File create(IdeWorkspace workspace, String name, String type, IdeLinuxTemplate.Assets assets) throws Exception {
        String language = language(type);
        String profile = "java".equals(language) ? "java-console" : "c".equals(language) ? "c-console" : "cpp-console";
        return IdeLinuxTemplate.create(workspace, name, profile, assets, stage -> {
            copy(workspace, stage, assets, "common");
            copy(workspace, stage, assets, language);
            workspace.write(new File(stage, MARKER), "{\"version\":2,\"language\":\"" + language + "\"}\n");
            workspace.write(new File(stage, ".gitignore"), "build/\n.gradle/\n.practice/\n");
            IdePractice.installDocuments(workspace, stage);
        });
    }

    private static void copy(IdeWorkspace workspace, File stage, IdeLinuxTemplate.Assets assets, String recipe) throws Exception {
        String prefix = "ide/algorithm/" + recipe + "/";
        JSONArray files;
        try (InputStream input = assets.open(prefix + "files.json"); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            for (int count; (count = input.read(buffer)) != -1;) {
                if (bytes.size() + count > 65536) throw new IOException("Algorithm recipe is too large.");
                bytes.write(buffer, 0, count);
            }
            files = new JSONArray(bytes.toString("UTF-8"));
        }
        for (int i = 0; i < files.length(); i++) {
            String path = files.getString(i);
            File target = workspace.checked(new File(stage, path));
            if (!target.toPath().startsWith(stage.getCanonicalFile().toPath())) throw new IOException("Invalid Algorithm recipe path.");
            if (!target.getParentFile().isDirectory() && !target.getParentFile().mkdirs()) throw new IOException("Cannot create Algorithm directory.");
            try (InputStream input = assets.open(prefix + path)) {
                Files.copy(input, target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }
}
