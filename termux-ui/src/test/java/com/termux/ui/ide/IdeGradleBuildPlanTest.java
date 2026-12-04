package com.termux.ui.ide;

import org.json.*;
import org.junit.Test;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import static com.termux.ui.ide.IdeGradleBuildPlan.Action.*;
import static org.junit.Assert.*;

public class IdeGradleBuildPlanTest {
    static JSONObject module(String path, boolean android, String... names) throws Exception {
        JSONArray tasks = new JSONArray();
        for (String name : names) tasks.put(new JSONObject().put("path", (path.equals(":") ? ":" : path + ":") + name));
        JSONObject module = new JSONObject().put("metadata", new JSONObject().put("projectPath", path).put("androidType", 0))
            .put("type", android ? "Android" : "Java").put("tasks", tasks);
        if (android) module.put("variant", "paidRelease").put("variants", new JSONArray()
            .put(new JSONObject().put("name", "paidRelease").put("mainArtifact", new JSONObject().put("assembleTaskName", "assemblePaidRelease")))
            .put(new JSONObject().put("name", "freeDebug").put("mainArtifact", new JSONObject().put("assembleTaskName", "assembleFreeDebug"))));
        return module;
    }
    static JSONObject model(JSONObject... modules) throws Exception {
        return new JSONObject().put("syncedAt", 123).put("modules", new JSONArray(Arrays.asList(modules)));
    }
    private IdeGradleBuildPlan targets() throws Exception {
        return new IdeGradleBuildPlan(model(module(":", false), module(":lib:nested", false, "clean", "assemble", "build"),
            module(":app", true, "clean", "assemble", "build")));
    }
    @Test public void allProjectActionsUseStableSupportedTargetsAndSelectedAndroidVariant() throws Exception {
        IdeGradleBuildPlan targets = targets();
        assertEquals(Arrays.asList(":", ":app", ":lib:nested"), targets.modules);
        assertEquals(Arrays.asList(":app:clean", ":lib:nested:clean"), targets.plan(CLEAN, null).phases.get(0));
        assertEquals(Arrays.asList(":app:assemblePaidRelease", ":lib:nested:assemble"), targets.plan(MAKE, null).phases.get(0));
        assertEquals(Arrays.asList(":app:build", ":lib:nested:build"), targets.plan(BUILD, null).phases.get(0));
        assertEquals(Arrays.asList(Arrays.asList(":app:clean", ":lib:nested:clean"), Arrays.asList(":app:build", ":lib:nested:build")),
            targets.plan(REBUILD, null).phases);
    }
    @Test public void moduleActionsDoNotIncludeOtherModulesOrGuessDebugVariants() throws Exception {
        IdeGradleBuildPlan targets = targets();
        for (IdeGradleBuildPlan.Action action : IdeGradleBuildPlan.Action.values()) {
            IdeGradleBuildPlan.Plan plan = targets.plan(action, ":app");
            for (List<String> phase : plan.phases) for (String task : phase) assertTrue(task, task.startsWith(":app:"));
        }
        assertEquals(Collections.singletonList(":app:assemblePaidRelease"), targets.plan(MAKE, ":app").phases.get(0));
        assertEquals(Collections.singletonList(":lib:nested:assemble"), targets.plan(MAKE, ":lib:nested").phases.get(0));
    }
    @Test public void rootAndroidModuleAndLibraryAssembleAreSupported() throws Exception {
        JSONObject root = module(":", true, "clean", "build");
        root.getJSONObject("metadata").put("androidType", 1);
        IdeGradleBuildPlan plan = new IdeGradleBuildPlan(model(root));
        assertEquals(Collections.singletonList(":assemblePaidRelease"), plan.plan(MAKE, ":").phases.get(0));
        assertEquals(Arrays.asList(Collections.singletonList(":clean"), Collections.singletonList(":build")), plan.plan(REBUILD, ":").phases);
    }
    @Test public void unsupportedOrStaleRequestsFailBeforeExecution() throws Exception {
        IdeGradleBuildPlan targets = targets();
        for (String module : Arrays.asList(":", ":unknown", "--init-script=evil")) {
            try { targets.plan(BUILD, module); fail(module); } catch (IOException expected) { }
        }
        for (String action : Arrays.asList(null, "clean", "--offline")) {
            try { targets.require(action, ":app", 123); fail(); } catch (IOException expected) { }
        }
        try { targets.require("REBUILD", ":app", 122); fail(); } catch (IOException expected) { }
        assertNotNull(targets.require("REBUILD", ":app", 123));
    }
    @Test public void rebuildRejectsMissingCleanBeforeAnyPartialCleanup() throws Exception {
        IdeGradleBuildPlan targets = new IdeGradleBuildPlan(model(module(":one", false, "clean", "build"), module(":two", false, "build")));
        assertNotNull(targets.plan(BUILD, null));
        try { targets.plan(REBUILD, null); fail(); } catch (IOException expected) { }
        try { targets.plan(REBUILD, ":two"); fail(); } catch (IOException expected) { }
    }
    @Test public void invalidModuleOrCrossModuleVariantCannotEscapeScope() throws Exception {
        for (String path : Arrays.asList("", "bad", ":trailing:", ":a::b", ":bad\nmodule")) {
            try { new IdeGradleBuildPlan(model(module(path, false))); fail(path); } catch (IOException expected) { }
        }
        JSONObject invalid = module(":app", true);
        invalid.getJSONArray("variants").getJSONObject(0).getJSONObject("mainArtifact").put("assembleTaskName", ":other:assemblePaidRelease");
        try { new IdeGradleBuildPlan(model(invalid)); fail(); } catch (IOException expected) { }
    }
    @Test public void rebuildRunsAllCleanupBeforeBuildAndStopsOnFailure() throws Exception {
        IdeGradleBuildPlan.Plan plan = targets().plan(REBUILD, null);
        List<List<String>> calls = new ArrayList<>();
        assertEquals(0, plan.execute(phase -> { calls.add(phase); return 0; }, () -> false));
        assertEquals(plan.phases, calls);
        calls.clear();
        assertEquals(23, plan.execute(phase -> { calls.add(phase); return 23; }, () -> false));
        assertEquals(Collections.singletonList(plan.phases.get(0)), calls);
    }
    @Test public void cancellationBeforeOrBetweenPhasesPreventsFurtherProcesses() throws Exception {
        IdeGradleBuildPlan.Plan plan = targets().plan(REBUILD, null);
        AtomicBoolean cancelled = new AtomicBoolean(true);
        List<List<String>> calls = new ArrayList<>();
        try { plan.execute(phase -> { calls.add(phase); return 0; }, cancelled::get); fail(); }
        catch (InterruptedException expected) { assertTrue(calls.isEmpty()); }
        cancelled.set(false);
        try { plan.execute(phase -> { calls.add(phase); cancelled.set(true); return 0; }, cancelled::get); fail(); }
        catch (InterruptedException expected) { assertEquals(1, calls.size()); }
    }
}
