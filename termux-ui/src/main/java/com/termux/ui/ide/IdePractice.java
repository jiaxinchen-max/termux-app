package com.termux.ui.ide;

import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Locale;
import org.json.*;

/** Connects project-owned Algorithm documents and language-specific sources to the console runner. */
@androidx.annotation.RequiresApi(26)
public final class IdePractice {
    private static final String CATALOG = "practice/problems.json";
    static final int CATALOG_MAX_BYTES = 4 * 1024 * 1024;
    private static final String ACTIVE = ".practice/active";
    private IdePractice() { }

    public static boolean isAlgorithm(File project) {
        return project != null && new File(project, IdeAlgorithmTemplate.MARKER).isFile();
    }

    static String language(File project) throws Exception {
        JSONObject marker = new JSONObject(IdeLinuxProject.read(new File(project, IdeAlgorithmTemplate.MARKER), 4096));
        if (marker.getInt("version") != 1 && marker.getInt("version") != 2) throw new IOException("Unsupported Algorithm project version.");
        return IdeAlgorithmTemplate.language("algorithm-" + marker.getString("language"));
    }

    public static boolean isProblem(File project, File document) {
        try { return problem(project, document) != null; }
        catch (Exception invalid) { return false; }
    }

    private static JSONObject problem(File project, File document) throws Exception {
        if (!isAlgorithm(project) || document == null || !document.isFile() || !new File(project, CATALOG).isFile()) return null;
        File checked = IdeLinuxProject.inside(project, document);
        if (!checked.getParentFile().equals(new File(project, "problems").getCanonicalFile())) return null;
        JSONArray problems = new JSONArray(IdeLinuxProject.read(new File(project, CATALOG), CATALOG_MAX_BYTES));
        for (int i = 0; i < problems.length(); i++) {
            JSONObject value = problems.getJSONObject(i);
            if (checked.getName().equals(documentName(value))) return value;
        }
        return null;
    }

    private static String key(int id) throws IOException {
        if (id < 1 || id > 9999) throw new IOException("Invalid practice problem.");
        return String.format(Locale.ROOT, "p%04d", id);
    }

    private static String documentName(JSONObject problem) throws Exception {
        String slug = problem.getString("slug");
        if (!slug.matches("[a-z0-9-]+")) throw new IOException("Invalid practice document.");
        return key(problem.getInt("id")).substring(1) + "-" + slug + ".md";
    }

    static File document(File project, JSONObject problem) throws Exception {
        return IdeLinuxProject.inside(project, new File(project, "problems/" + documentName(problem)));
    }

    public static File start(IdeWorkspace workspace, File project, File document) throws Exception {
        JSONObject problem = problem(project, workspace.checked(document));
        if (problem == null) throw new IOException("Select a practice problem document.");
        String id = key(problem.getInt("id"));
        String language = language(project);
        File source = IdeLinuxProject.inside(project, new File(project, sourcePath(id, language)));
        if (!source.exists()) {
            if (!source.getParentFile().isDirectory() && !source.getParentFile().mkdirs())
                throw new IOException("Cannot create challenge directory.");
            // CREATE_NEW also protects an existing solution if two requests race.
            try { Files.write(source.toPath(), problem.getJSONObject("source").getString(language).getBytes(StandardCharsets.UTF_8),
                java.nio.file.StandardOpenOption.CREATE_NEW); }
            catch (java.nio.file.FileAlreadyExistsException existing) { }
        }
        if (!source.isFile()) throw new IOException("Challenge source is not a file.");
        installHarness(project, problem, language);
        select(project, id);
        return source;
    }

    public static void selectSource(File project, File source) throws Exception {
        if (source == null || !isAlgorithm(project)) return;
        File checked = IdeLinuxProject.inside(project, source);
        String language = language(project);
        String id = "java".equals(language) ? checked.getParentFile().getName() : checked.getName().replaceFirst("\\.(c|cpp)$", "");
        if (id.matches("p[0-9]{4}") && checked.equals(new File(project, sourcePath(id, language)).getCanonicalFile()))
            select(project, id);
    }

    private static void installHarness(File project, JSONObject problem, String language) throws Exception {
        if ("java".equals(language) || !problem.has("harness")) return;
        String content = problem.getJSONObject("harness").getString(language);
        File target = IdeLinuxProject.inside(project, new File(project, ".practice/generated/" + key(problem.getInt("id")) + "." + language));
        if (target.isFile() && content.equals(IdeLinuxProject.read(target, 65536))) return;
        if (!target.getParentFile().isDirectory() && !target.getParentFile().mkdirs()) throw new IOException("Cannot create challenge adapter.");
        AtomicFile file = new AtomicFile(target);
        FileOutputStream output = null;
        try {
            output = file.startWrite();
            output.write(content.getBytes(StandardCharsets.UTF_8));
            file.finishWrite(output);
        } catch (IOException error) {
            if (output != null) file.failWrite(output);
            throw error;
        }
    }

    private static String sourcePath(String id, String language) {
        return "java".equals(language) ? "src/main/java/challenges/" + id + "/Solution.java"
            : "solutions/" + id + ("c".equals(language) ? ".c" : ".cpp");
    }

    private static void select(File project, String id) throws IOException {
        File target = IdeLinuxProject.inside(project, new File(project, ACTIVE));
        if (!target.getParentFile().isDirectory() && !target.getParentFile().mkdirs())
            throw new IOException("Cannot select challenge.");
        AtomicFile file = new AtomicFile(target);
        FileOutputStream output = null;
        try {
            output = file.startWrite();
            output.write((id + "\n").getBytes(StandardCharsets.UTF_8));
            file.finishWrite(output);
        } catch (IOException error) {
            if (output != null) file.failWrite(output);
            throw error;
        }
    }

    public static String active(File project) throws IOException {
        if (!isAlgorithm(project) || !new File(project, CATALOG).isFile()) return null;
        File file = IdeLinuxProject.inside(project, new File(project, ACTIVE));
        if (!file.isFile()) return null;
        String id = IdeLinuxProject.read(file, 32).trim();
        if (!id.matches("p[0-9]{4}")) throw new IOException("Invalid active challenge.");
        return id;
    }

    static void installDocuments(IdeWorkspace workspace, File stage) throws Exception {
        JSONArray problems = new JSONArray(IdeLinuxProject.read(new File(stage, CATALOG), CATALOG_MAX_BYTES));
        if (problems.length() != 100) throw new IOException("Incomplete Hot 100 practice template.");
        String language = language(stage);
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        for (int i = 0; i < problems.length(); i++) {
            JSONObject problem = problems.getJSONObject(i);
            if (!ids.add(problem.getInt("id"))) throw new IOException("Duplicate practice problem.");
            workspace.write(new File(stage, "problems/" + documentName(problem)), problem.getString("document"));
            problem.put("source", new JSONObject().put(language, problem.getJSONObject("source").getString(language)));
            if ("java".equals(language)) problem.remove("harness");
            else problem.put("harness", new JSONObject().put(language, problem.getJSONObject("harness").getString(language)));
        }
        workspace.write(new File(stage, CATALOG), problems.toString(2) + "\n");
    }
}
