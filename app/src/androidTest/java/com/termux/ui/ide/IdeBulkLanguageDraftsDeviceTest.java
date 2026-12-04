package com.termux.ui.ide;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.util.Properties;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeBulkLanguageDraftsDeviceTest {
    @Test(timeout = 150000)
    public void javacAndXmlResourceCompletionSeeTheSeventeenthDraft() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File project = new File(app.getFilesDir(), "home/projects/RainbowVulkanSnake").getCanonicalFile();
        IdeJobStore jobs = new IdeJobStore(app);
        Properties originalJob = jobs.read();
        assertFalse(IdeJobStore.active(originalJob));
        IdeProjectModelStore models = new IdeProjectModelStore(app.getFilesDir());
        String toolchain = new IdeToolchain(app).identity();
        long syncedAt = models.readForLanguage(project, toolchain).getLong("syncedAt");
        File java = new File(project, "app/src/main/java");
        File probe = new File(java, "IdeBulkProbe.java");
        File res = new File(project, "app/src/main/res");
        File layout = new File(res, "layout/ide_bulk_probe.xml");
        assertFalse(probe.exists());
        assertFalse(layout.exists());

        JSONArray drafts = new JSONArray();
        for (int i = 0; i < 17; i++) {
            File peer = new File(java, "IdeBulkPeer" + i + ".java");
            File xml = new File(res, "values/ide_bulk_" + i + ".xml");
            assertFalse(peer.exists());
            assertFalse(xml.exists());
            drafts.put(draft(peer, "class IdeBulkPeer" + i + " { static int value; }"));
            drafts.put(draft(xml, "<resources><string name=\"ide_bulk_draft_" + i + "\">new</string></resources>"));
        }

        try (IdeNativeLanguageClient.LanguageSession language = new IdeNativeLanguageClient.LanguageSession()) {
            String code = "class IdeBulkProbe { int result = IdeBulkPeer16.value; }";
            JSONObject valid = new IdeNativeLanguageClient(language).request(
                app, project, probe, code, 1, 0, drafts, "diagnostics");
            assertFalse(hasProbeError(valid, probe));
            drafts.getJSONObject(32).put("text", "class IdeBulkPeer16 { static String value; }");
            JSONObject invalid = new IdeNativeLanguageClient(language).request(
                app, project, probe, code, 2, 0, drafts, "diagnostics");
            assertTrue(hasProbeError(invalid, probe));

            String identifier = "@string/ide_bulk_draft_1";
            String layoutText = "<TextView xmlns:android=\"http://schemas.android.com/apk/res/android\""
                + " android:text=\"" + identifier + "\"/>";
            JSONObject completed = new IdeNativeLanguageClient(language).request(app, project, layout,
                layoutText, 3, layoutText.indexOf(identifier) + identifier.length(), drafts, "xml-complete");
            JSONArray items = completed.getJSONArray("completions");
            boolean found = false;
            for (int i = 0; i < items.length(); i++)
                found |= "@string/ide_bulk_draft_16".equals(items.getJSONObject(i).getString("name"));
            assertTrue("The seventeenth XML draft supplies its string resource", found);
        }

        assertEquals(originalJob, jobs.read());
        assertEquals(syncedAt, models.readForLanguage(project, toolchain).getLong("syncedAt"));
        for (int i = 0; i < drafts.length(); i++)
            assertFalse(new File(drafts.getJSONObject(i).getString("file")).exists());
    }

    private static JSONObject draft(File file, String text) throws Exception {
        return new JSONObject().put("file", file.getCanonicalPath()).put("text", text);
    }

    private static boolean hasProbeError(JSONObject result, File file) throws Exception {
        JSONArray diagnostics = result.getJSONArray("diagnostics");
        for (int i = 0; i < diagnostics.length(); i++) {
            JSONObject diagnostic = diagnostics.getJSONObject(i);
            if (file.getCanonicalPath().equals(diagnostic.optString("file"))
                    && "ERROR".equals(diagnostic.optString("severity"))) return true;
        }
        return false;
    }
}
