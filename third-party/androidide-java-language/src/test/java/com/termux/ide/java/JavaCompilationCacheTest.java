package com.termux.ide.java;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.util.*;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class JavaCompilationCacheTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    @Test public void compilerReuseUsesWholeDraftInventoryAndClasspathRatherThanEditorVersion() throws Exception {
        File root = temp.newFolder();
        File user = new File(root, "User.java");
        File peer = new File(root, "Peer.java");
        List<JavaAnalysis.Input> valid = List.of(new JavaAnalysis.Input(user, "class User { int x = Peer.value; }"),
                new JavaAnalysis.Input(peer, "class Peer { static int value; }"));
        List<JavaAnalysis.Input> changed = List.of(valid.get(0), new JavaAnalysis.Input(peer, "class Peer { static String value; }"));
        File classes = temp.newFolder();
        Path marker = new File(classes, "changed").toPath();
        Files.writeString(marker, "before");
        FileTime time = Files.getLastModifiedTime(marker);
        List<File> cp = List.of(classes);
        try (JavaCompilationCache cache = new JavaCompilationCache()) {
            try (JavaCompilationCache.Lease first = cache.borrow("one", valid, cp, List.of(), "17", false)) {
                assertFalse(first.hit);
                assertTrue(first.compiler.diagnostics().isEmpty());
            }
            try (JavaCompilationCache.Lease second = cache.borrow("one", valid, cp, List.of(), "17", false)) {
                assertTrue(second.hit);
            }
            try (JavaCompilationCache.Lease edited = cache.borrow("one", changed, cp, List.of(), "17", false)) {
                assertFalse(edited.hit);
                assertTrue(edited.compiler.diagnostics().stream().anyMatch(d -> d.severity.equals("ERROR")));
            }
            Files.writeString(marker, "AFTER_");
            Files.setLastModifiedTime(marker, time);
            try (JavaCompilationCache.Lease rebuilt = cache.borrow("one", changed, cp, List.of(), "17", false)) {
                assertFalse(rebuilt.hit);
                cache.verify(rebuilt, cp, List.of());
            }
            try (JavaCompilationCache.Lease switched = cache.borrow("new-model", changed, cp, List.of(), "17", false)) {
                assertFalse(switched.hit);
            }
            try (JavaCompilationCache.Lease removed = cache.borrow("new-model", List.of(valid.get(0)), cp, List.of(), "17", false)) {
                assertFalse(removed.hit);
            }
        }
    }

    @Test public void stdioReusesUnchangedCompilationAndKeepsEachRpcReceipt() throws Exception {
        File root = temp.newFolder();
        File file = new File(root, "User.java");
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
        params.addProperty("projectIdentity", "model");
        params.addProperty("file", file.getPath());
        params.addProperty("text", "class User { int value = missing; }");
        params.addProperty("reuseCompiler", true);
        ByteArrayOutputStream requests = new ByteArrayOutputStream();
        for (int version = 1; version <= 3; version++) {
            params.addProperty("version", version);
            if (version == 3) params.addProperty("text", "class User { int value = 1; }");
            JsonObject rpc = new JsonObject();
            rpc.addProperty("id", version);
            rpc.addProperty("method", "language/diagnostics");
            rpc.add("params", params);
            Main.writeFrame(requests, rpc.toString().getBytes(StandardCharsets.UTF_8));
        }
        ByteArrayOutputStream responses = new ByteArrayOutputStream();
        Main.serve(new ByteArrayInputStream(requests.toByteArray()), responses);
        InputStream stream = new ByteArrayInputStream(responses.toByteArray());
        for (int version = 1; version <= 3; version++) {
            JsonObject response = JsonParser.parseString(new String(Main.readFrame(stream), StandardCharsets.UTF_8)).getAsJsonObject();
            assertFalse(response.toString(), response.has("error"));
            JsonObject result = response.getAsJsonObject("result");
            assertEquals(version, result.get("version").getAsInt());
            assertEquals(version == 2, result.get("compilationCacheHit").getAsBoolean());
            assertEquals(version != 3, result.getAsJsonArray("diagnostics").size() > 0);
        }
        assertNull(Main.readFrame(stream));
    }
}
