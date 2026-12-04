package com.termux.ui.ide;

import java.io.IOException;
import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class IdeGradleTargetsTest {
    private JSONObject module(String path, boolean application) throws Exception {
        JSONArray variants = new JSONArray();
        for (String variant : Arrays.asList("demoDebug", "demoRelease")) variants.put(new JSONObject().put("name", variant)
            .put("mainArtifact", new JSONObject().put("assembleTaskName", "assemble" + Character.toUpperCase(variant.charAt(0)) + variant.substring(1))
                .put("applicationId", "test.demo")));
        return new JSONObject().put("metadata", new JSONObject().put("projectPath", path).put("androidType", application ? 0 : 1)).put("type", "Android")
            .put("variant", "demoDebug").put("variants", variants)
            .put("tasks", new JSONArray().put(new JSONObject().put("path", path + ":testDemoDebugUnitTest").put("description", "Run tests")));
    }
    private JSONObject model() throws Exception {
        return new JSONObject().put("syncedAt", 123).put("modules", new JSONArray().put(module(":app", true)).put(module(":library", false)));
    }
    @Test public void usesRealFlavorTaskMetadataAndSeparatesLibrariesFromApks() throws Exception {
        IdeGradleTargets targets = new IdeGradleTargets(model());
        assertEquals(2, targets.tasks.size()); assertEquals(4, targets.variants.size());
        targets.requireTask(":app:assembleDemoDebug", true);
        targets.requireTask(":library:testDemoDebugUnitTest", false);
        for (String path : Arrays.asList(":app:assembleDebug", ":library:assembleDemoDebug", ":app:assembleDemoRelease")) {
            try { targets.requireTask(path, true); fail(path); } catch (IOException expected) { }
        }
        assertEquals("demoDebug", targets.selections().getString(":library"));
        JSONObject changed = targets.selections().put(":app", "demoRelease");
        targets.requireSelections(changed);
        assertEquals("demoDebug", targets.selections().getString(":app"));
        for (JSONObject invalid : Arrays.asList(new JSONObject().put(":app", "freeRelease"), new JSONObject().put(":other", "demoDebug"))) {
            try { targets.requireSelections(invalid); fail(); } catch (IOException expected) { }
        }
    }
    @Test public void rootModuleTaskIsFullyQualifiedAndAlreadyQualifiedTaskIsRetained() throws Exception {
        JSONObject root = module(":", true).put("tasks", new JSONArray());
        root.getJSONObject("metadata").put("androidType", "APPLICATION");
        root.getJSONArray("variants").getJSONObject(1).getJSONObject("mainArtifact").put("assembleTaskName", ":assembleDemoRelease");
        IdeGradleTargets targets = new IdeGradleTargets(new JSONObject().put("syncedAt", 1).put("modules", new JSONArray().put(root)));
        assertEquals(":assembleDemoDebug", targets.variants.get(0).task);
        assertEquals(":assembleDemoRelease", targets.variants.get(1).task);
    }
    @Test public void malformedTaskPathsCannotBecomeCommandOptions() throws Exception {
        for (String bad : Arrays.asList("--init-script=evil", "", ":", ":a::b", ":a:", ":a\nb")) {
            try { IdeGradleTargets.validateTask(bad); fail(bad); } catch (IOException expected) { }
        }
    }
}
