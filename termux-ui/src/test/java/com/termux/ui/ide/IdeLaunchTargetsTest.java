package com.termux.ui.ide;

import java.util.*;
import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class IdeLaunchTargetsTest {
    private JSONObject model() throws Exception {
        JSONArray modules = new JSONArray();
        for (String path : Arrays.asList(":app", ":other", ":library")) {
            JSONArray variants = new JSONArray();
            for (String name : Arrays.asList("freeDebug", "paidRelease")) variants.put(new JSONObject().put("name", name)
                .put("mainArtifact", new JSONObject().put("assembleTaskName", ":" + name)
                    .put("applicationId", name.equals("freeDebug") ? "actual.flavor.debug" : "actual.flavor.release")));
            modules.put(new JSONObject().put("type", "Android").put("metadata", new JSONObject()
                .put("projectPath", path).put("androidType", path.equals(":library") ? 1 : 0))
                .put("tasks", new JSONArray()).put("variant", "freeDebug").put("variants", variants));
        }
        return new JSONObject().put("syncedAt", 123).put("modules", modules);
    }
    @Test public void selectedApplicationIdsComeFromActualVariantMetadataAndExcludeLibraries() throws Exception {
        JSONObject model = model(); model.getJSONArray("modules").getJSONObject(1).put("variant", "paidRelease");
        IdeLaunchTargets targets = new IdeLaunchTargets(model);
        assertEquals(2, targets.applications.size());
        assertEquals(":app", targets.applications.get(0).module);
        assertEquals("actual.flavor.debug", targets.applications.get(0).applicationId);
        assertEquals("actual.flavor.release", targets.applications.get(1).applicationId);
        targets.require(targets.applications.get(0), 123);
    }
    @Test public void confirmationRejectsResyncVariantAndApplicationIdChanges() throws Exception {
        IdeLaunchTargets original = new IdeLaunchTargets(model());
        for (int change = 0; change < 3; change++) {
            JSONObject next = model();
            if (change == 0) next.put("syncedAt", 124);
            if (change == 1) next.getJSONArray("modules").getJSONObject(0).put("variant", "paidRelease");
            if (change == 2) next.getJSONArray("modules").getJSONObject(0).getJSONArray("variants")
                .getJSONObject(0).getJSONObject("mainArtifact").put("applicationId", "changed.app");
            try { new IdeLaunchTargets(next).require(original.applications.get(0), 123); fail(); }
            catch (IdeProjectModelStore.StaleModelException expected) { }
        }
    }
    @Test public void missingOrInvalidSelectedIdsFailWithoutGuessingNamespace() throws Exception {
        for (Object id : Arrays.asList(JSONObject.NULL, "", "bad/name", 42, "bad app")) {
            JSONObject model = model(); model.getJSONArray("modules").getJSONObject(0).getJSONArray("variants")
                .getJSONObject(0).getJSONObject("mainArtifact").put("applicationId", id);
            try { new IdeLaunchTargets(model); fail(String.valueOf(id)); }
            catch (IdeLaunchTargets.MissingApplicationIdException expected) { }
        }
    }
    @Test public void identifiersAreBoundedAndCannotContainIntentOrShellSyntax() {
        for (String id : Arrays.asList("actual.app", "Org.example_app.debug", "a._private")) assertTrue(id, IdeLaunchTargets.validApplicationId(id));
        for (String id : Arrays.asList("", "android", ".app", "app.", "a..b", "a.2b", "a.b\n", "a/b", "a.b;am start", "a." + String.join("", Collections.nCopies(254, "a"))))
            assertFalse(id, IdeLaunchTargets.validApplicationId(id));
        assertFalse(IdeLaunchTargets.validApplicationId(null));
    }
}
