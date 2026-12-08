package com.termux.ide.java;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class JavaBulkDraftOverlayTest {
    @Rule public final TemporaryFolder temp = new TemporaryFolder();

    @Test public void seventeenthDraftParticipatesInJavacAndStillChecksLimits() throws Exception {
        File root = temp.newFolder();
        JsonObject module = new JsonObject();
        JsonArray roots = new JsonArray();
        roots.add(root.getPath());
        module.add("sources", roots);
        module.add("classpaths", new JsonArray());
        module.add("bootClasspaths", new JsonArray());
        module.addProperty("sourceVersion", "17");
        module.addProperty("type", "Java");
        JsonObject params = new JsonObject();
        params.add("module", module);
        params.addProperty("projectIdentity", "bulk");
        params.addProperty("version", 1);
        params.addProperty("file", new File(root, "Probe.java").getPath());
        params.addProperty("text", "class Probe { int result = Peer16.value; }");
        JsonArray documents = new JsonArray();
        for (int i = 0; i < 17; i++) {
            JsonObject draft = new JsonObject();
            draft.addProperty("file", new File(root, "Peer" + i + ".java").getPath());
            draft.addProperty("text", "class Peer" + i + " { static int value; }");
            documents.add(draft);
        }
        params.add("documents", documents);
        JsonObject result = diagnostics(params);
        assertFalse(result.toString(), result.has("error"));
        assertEquals(0, result.getAsJsonObject("result").getAsJsonArray("diagnostics").size());
        documents.get(16).getAsJsonObject().addProperty("text", "class Peer16 { static String value; }");
        assertTrue(diagnostics(params).getAsJsonObject("result").getAsJsonArray("diagnostics").size() > 0);
        documents.get(16).getAsJsonObject().addProperty("text", " ".repeat(128 * 1024 + 1));
        assertTrue(diagnostics(params).has("error"));
    }

    private static JsonObject diagnostics(JsonObject params) throws Exception {
        JsonObject request = new JsonObject();
        request.addProperty("id", 1);
        request.addProperty("method", "language/diagnostics");
        request.add("params", params);
        ByteArrayOutputStream input = new ByteArrayOutputStream();
        Main.writeFrame(input, request.toString().getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Main.serve(new ByteArrayInputStream(input.toByteArray()), output);
        return JsonParser.parseString(new String(Main.readFrame(new ByteArrayInputStream(output.toByteArray())),
            StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
