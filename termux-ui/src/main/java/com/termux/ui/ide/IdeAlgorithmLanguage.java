package com.termux.ui.ide;

import java.io.File;
import org.json.JSONArray;
import org.json.JSONObject;

/** Language inputs for the fixed Algorithm recipes, independent of Gradle synchronization. */
final class IdeAlgorithmLanguage {
    private IdeAlgorithmLanguage() { }

    static JSONObject javaModule(File project, File source) throws Exception {
        if (!IdePractice.isAlgorithm(project) || !"java".equals(IdePractice.language(project))) return null;
        File root = IdeLinuxProject.inside(project, new File(project, "src/main/java"));
        File active = IdeLinuxProject.inside(project, source);
        if (!active.getName().endsWith(".java") || !active.toPath().startsWith(root.toPath())) return null;
        File owner = active.getParentFile();
        File challenges = new File(root, "challenges").getCanonicalFile();
        boolean solution = owner.getName().matches("p[0-9]{4}") && challenges.equals(owner.getParentFile());
        JSONArray sources = new JSONArray().put((solution ? owner : root).getPath());
        if (solution) sources.put(IdeLinuxProject.inside(project, new File(root, "practice")).getPath());
        JSONArray classpaths = new JSONArray();
        File gson = IdeLinuxProject.inside(project, new File(project, "build/install/termux-app/lib/gson-2.11.0.jar"));
        if (gson.isFile()) classpaths.put(gson.getPath());
        return new JSONObject().put("path", ":").put("type", "Java").put("variant", "")
            .put("projectDir", project.getCanonicalPath()).put("sourceVersion", "17")
            .put("sources", sources).put("classpaths", classpaths)
            .put("bootClasspaths", new JSONArray()).put("resources", new JSONArray())
            .put("dependencies", new JSONArray()).put("sourceAttachments", new JSONArray());
    }

    static JSONArray nativeFallbackFlags(File project, File source) throws Exception {
        if (!IdePractice.isAlgorithm(project)) return null;
        String language = IdePractice.language(project);
        if ("java".equals(language)) return null;
        File active = IdeLinuxProject.inside(project, source);
        File practice = IdeLinuxProject.inside(project, new File(project, "practice"));
        if (!IdeClangdNavigation.supports(active)) return null;
        return new JSONArray().put("-x").put("c".equals(language) ? "c" : "c++")
            .put("c".equals(language) ? "-std=c11" : "-std=c++17")
            .put("-I" + practice.getPath());
    }
}
