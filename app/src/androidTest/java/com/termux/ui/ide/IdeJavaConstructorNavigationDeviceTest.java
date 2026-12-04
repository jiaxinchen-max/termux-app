package com.termux.ui.ide;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeJavaConstructorNavigationDeviceTest {
    @Test(timeout = 120000)
    public void whitespaceDraftReusesJavacDiagnosticsAndTokenChangesRecompile() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File project = new File(app.getFilesDir(), "home/projects/RainbowVulkanSnake").getCanonicalFile();
        File file = new File(project, "app/src/main/java/IdeTriviaDiagnosticsProbe.java");
        assertFalse(file.exists());
        String before = "package probe;\r\n// 😀\r\nclass IdeTriviaDiagnosticsProbe {\r\n    int n = missing;\r\n}\r\n";
        String after = "\r\n" + before.replace("    int", "\r\n\t\tint").replace("n = ", "n    =   ");
        IdeJobStore jobs = new IdeJobStore(app);
        Properties job = jobs.read();
        assertFalse(IdeJobStore.active(job));
        try (IdeNativeLanguageClient.LanguageSession session = new IdeNativeLanguageClient.LanguageSession()) {
            IdeNativeLanguageClient client = new IdeNativeLanguageClient(session);
            JSONObject initial = client.request(app, project, file, before, 1, 0, new JSONArray(), "diagnostics");
            assertFalse(initial.getBoolean("compilationCacheHit"));
            JSONObject moved = client.request(app, project, file, after, 2, 0, new JSONArray(), "diagnostics");
            assertEquals(moved.toString(), "whitespace", moved.optString("diagnosticReuse"));
            assertTrue(moved.getBoolean("compilationCacheHit"));
            JSONArray cold = new IdeNativeLanguageClient().request(app, project, file, after, 3, 0,
                new JSONArray(), "diagnostics").getJSONArray("diagnostics");
            assertEquals(cold.toString(), moved.getJSONArray("diagnostics").toString());
            boolean exact = false;
            for (int i = 0; i < cold.length(); i++) {
                JSONObject problem = cold.getJSONObject(i);
                if (file.getCanonicalPath().equals(problem.optString("file"))
                        && "ERROR".equals(problem.optString("severity"))) {
                    assertEquals(after.indexOf("missing"), problem.getInt("start"));
                    assertEquals(6, problem.getInt("line"));
                    exact = true;
                }
            }
            assertTrue(exact);
            JSONObject fixed = client.request(app, project, file, after.replace("missing", "1"), 4, 0,
                new JSONArray(), "diagnostics");
            assertFalse(fixed.getBoolean("compilationCacheHit"));
            assertFalse(fixed.has("diagnosticReuse"));
            JSONArray diagnostics = fixed.getJSONArray("diagnostics");
            for (int i = 0; i < diagnostics.length(); i++)
                assertNotEquals("ERROR", diagnostics.getJSONObject(i).getString("severity"));
        }
        assertEquals(job, jobs.read());
        assertFalse(file.exists());
    }

    @Test(timeout = 150000)
    public void nativeWorkerFindsTheSelectedConstructorAndItsActualReferences() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File project = new File(app.getFilesDir(), "home/projects/RainbowVulkanSnake").getCanonicalFile();
        File file = new File(project, "app/src/main/java/IdeConstructorNavigationProbe.java");
        assertFalse(file.exists());
        String type = "IdeConstructorNavigationProbe";
        String text = "class " + type + " { " + type + "() {} " + type + "(int n) {} "
            + "java.util.function.Supplier<" + type + "> zero = " + type + "::new; "
            + "java.util.function.IntFunction<" + type + "> one = " + type + "::new; "
            + type + " built = new " + type + "(1); }";
        IdeJobStore jobs = new IdeJobStore(app);
        Properties previous = jobs.read();
        assertFalse(IdeJobStore.active(previous));
        IdeProjectModelStore models = new IdeProjectModelStore(app.getFilesDir());
        String identity = new IdeToolchain(app).identity();
        long syncedAt = models.readForLanguage(project, identity).getLong("syncedAt");
        try (IdeNativeLanguageClient.LanguageSession session = new IdeNativeLanguageClient.LanguageSession()) {
            int offset = text.lastIndexOf("::new") + 3;
            JSONObject definition = new IdeNativeLanguageClient(session).request(app, project, file, text, 1, offset,
                new JSONArray(), "definition");
            JSONArray locations = definition.getJSONArray("locations");
            assertEquals(1, locations.length());
            assertTrue(source(locations.getJSONObject(0), text).contains(type + "(int n)"));
            offset = text.indexOf(type + "(int n)") + 1;
            JSONObject references = new IdeNativeLanguageClient(session).request(app, project, file, text, 1, offset,
                new JSONArray(), "references");
            locations = references.getJSONArray("locations");
            Set<String> matched = new TreeSet<>();
            for (int i = 0; i < locations.length(); i++) matched.add(source(locations.getJSONObject(i), text));
            Set<String> expected = new TreeSet<>();
            expected.add(type + "::new");
            expected.add("new " + type + "(1)");
            assertEquals(expected, matched);
        }
        assertEquals(previous, jobs.read());
        assertEquals(syncedAt, models.readForLanguage(project, identity).getLong("syncedAt"));
        assertFalse(file.exists());
    }

    private static String source(JSONObject location, String text) throws Exception {
        return text.substring(location.getInt("start"), location.getInt("end"));
    }
}
