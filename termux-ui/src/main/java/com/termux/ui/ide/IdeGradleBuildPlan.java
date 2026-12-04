package com.termux.ui.ide;

import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Resolves build actions exclusively against a synchronized model. */
public final class IdeGradleBuildPlan {
    public enum Action { CLEAN, MAKE, BUILD, REBUILD }
    public interface Runner { int run(List<String> tasks) throws Exception; }
    public static final class Plan {
        public final Action action;
        /** Null denotes all supported modules in the project, including the root when applicable. */
        public final String module;
        public final List<List<String>> phases;
        private Plan(Action action, String module, List<String> clean, List<String> build) {
            this.action = action; this.module = module;
            List<List<String>> result = new ArrayList<>();
            if (!clean.isEmpty()) result.add(Collections.unmodifiableList(new ArrayList<>(clean)));
            if (!build.isEmpty()) result.add(Collections.unmodifiableList(new ArrayList<>(build)));
            phases = Collections.unmodifiableList(result);
        }
        public String summary() {
            List<String> descriptions = new ArrayList<>();
            for (List<String> phase : phases) descriptions.add(String.join(" ", phase));
            return String.join(" → ", descriptions);
        }
        public int execute(Runner runner, BooleanSupplier cancelled) throws Exception {
            for (List<String> phase : phases) {
                if (cancelled.getAsBoolean()) throw new InterruptedException();
                int code = runner.run(phase);
                if (code != 0) return code;
            }
            return 0;
        }
    }

    public final long syncedAt;
    public final List<String> modules;
    private final Set<String> tasks = new HashSet<>(), android = new HashSet<>();
    private final Map<String, String> assemble = new HashMap<>();

    public IdeGradleBuildPlan(JSONObject model) throws Exception {
        IdeGradleTargets targets = new IdeGradleTargets(model);
        syncedAt = targets.syncedAt;
        SortedSet<String> paths = new TreeSet<>();
        JSONArray source = model.getJSONArray("modules");
        for (int i = 0; i < source.length(); i++) {
            JSONObject item = source.getJSONObject(i);
            String path = item.getJSONObject("metadata").getString("projectPath");
            IdeGradleTargets.validateTask(task(path, "clean"));
            if (!path.startsWith(":") || !path.equals(":") && path.endsWith(":"))
                throw new IOException("Invalid Gradle module path");
            if (!paths.add(path)) throw new IOException("Duplicate Gradle module");
            if ("Android".equals(item.optString("type"))) android.add(path);
        }
        modules = Collections.unmodifiableList(new ArrayList<>(paths));
        for (IdeGradleTargets.Task item : targets.tasks) tasks.add(item.path);
        for (IdeGradleTargets.Variant variant : targets.variants) if (variant.selected) {
            String owner = variant.task.substring(0, variant.task.lastIndexOf(':'));
            if (owner.isEmpty()) owner = ":";
            if (!owner.equals(variant.module) || assemble.put(variant.module, variant.task) != null)
                throw new IOException("Invalid selected Gradle variant");
        }
    }
    private static String task(String module, String name) { return (":".equals(module) ? ":" : module + ":") + name; }

    public Plan require(String action, String module, long selectedAt) throws IOException {
        if (selectedAt != syncedAt) throw new IOException("Gradle model changed. Select the target again.");
        final Action selected;
        try { selected = Action.valueOf(action); }
        catch (IllegalArgumentException | NullPointerException invalid) { throw new IOException("Unsupported build action", invalid); }
        return plan(selected, module);
    }

    public Plan plan(Action action, String module) throws IOException {
        if (action == null || module != null && !modules.contains(module))
            throw new IOException("Gradle target changed. Select it again after synchronization.");
        List<String> clean = new ArrayList<>(), build = new ArrayList<>();
        for (String path : module == null ? modules : Collections.singletonList(module)) {
            String target;
            if (action == Action.MAKE && android.contains(path)) target = assemble.get(path);
            else {
                target = task(path, action == Action.CLEAN ? "clean" : action == Action.MAKE ? "assemble" : "build");
                if (!tasks.contains(target)) target = null;
            }
            if (target == null) continue;
            if (action == Action.CLEAN) clean.add(target);
            else {
                build.add(target);
                if (action == Action.REBUILD) {
                    String cleanup = task(path, "clean");
                    if (!tasks.contains(cleanup)) throw new IOException("Rebuild requires Clean for every build target.");
                    clean.add(cleanup);
                }
            }
        }
        if (clean.isEmpty() && build.isEmpty()) throw new IOException("No supported Gradle targets. Synchronize the project first.");
        return new Plan(action, module, clean, build);
    }
}
