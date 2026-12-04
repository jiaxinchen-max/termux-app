package com.termux.ui.ide;

import android.content.Context;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeXmlProjectCacheDeviceTest {
    @Test(timeout = 180000)
    public void xmlCandidatesReuseUnchangedAaptFilesAndReflectDraftChanges() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File project = new File(app.getFilesDir(), "home/projects/RainbowVulkanSnake").getCanonicalFile();
        File root = new File(project, "app/src/main/res").getCanonicalFile();
        File layout = new File(root, "layout/ide_xml_cache_probe.xml");
        File stable = new File(root, "values/ide_xml_cache_stable.xml");
        File edited = new File(root, "values/ide_xml_cache_changed.xml");
        assertFalse(layout.exists());
        assertFalse(stable.exists());
        assertFalse(edited.exists());
        boolean createdRoot = !root.exists();
        if (createdRoot) Files.createDirectory(root.toPath());
        IdeProjectModelStore models = new IdeProjectModelStore(app.getFilesDir());
        String tools = new IdeToolchain(app).identity();
        IdeJobStore jobs = new IdeJobStore(app);
        try (IdeNativeLanguageClient.LanguageSession session = new IdeNativeLanguageClient.LanguageSession()) {
            long syncedAt = models.readForLanguage(project, tools).getLong("syncedAt");
            Properties before = jobs.read();
            assertFalse(IdeJobStore.active(before));
            Set<String> initialWorkers = workers(app);
            String text = "<TextView xmlns:android='http://schemas.android.com/apk/res/android' "
                + "android:id='@+id/ide_xml_cache_anchor' android:text='@string/ide_xml_cache_'/>";
            int offset = text.lastIndexOf('\'');
            JSONArray firstDrafts = new JSONArray().put(draft(stable, "ide_xml_cache_fixed"))
                .put(draft(edited, "ide_xml_cache_before"));
            JSONObject cold = complete(session, app, project, layout, text, offset, 1, firstDrafts);
            assertTrue(cache(cold).getInt("parses") >= 3);
            assertEquals(0, cache(cold).getInt("hits"));
            assertTrue(candidates(cold).containsAll(Arrays.asList("@string/ide_xml_cache_fixed", "@string/ide_xml_cache_before")));

            JSONObject warm = complete(session, app, project, layout, text, offset, 2, firstDrafts);
            assertEquals(2, warm.getInt("version"));
            assertEquals(candidates(cold), candidates(warm));
            assertTrue(cache(warm).getInt("hits") >= 3);
            assertEquals(0, cache(warm).getInt("parses"));
            Set<String> newWorkers = workers(app);
            newWorkers.removeAll(initialWorkers);
            assertEquals(1, newWorkers.size());
            String worker = newWorkers.iterator().next();

            JSONArray changedDrafts = new JSONArray().put(draft(stable, "ide_xml_cache_fixed"))
                .put(draft(edited, "ide_xml_cache_after"));
            JSONObject changed = complete(session, app, project, layout, text, offset, 3, changedDrafts);
            assertEquals(1, cache(changed).getInt("parses"));
            assertTrue(cache(changed).getInt("hits") >= 2);
            assertTrue(candidates(changed).contains("@string/ide_xml_cache_after"));
            assertFalse(candidates(changed).contains("@string/ide_xml_cache_before"));
            JSONObject removed = complete(session, app, project, layout, text, offset, 4,
                new JSONArray().put(draft(stable, "ide_xml_cache_fixed")));
            assertFalse(candidates(removed).contains("@string/ide_xml_cache_after"));
            assertEquals(cache(changed).getInt("retainedFiles") - 1, cache(removed).getInt("retainedFiles"));

            session.setPaused(true);
            long deadline = SystemClock.elapsedRealtime() + 8000;
            while (workers(app).contains(worker) && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(50);
            assertFalse(workers(app).contains(worker));
            assertEquals(before, jobs.read());
            assertEquals(syncedAt, models.readForLanguage(project, tools).getLong("syncedAt"));
            assertFalse(layout.exists() || stable.exists() || edited.exists());
            IdeManifestSourcesUiTest.cache(app, "ide-xml-project-cache.json", new JSONObject()
                .put("status", "passed").put("warm", cache(warm)).put("one_draft_changed", cache(changed))
                .put("removed_draft_pruned", true).put("worker_reaped_on_pause", true).put("gradle_jobs", 0).toString(2));
        } finally {
            if (createdRoot) Files.delete(root.toPath());
        }
    }

    private static JSONObject complete(IdeNativeLanguageClient.LanguageSession session, Context app,
        File project, File layout, String text, int offset, int version, JSONArray drafts) throws Exception {
        return new IdeNativeLanguageClient(session).request(app, project, layout, text, version, offset, drafts, "xml-complete");
    }

    private static JSONObject draft(File file, String name) throws Exception {
        return new JSONObject().put("file", file.getCanonicalPath())
            .put("text", "<resources><string name='" + name + "'>test</string></resources>");
    }

    private static JSONObject cache(JSONObject result) throws Exception {
        return result.getJSONObject("inventory").getJSONObject("projectCache");
    }

    private static Set<String> candidates(JSONObject result) throws Exception {
        Set<String> names = new HashSet<>();
        JSONArray values = result.getJSONArray("completions");
        for (int i = 0; i < values.length(); i++) names.add(values.getJSONObject(i).getString("name"));
        return names;
    }

    private static Set<String> workers(Context app) {
        String[] files = new File(app.getFilesDir(), "ide-language-tasks").list();
        return files == null ? Collections.emptySet() : new HashSet<>(Arrays.asList(files));
    }
}
