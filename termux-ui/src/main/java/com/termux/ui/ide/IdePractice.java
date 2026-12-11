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
        return start(workspace, project, document, null);
    }

    public static File start(IdeWorkspace workspace, File project, File document, IdeLinuxTemplate.Assets assets) throws Exception {
        JSONObject problem = problem(project, workspace.checked(document));
        if (problem == null) throw new IOException("Select a practice problem document.");
        String id = key(problem.getInt("id"));
        String language = language(project);
        File source = IdeLinuxProject.inside(project, new File(project, sourcePath(id, language)));
        if (!source.exists()) {
            if (!source.getParentFile().isDirectory() && !source.getParentFile().mkdirs())
                throw new IOException("Cannot create challenge directory.");
            // CREATE_NEW also protects an existing solution if two requests race.
            try { Files.write(source.toPath(), initialSource(problem, document, language, assets).getBytes(StandardCharsets.UTF_8),
                java.nio.file.StandardOpenOption.CREATE_NEW); }
            catch (java.nio.file.FileAlreadyExistsException existing) { }
        }
        if (!source.isFile()) throw new IOException("Challenge source is not a file.");
        installHarness(project, problem, language);
        select(project, id);
        return source;
    }

    private static String initialSource(JSONObject problem, File document, String language, IdeLinuxTemplate.Assets assets) throws Exception {
        String task = problem.optString("task").trim();
        if (task.isEmpty()) task = IdeLinuxProject.read(document, CATALOG_MAX_BYTES).trim();
        StringBuilder description = new StringBuilder().append(problem.getInt("id")).append(". ")
            .append(problem.optString("title", document.getName())).append("\n\n").append(task)
            .append("\n\n只需实现题目接口，处理单个案例；无需编写 main 或处理输入输出。\n");
        JSONArray cases = problem.optJSONArray("cases");
        JSONArray bundled = exampleCases(problem, assets);
        if (cases != null) for (int i = 0; i < Math.min(2, cases.length()); i++) {
            JSONObject example = cases.getJSONObject(i);
            description.append("\n示例 ").append(i + 1).append("\n输入：").append(exampleInput(problem, example))
                .append("\n预期输出：").append(exampleValue(example.get("output"))).append('\n');
            String explanation = example.optString("explanation");
            if (explanation.isEmpty() && bundled != null) for (int j = 0; j < Math.min(2, bundled.length()); j++) {
                JSONObject candidate = bundled.getJSONObject(j);
                if (exampleValue(example.get("input")).equals(exampleValue(candidate.get("input")))
                        && exampleValue(example.get("output")).equals(exampleValue(candidate.get("output")))) {
                    explanation = candidate.optString("explanation"); break;
                }
            }
            if (!explanation.isEmpty()) description.append("解释：").append(explanation).append('\n');
        }
        description.append("\n题目文档：problems/").append(document.getName())
            .append("\n原题：https://leetcode.cn/problems/").append(problem.getString("slug")).append("/\n");
        String comment = description.toString().replace("\r\n", "\n").replace('\r', '\n').replace("*/", "* /");
        // Java translates Unicode escapes even inside comments, before tokenization.
        if ("java".equals(language)) comment = comment.replace("\\", "\\\\");
        return "/*\n * " + comment.replace("\n", "\n * ") + "\n */\n\n"
            + problem.getJSONObject("source").getString(language);
    }

    private static String exampleInput(JSONObject problem, JSONObject example) throws Exception {
        JSONArray arguments = example.getJSONArray("input");
        String[] parameters = problem.optString("params").split(",");
        if (parameters.length != arguments.length()) return arguments.toString();
        StringBuilder input = new StringBuilder();
        for (int i = 0; i < parameters.length; i++) {
            String parameter = parameters[i].trim();
            String name = parameter.substring(parameter.lastIndexOf(' ') + 1);
            if (!name.matches("[a-zA-Z_$][a-zA-Z0-9_$]*")) return arguments.toString();
            if (i > 0) input.append(", ");
            input.append(name).append(" = ").append(exampleValue(arguments.get(i)));
        }
        return input.toString();
    }

    private static String exampleValue(Object value) {
        String json = new JSONArray().put(value).toString();
        return json.substring(1, json.length() - 1);
    }

    private static JSONArray exampleCases(JSONObject problem, IdeLinuxTemplate.Assets assets) throws Exception {
        JSONArray cases = problem.optJSONArray("cases");
        if (assets == null || cases == null || cases.length() == 0) return null;
        boolean complete = true;
        for (int i = 0; i < Math.min(2, cases.length()); i++)
            complete &= !cases.getJSONObject(i).optString("explanation").isEmpty();
        if (complete) return null;
        // Enrich old projects without changing their catalog, fixtures or existing solutions.
        try (InputStream input = assets.open("ide/algorithm/common/" + CATALOG);
                ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            for (int count; (count = input.read(buffer)) != -1;) {
                if (bytes.size() + count > CATALOG_MAX_BYTES) throw new IOException("Practice catalog is too large.");
                bytes.write(buffer, 0, count);
            }
            JSONArray catalog = new JSONArray(bytes.toString("UTF-8"));
            for (int i = 0; i < catalog.length(); i++) {
                JSONObject candidate = catalog.getJSONObject(i);
                if (candidate.getInt("id") == problem.getInt("id")
                        && candidate.getString("slug").equals(problem.getString("slug"))
                        && candidate.optString("task").equals(problem.optString("task")))
                    return candidate.optJSONArray("cases");
            }
        }
        return null;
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
