package com.termux.ui.ide;

import java.io.IOException;
import java.util.*;
import org.json.*;

/** Task and variant choices from the original tooling model, never inferred from task names. */
public final class IdeGradleTargets {
    public final long syncedAt;
    public final List<Task> tasks = new ArrayList<>();
    public final List<Variant> variants = new ArrayList<>();
    public static final class Task {
        public final String path, description;
        Task(String path, String description) { this.path = path; this.description = description; }
        @Override public String toString() { return path; }
    }
    public static final class Variant {
        public final String module, name, task, applicationId;
        public final boolean selected, apk;
        Variant(String module, String name, String task, boolean selected, boolean apk, String applicationId) {
            this.module = module; this.name = name; this.task = task; this.selected = selected; this.apk = apk;
            this.applicationId = applicationId;
        }
        @Override public String toString() { return module + " · " + name + (selected ? " ✓" : ""); }
    }
    public IdeGradleTargets(JSONObject model) throws Exception {
        syncedAt = model.getLong("syncedAt");
        JSONArray modules = model.getJSONArray("modules");
        Map<String, Task> unique = new TreeMap<>();
        for (int i = 0; i < modules.length(); i++) {
            JSONObject module = modules.getJSONObject(i);
            JSONObject metadata = module.getJSONObject("metadata");
            String path = metadata.getString("projectPath");
            JSONArray source = module.getJSONArray("tasks");
            for (int j = 0; j < source.length(); j++) {
                JSONObject task = source.getJSONObject(j);
                String target = task.getString("path");
                validateTask(target);
                unique.put(target, new Task(target, task.optString("description", "")));
            }
            if (!"Android".equals(module.optString("type"))) continue;
            JSONArray choices = module.getJSONArray("variants");
            Set<String> names = new HashSet<>();
            for (int j = 0; j < choices.length(); j++) {
                JSONObject variant = choices.getJSONObject(j);
                String name = variant.getString("name");
                if (name.isEmpty() || !names.add(name)) throw new IOException("Invalid Gradle variant metadata");
                String task = variant.getJSONObject("mainArtifact").getString("assembleTaskName");
                if (!task.startsWith(":")) task = (path.equals(":") ? ":" : path + ":") + task;
                validateTask(task);
                Object id = variant.getJSONObject("mainArtifact").opt("applicationId");
                variants.add(new Variant(path, name, task, name.equals(module.getString("variant")),
                    Integer.valueOf(0).equals(metadata.opt("androidType")) || "APPLICATION".equals(metadata.opt("androidType")),
                    id instanceof String ? (String)id : ""));
            }
        }
        tasks.addAll(unique.values());
        variants.sort(Comparator.comparing((Variant v) -> v.module).thenComparing(v -> v.name));
    }
    public static void validateTask(String task) throws IOException {
        if (task == null || task.length() < 2 || task.length() > 1024 || !task.startsWith(":")
                || task.endsWith(":") || task.contains("::")) throw new IOException("Invalid Gradle task path");
        for (int i = 0; i < task.length(); i++)
            if (Character.isISOControl(task.charAt(i))) throw new IOException("Invalid Gradle task path");
    }
    public void requireTask(String path, boolean apk) throws IOException {
        if (apk) {
            for (Variant variant : variants) if (variant.selected && variant.apk && variant.task.equals(path)) return;
        } else for (Task task : tasks) if (task.path.equals(path)) return;
        throw new IOException("Gradle target changed. Select it again after synchronization.");
    }
    public JSONObject selections() throws JSONException {
        JSONObject result = new JSONObject();
        for (Variant variant : variants) if (variant.selected) result.put(variant.module, variant.name);
        return result;
    }
    public void requireSelections(JSONObject selections) throws Exception {
        Iterator<String> modules = selections.keys();
        while (modules.hasNext()) {
            String module = modules.next(), name = selections.getString(module);
            boolean found = false;
            for (Variant variant : variants) if (variant.module.equals(module) && variant.name.equals(name)) found = true;
            if (!found) throw new IOException("Gradle variant changed. Select it again after synchronization.");
        }
    }
}
