package com.termux.ui.ide;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.json.*;
import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import static org.junit.Assert.*;

public class IdeTemplatePublishTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private IdeWorkspace workspace;
    private File generated;
    @Before public void prepare() throws Exception {
        workspace = new IdeWorkspace(temporary.newFolder("projects")); generated = temporary.newFolder("generated").getCanonicalFile();
        File wrapper = new File(generated, "gradle/wrapper/gradle-wrapper.jar"); assertTrue(wrapper.getParentFile().mkdirs());
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("ide/gradle/wrapper/gradle-wrapper.jar")) { Files.copy(input, wrapper.toPath()); }
        Files.write(new File(generated, "gradle/wrapper/gradle-wrapper.properties").toPath(),
            ("distributionUrl=https\\://services.gradle.org/distributions/gradle-8.7-bin.zip\ndistributionSha256Sum=" + IdeTemplate.GRADLE_SHA256 + "\n").getBytes("UTF-8"));
        Files.write(new File(generated, "build.gradle.kts").toPath(), "// 原模板 😀\n".getBytes("UTF-8"));
        Files.write(new File(generated, "gradlew").toPath(), "#!/bin/sh\n".getBytes("UTF-8"));
    }
    private JSONArray inventory() throws Exception {
        JSONArray items = new JSONArray();
        try (java.util.stream.Stream<Path> files = Files.walk(generated.toPath())) {
            for (Iterator<Path> paths = files.iterator(); paths.hasNext();) {
                Path path = paths.next(); if (!Files.isRegularFile(path)) continue;
                StringBuilder digest = new StringBuilder();
                for (byte b : MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))) digest.append(String.format(Locale.ROOT, "%02x", b & 255));
                items.put(new JSONObject().put("path", generated.toPath().relativize(path).toString()).put("size", Files.size(path)).put("sha256", digest.toString()));
            }
        }
        return items;
    }
    @Test public void validatedOutputIsAtomicallyPublishedWithoutReplacingProject() throws Exception {
        File published = IdeTemplate.publish(workspace, "中文 Project", generated, inventory());
        assertTrue(new File(published, "gradlew").canExecute());
        assertArrayEquals(Files.readAllBytes(new File(generated, "build.gradle.kts").toPath()), Files.readAllBytes(new File(published, "build.gradle.kts").toPath()));
        assertTrue(new File(published, ".termux-ide.properties").isFile());
        try { IdeTemplate.publish(workspace, "中文 Project", generated, inventory()); fail(); } catch (IOException expected) { }
        assertEquals(1, workspace.projects().size());
        for (String name : workspace.root.list()) assertFalse(name.startsWith(".create-"));
    }
    @Test public void changedMissingAndUnlistedOutputCannotPublishOrLeaveStaging() throws Exception {
        JSONArray items = inventory(); Files.write(new File(generated, "build.gradle.kts").toPath(), "tampered".getBytes("UTF-8"));
        try { IdeTemplate.publish(workspace, "changed", generated, items); fail(); } catch (IOException expected) { }
        items = inventory(); Files.write(new File(generated, "unexpected").toPath(), new byte[]{1});
        try { IdeTemplate.publish(workspace, "extra", generated, items); fail(); } catch (IOException expected) { }
        assertEquals(0, workspace.root.list().length);
    }
    @Test public void linksAndPathEscapesAreRejectedBeforePublishing() throws Exception {
        File outside = temporary.newFile("preserve"); Files.write(outside.toPath(), "preserve".getBytes("UTF-8"));
        JSONArray items = inventory(); Files.createSymbolicLink(new File(generated, "link").toPath(), outside.toPath());
        try { IdeTemplate.publish(workspace, "links", generated, items); fail(); } catch (IOException expected) { }
        Files.delete(new File(generated, "link").toPath());
        items.put(new JSONObject().put("path", "../escape").put("size", 0).put("sha256", String.join("", Collections.nCopies(64, "0"))));
        try { IdeTemplate.publish(workspace, "escape", generated, items); fail(); } catch (IOException expected) { }
        assertEquals("preserve", new String(Files.readAllBytes(outside.toPath()), "UTF-8")); assertEquals(0, workspace.root.list().length);
    }
}
