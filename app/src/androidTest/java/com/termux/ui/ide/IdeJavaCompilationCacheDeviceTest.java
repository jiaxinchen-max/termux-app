package com.termux.ui.ide;

import android.content.Context;
import android.os.SystemClock;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeJavaCompilationCacheDeviceTest {
    @Test(timeout = 120000)
    public void editsOneMethodBodyAndMatchesColdJavac() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File project = new File(app.getFilesDir(), "home/projects/ui-to-string-3dffee38-7028-4340-be02-31eb707dd759").getCanonicalFile();
        File file = new File(project, "src/main/java/MethodBodyProbe.java");
        assertFalse(file.exists());
        String source = "class MethodBodyProbe {\r\n\tint edit(int n) { return n + 2; }\r\n"
            + "\tprivate String other() { String idle = \"😺\"; return \"keep\"; }\r\n}";
        IdeJobStore jobs = new IdeJobStore(app);
        Properties previous = jobs.read();
        assertFalse(IdeJobStore.active(previous));
        IdeProjectModelStore models = new IdeProjectModelStore(app.getFilesDir());
        String tools = new IdeToolchain(app).identity();
        long synced = models.readForLanguage(project, tools).getLong("syncedAt");
        try (IdeNativeLanguageClient.LanguageSession session = new IdeNativeLanguageClient.LanguageSession()) {
            IdeNativeLanguageClient client = new IdeNativeLanguageClient(session);
            JSONArray drafts = new JSONArray();
            assertFalse(client.request(app, project, file, source, 1, 0, drafts, "diagnostics").getBoolean("compilationCacheHit"));
            String[] edits = {"String value = \"😺\";\r\n\t\treturn n + value;", "int value; return value;", "int value = 4; return n * value;"};
            for (int i = 0; i < edits.length; i++) {
                String edited = source.replace("return n + 2;", edits[i]);
                JSONObject warm = client.request(app, project, file, edited, i + 2, 0, drafts, "diagnostics");
                assertEquals(warm.toString(), "method-body", warm.optString("diagnosticReuse"));
                assertEquals(i < 2, hasError(warm, file));
                JSONObject cold = new IdeNativeLanguageClient().request(app, project, file, edited, i + 2, 0, drafts, "diagnostics");
                assertEquals(problems(cold), problems(warm));
            }
            String signature = source.replace("edit(int n)", "edit(long n)").replace("return n + 2", "return (int) n + 2");
            assertFalse(client.request(app, project, file, signature, 5, 0, drafts, "diagnostics").getBoolean("compilationCacheHit"));
        }
        assertFalse(file.exists());
        assertEquals(previous, jobs.read());
        assertEquals(synced, models.readForLanguage(project, tools).getLong("syncedAt"));
    }

    private static List<String> problems(JSONObject response) throws Exception {
        List<String> events = new ArrayList<>();
        JSONArray diagnostics = response.getJSONArray("diagnostics");
        for (int i = 0; i < diagnostics.length(); i++) events.add(diagnostics.getJSONObject(i).toString());
        Collections.sort(events);
        return events;
    }

    @Test(timeout = 120000)
    public void reusesConstructorLambdaAndLocalClassAnalysisForEditorQueries() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File project = new File(app.getFilesDir(), "home/projects/ui-to-string-3dffee38-7028-4340-be02-31eb707dd759").getCanonicalFile();
        File file = new File(project, "src/main/java/MethodScopeProbe.java");
        assertFalse(file.exists());
        String code = "import java.util.function.IntUnaryOperator;\r\nclass MethodScopeProbe {\r\n"
            + "\tfinal int number;\r\n\tMethodScopeProbe(int input) { number = input; }\r\n"
            + "\tint calculate(int input) { class Local { int value() { return input + 4; } }\r\n"
            + "\t\tIntUnaryOperator op = n -> n + new Local().value();\r\n"
            + "\t\tint previous = op.applyAsInt(input); return previous; }\r\n}";
        JSONArray drafts = new JSONArray();
        IdeJobStore jobs = new IdeJobStore(app);
        Properties previous = jobs.read();
        assertFalse(IdeJobStore.active(previous));
        IdeProjectModelStore models = new IdeProjectModelStore(app.getFilesDir());
        String tools = new IdeToolchain(app).identity();
        long synced = models.readForLanguage(project, tools).getLong("syncedAt");
        try (IdeNativeLanguageClient.LanguageSession session = new IdeNativeLanguageClient.LanguageSession()) {
            IdeNativeLanguageClient client = new IdeNativeLanguageClient(session);
            client.request(app, project, file, code, 1, 0, drafts, "diagnostics");
            String incomplete = code.replace("number = input;", "if (input > 0) number = input;");
            JSONObject warm = client.request(app, project, file, incomplete, 2, 0, drafts, "diagnostics");
            assertEquals(warm.toString(), "method-body", warm.optString("diagnosticReuse"));
            assertTrue(hasError(warm, file));
            assertEquals(problems(new IdeNativeLanguageClient().request(app, project, file, incomplete, 2, 0, drafts, "diagnostics")),
                problems(warm));
        }
        try (IdeNativeLanguageClient.LanguageSession session = new IdeNativeLanguageClient.LanguageSession()) {
            IdeNativeLanguageClient client = new IdeNativeLanguageClient(session);
            client.request(app, project, file, code, 1, 0, drafts, "diagnostics");
            String edited = code.replace("input + 4", "input * 12").replace("n + new Local()", "n - new Local()")
                .replace("previous", "newValue");
            int caret = edited.lastIndexOf("newValue");
            JSONObject definition = client.request(app, project, file, edited, 2, caret + 1, drafts, "definition");
            assertEquals(definition.toString(), "method-body", definition.optString("semanticReuse"));
            JSONArray locations = definition.getJSONArray("locations");
            assertEquals(1, locations.length());
            JSONObject declaration = locations.getJSONObject(0);
            assertTrue(edited.substring(declaration.getInt("start"), declaration.getInt("end")).startsWith("int newValue"));
            JSONObject completion = client.request(app, project, file, edited, 3, caret + 4, drafts, "complete");
            assertEquals(completion.toString(), "method-body", completion.optString("semanticReuse"));
            JSONArray candidates = completion.getJSONArray("completions");
            assertTrue(candidates.toString().contains("newValue"));
            assertEquals(new IdeNativeLanguageClient().request(app, project, file, edited, 3, caret + 4, drafts, "complete")
                .getJSONArray("completions").toString(), candidates.toString());
        }
        assertFalse(file.exists());
        assertEquals(previous, jobs.read());
        assertEquals(synced, models.readForLanguage(project, tools).getLong("syncedAt"));
    }

    @Test(timeout = 180000)
    public void reusesExplicitDelegationAndQueriesAnotherMethod() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File project = new File(app.getFilesDir(), "home/projects/ui-to-string-3dffee38-7028-4340-be02-31eb707dd759").getCanonicalFile();
        File file = new File(project, "src/main/java/ExplicitDelegationProbe.java");
        assertFalse(file.exists());
        String source = "class V32Parent { V32Parent(int input) {} V32Parent(String input) {} }\r\n"
            + "class ExplicitDelegationProbe extends V32Parent {\r\n"
            + "\tfinal int number;\r\n"
            + "\tExplicitDelegationProbe(int input) { super(input); number = input; }\r\n"
            + "\tint after() { int retained = number; return retained; }\r\n}";
        String edited = source.replace("super(input); number = input;",
            "super(input + 1);\r\n\t\tclass Local { int value() { return input; } }\r\n\t\tnumber = new Local().value();");
        int use = edited.lastIndexOf("retained");
        JSONArray drafts = new JSONArray();
        IdeJobStore jobs = new IdeJobStore(app);
        Properties previous = jobs.read();
        assertFalse(IdeJobStore.active(previous));
        IdeProjectModelStore models = new IdeProjectModelStore(app.getFilesDir());
        String tools = new IdeToolchain(app).identity();
        long synced = models.readForLanguage(project, tools).getLong("syncedAt");
        try (IdeNativeLanguageClient.LanguageSession session = new IdeNativeLanguageClient.LanguageSession()) {
            IdeNativeLanguageClient client = new IdeNativeLanguageClient(session);
            assertFalse(hasError(client.request(app, project, file, source, 1, 0, drafts, "diagnostics"), file));
            JSONObject definition = client.request(app, project, file, edited, 2, use + 1, drafts, "definition");
            assertEquals(definition.toString(), "method-body", definition.optString("semanticReuse"));
            JSONArray locations = definition.getJSONArray("locations");
            assertEquals(1, locations.length());
            JSONObject loc = locations.getJSONObject(0);
            assertTrue(edited.substring(loc.getInt("start"), loc.getInt("end")).startsWith("int retained"));
            JSONObject completion = client.request(app, project, file, edited, 3, use + 3, drafts, "complete");
            assertEquals(completion.toString(), "method-body", completion.optString("semanticReuse"));
            assertTrue(completion.getJSONArray("completions").toString().contains("retained"));
            assertEquals(new IdeNativeLanguageClient().request(app, project, file, edited, 3, use + 3, drafts, "complete")
                .getJSONArray("completions").toString(), completion.getJSONArray("completions").toString());

            String broken = edited.replace("number = new Local().value();", "number = ;");
            JSONObject syntax = client.request(app, project, file, broken, 4, 0, drafts, "diagnostics");
            assertEquals(syntax.toString(), "method-body", syntax.optString("diagnosticReuse"));
            assertTrue(hasError(syntax, file));
            assertEquals(problems(new IdeNativeLanguageClient().request(app, project, file, broken, 4, 0, drafts, "diagnostics")),
                problems(syntax));
            String repaired = edited.replace("number = new Local().value();", "number = new Local().value() + 1;");
            JSONObject recovery = client.request(app, project, file, repaired, 5, 0, drafts, "diagnostics");
            assertEquals(recovery.toString(), "method-body", recovery.optString("diagnosticReuse"));
            assertFalse(hasError(recovery, file));

            String changedTarget = repaired.replace("super(input + 1)", "super(\"new target\")");
            JSONObject warm = client.request(app, project, file, changedTarget, 6, 0, drafts, "diagnostics");
            assertFalse(warm.getBoolean("compilationCacheHit"));
            assertEquals(problems(new IdeNativeLanguageClient().request(app, project, file, changedTarget, 6, 0, drafts, "diagnostics")),
                problems(warm));
        }
        assertFalse(file.exists());
        assertEquals(previous, jobs.read());
        assertEquals(synced, models.readForLanguage(project, tools).getLong("syncedAt"));
    }

    @Test(timeout = 180000)
    public void reusesJavacAcrossQueriesAndInvalidatesOtherDraftsAndPausedSession() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        File project = new File(app.getFilesDir(), "home/projects/RainbowVulkanSnake").getCanonicalFile();
        File java = new File(project, "app/src/main/java");
        File file = new File(java, "IdeCompilationCacheProbe.java");
        File peer = new File(java, "IdeCompilationCachePeer.java");
        assertFalse(file.exists());
        assertFalse(peer.exists());
        String source = "class IdeCompilationCacheProbe { int result = IdeCompilationCachePeer.value; }";
        String peerSource = "class IdeCompilationCachePeer { static int value; }";
        String changedPeer = peerSource.replace("int value", "String value");
        JSONArray drafts = drafts(peer, peerSource);
        JSONArray changed = drafts(peer, changedPeer);
        IdeJobStore jobs = new IdeJobStore(app);
        Properties before = jobs.read();
        assertFalse(IdeJobStore.active(before));
        IdeProjectModelStore models = new IdeProjectModelStore(app.getFilesDir());
        String tools = new IdeToolchain(app).identity();
        long syncedAt = models.readForLanguage(project, tools).getLong("syncedAt");
        Set<String> initialWorkers = workers(app);
        try (IdeNativeLanguageClient.LanguageSession session = new IdeNativeLanguageClient.LanguageSession()) {
            JSONObject first = new IdeNativeLanguageClient(session).request(app, project, file, source, 1, 0, drafts, "diagnostics");
            assertFalse(first.getBoolean("compilationCacheHit"));
            assertFalse(hasError(first, file));
            Set<String> startedWorkers = workers(app);
            startedWorkers.removeAll(initialWorkers);
            assertEquals(1, startedWorkers.size());
            String worker = startedWorkers.iterator().next();

            int offset = source.indexOf(".value") + 3;
            JSONObject completion = new IdeNativeLanguageClient(session).request(app, project, file, source, 2, offset, drafts, "complete");
            assertTrue(completion.getBoolean("compilationCacheHit"));
            assertEquals(2, completion.getInt("version"));
            JSONArray candidates = completion.getJSONArray("completions");
            boolean found = false;
            for (int i = 0; i < candidates.length(); i++) found |= "value".equals(candidates.getJSONObject(i).getString("name"));
            assertTrue("Expected the peer draft's field", found);

            JSONObject edited = new IdeNativeLanguageClient(session).request(app, project, file, source, 3, 0, changed, "diagnostics");
            assertFalse(edited.getBoolean("compilationCacheHit"));
            assertTrue(hasError(edited, file));
            assertTrue(workers(app).contains(worker));
            JSONObject warm = new IdeNativeLanguageClient(session).request(app, project, file, source, 4, 0, changed, "diagnostics");
            assertTrue(warm.getBoolean("compilationCacheHit"));
            assertTrue(hasError(warm, file));

            session.setPaused(true);
            long deadline = SystemClock.elapsedRealtime() + 8000;
            while (workers(app).contains(worker) && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(50);
            assertFalse("Paused session should reap its worker", workers(app).contains(worker));
        }
        assertEquals(before, jobs.read());
        assertEquals(syncedAt, models.readForLanguage(project, tools).getLong("syncedAt"));
        assertFalse(file.exists());
        assertFalse(peer.exists());
        IdeManifestSourcesUiTest.cache(app, "ide-java-compilation-cache.json", new JSONObject()
            .put("status", "passed").put("real_android_model", true).put("diagnostics_and_completion_reused", true)
            .put("other_unsaved_document_invalidated", true).put("worker_reaped_on_pause", true)
            .put("gradle_jobs", 0).toString(2));
    }

    private static JSONArray drafts(File file, String text) throws Exception {
        return new JSONArray().put(new JSONObject().put("file", file.getCanonicalPath()).put("text", text));
    }

    private static boolean hasError(JSONObject response, File file) throws Exception {
        JSONArray problems = response.getJSONArray("diagnostics");
        for (int i = 0; i < problems.length(); i++) {
            JSONObject problem = problems.getJSONObject(i);
            if (file.getCanonicalPath().equals(problem.optString("file")) && "ERROR".equals(problem.optString("severity"))) return true;
        }
        return false;
    }

    private static Set<String> workers(Context app) {
        String[] files = new File(app.getFilesDir(), "ide-language-tasks").list();
        return files == null ? Collections.emptySet() : new HashSet<>(Arrays.asList(files));
    }
}
