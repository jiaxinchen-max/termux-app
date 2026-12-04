package com.termux.ide.xml;

import java.io.*;
import java.nio.charset.StandardCharsets;
import com.google.gson.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class ProtocolTest {
    @Test public void formatEchoesDocumentIdentityRecoversFromInvalidXmlAndShutsDown() throws Exception {
        ByteArrayOutputStream requests = new ByteArrayOutputStream(), responses = new ByteArrayOutputStream();
        JsonObject params = new JsonObject(); params.addProperty("file", "/project/layout.xml");
        params.addProperty("text", "<root><bad></root>"); params.addProperty("version", 7); params.addProperty("projectIdentity", "draft");
        request(requests, "xml/metadata", null); request(requests, "xml/format", params);
        params.addProperty("text", "<root><a/></root>"); params.addProperty("version", 8);
        request(requests, "xml/format", params); request(requests, "xml/shutdown", null);
        Main.serve(new ByteArrayInputStream(requests.toByteArray()), responses);
        ByteArrayInputStream input = new ByteArrayInputStream(responses.toByteArray());
        assertEquals(1, response(input).getAsJsonObject("result").get("protocol").getAsInt());
        assertTrue(response(input).has("error"));
        JsonObject result = response(input).getAsJsonObject("result");
        assertEquals(8, result.get("version").getAsInt()); assertEquals("draft", result.get("projectIdentity").getAsString());
        assertEquals("/project/layout.xml", result.get("file").getAsString());
        assertTrue(result.get("formatted").getAsString().contains("\n    <a"));
        assertTrue(response(input).get("result").isJsonNull()); assertNull(Main.readFrame(input));
    }
    @Test public void framingRejectsOversizedDuplicateAndTruncatedMessages() throws Exception {
        assertNull(Main.readFrame(new ByteArrayInputStream(new byte[0])));
        for (String frame : new String[] {"Content-Length: 8388609\r\n\r\n", "Content-Length: -1\r\n\r\n",
            "Content-Length: 2\r\nContent-Length: 2\r\n\r\n{}", "Content-Length: 4\r\n\r\n{}", "Content-Length: 2\r\n", "x".repeat(8193)}) {
            try { Main.readFrame(new ByteArrayInputStream(frame.getBytes(StandardCharsets.US_ASCII))); fail(); }
            catch (IOException expected) { }
        }
    }
    @Test public void completionEchoesIdentityAndUsesUtf16EditRanges() throws Exception {
        java.nio.file.Path root = java.nio.file.Files.createTempDirectory("xml-rpc-");
        try {
            java.nio.file.Path values = java.nio.file.Files.createDirectories(root.resolve("res/values"));
            java.nio.file.Files.writeString(values.resolve("attrs.xml"), "<resources><declare-styleable name=\"Badge\"><attr name=\"tone\"><enum name=\"dark\" value=\"1\"/></attr></declare-styleable></resources>");
            String text = "<!-- 😀 --><example.Badge xmlns:p=\"http://schemas.android.com/apk/res-auto\" p:tone=\"d\"/>";
            JsonObject params = new JsonObject(); params.addProperty("file", root.resolve("res/layout/main.xml").toString());
            params.addProperty("text", text); params.addProperty("offset", text.indexOf("d\"/>") + 1);
            params.addProperty("version", 81); params.addProperty("projectIdentity", "rpc-draft");
            JsonObject module = new JsonObject(); JsonArray resources = new JsonArray(); resources.add(root.resolve("res").toString());
            module.add("resources", resources); module.add("bootClasspaths", new JsonArray()); params.add("module", module);
            ByteArrayOutputStream requests = new ByteArrayOutputStream(), responses = new ByteArrayOutputStream();
            request(requests, "xml/complete", params); request(requests, "xml/shutdown", null);
            Main.serve(new ByteArrayInputStream(requests.toByteArray()), responses);
            JsonObject result = response(new ByteArrayInputStream(responses.toByteArray())).getAsJsonObject("result");
            assertEquals(81, result.get("version").getAsInt()); assertEquals("rpc-draft", result.get("projectIdentity").getAsString());
            JsonObject item = result.getAsJsonArray("completions").get(0).getAsJsonObject();
            assertEquals("dark", item.get("name").getAsString());
            assertEquals("d", text.substring(item.get("start").getAsInt(), item.get("end").getAsInt()));
            assertTrue(result.getAsJsonObject("inventory").getAsJsonArray("warnings").size() > 0);
        } finally {
            try (java.util.stream.Stream<java.nio.file.Path> paths = java.nio.file.Files.walk(root)) {
                for (java.nio.file.Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) java.nio.file.Files.delete(path);
            }
        }
    }
    private static void request(OutputStream output, String method, JsonObject params) throws Exception {
        JsonObject request = new JsonObject(); request.addProperty("jsonrpc", "2.0"); request.addProperty("id", method);
        request.addProperty("method", method); request.add("params", params);
        Main.writeFrame(output, request.toString().getBytes(StandardCharsets.UTF_8));
    }
    private static JsonObject response(InputStream input) throws Exception {
        return JsonParser.parseString(new String(Main.readFrame(input), StandardCharsets.UTF_8)).getAsJsonObject();
    }
}
