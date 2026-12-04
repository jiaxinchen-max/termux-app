package com.termux.ui.ide;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.jar.*;
import java.util.concurrent.TimeUnit;
import org.json.*;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class IdeProjectIndexTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private File write(File root, String path, String value) throws Exception {
        File file = new File(root, path); file.getParentFile().mkdirs();
        Files.write(file.toPath(), value.getBytes(java.nio.charset.StandardCharsets.UTF_8)); return file;
    }
    private JSONObject module(File root, String name, File jar) throws Exception {
        return new JSONObject().put("type", "Java").put("metadata", new JSONObject()
            .put("projectPath", ":" + name).put("projectDir", root.getCanonicalPath()))
            .put("sources", new JSONArray().put(new JSONObject().put("sourceDirectories", new JSONArray()
                .put(new JSONObject().put("directory", new File(root, "src").getPath())))))
            .put("dependencies", new JSONArray().put(new JSONObject().put("scope", "COMPILE").put("jarFile", jar.getPath())));
    }
    @Test public void originalReaderIndexesRealBytecodeAndKeepsModulesIsolated() throws Exception {
        File project = temporary.newFolder(), dependency = temporary.newFolder(), classes = temporary.newFolder();
        File java = write(dependency, "Api.java", "package dependency; public class Api { public static class Nested {} }\n");
        Process compiler = new ProcessBuilder(new File(System.getProperty("java.home"), "bin/javac").getPath(),
            "-d", classes.getPath(), java.getPath()).redirectErrorStream(true)
            .redirectOutput(new File(dependency, "compiler.log")).start();
        try {
            assertTrue(compiler.waitFor(30, TimeUnit.SECONDS)); assertEquals(0, compiler.exitValue());
        } finally { compiler.destroyForcibly(); }
        File jar = new File(dependency, "api.jar");
        try (JarOutputStream output = new JarOutputStream(new FileOutputStream(jar)); java.util.stream.Stream<Path> paths = Files.walk(classes.toPath())) {
            for (Path path : (Iterable<Path>) paths.filter(Files::isRegularFile)::iterator) {
                output.putNextEntry(new JarEntry(classes.toPath().relativize(path).toString().replace('\\', '/')));
                output.write(Files.readAllBytes(path)); output.closeEntry();
            }
            output.putNextEntry(new JarEntry("META-INF/versions/9/module-info.class")); output.write(0); output.closeEntry();
        }
        File app = new File(project, "app"), other = new File(project, "other");
        write(app, "src/Welcome.java", "/* package wrong; */ package example2.app; public class Welcome {}\n");
        write(other, "src/Other.java", "class Other {}\n");
        IdeModuleContexts contexts = new IdeModuleContexts(new JSONObject().put("modules", new JSONArray()
            .put(module(app, "app", jar)).put(module(other, "other", new File(project, "not-built.jar")))));
        IdeProjectIndex index = IdeProjectIndex.build(contexts);
        IdeProjectIndex.Module first = index.modules.get(0), second = index.modules.get(1);
        assertEquals(Collections.singleton("dependency.Api"), first.classpathTypes);
        assertTrue(first.allTypes().contains("example2.app.Welcome"));
        assertFalse(first.allTypes().contains("Other"));
        assertEquals(Collections.singleton("Other"), second.allTypes());
        assertTrue(index.issues.toString(), index.issues.isEmpty());
        write(app, "src/Welcome.java", "package changed; public class Welcome {}\n");
        IdeProjectIndex changed = IdeProjectIndex.build(contexts);
        assertTrue(changed.modules.get(0).allTypes().contains("changed.Welcome"));
        assertFalse(changed.modules.get(0).allTypes().contains("example2.app.Welcome"));
        assertNotEquals(index.identity, changed.identity);
    }
    @Test public void incompletePackagesAndCorruptArchivesAreReportedAndLinksDoNotEscapeSourceRoot() throws Exception {
        File project = temporary.newFolder(), jar = write(project, "broken.jar", "not a jar");
        write(project, "src/Broken.java", "package unfinished. ; class Broken {}\n");
        File external = temporary.newFolder(); write(external, "Escaped.java", "class Escaped {}\n");
        Files.createSymbolicLink(new File(project, "src/linked").toPath(), external.toPath());
        IdeProjectIndex index = IdeProjectIndex.build(new IdeModuleContexts(new JSONObject().put("modules",
            new JSONArray().put(module(project, "app", jar)))));
        assertTrue(index.modules.get(0).allTypes().isEmpty());
        assertEquals(2, index.issues.size());
    }
    @Test public void packageScannerSkipsCommentsStringsAndAnnotationsAndAcceptsUnicodeIdentifiers() throws Exception {
        assertEquals("example2.示例", IdeProjectIndex.packageName("@Annotation(\"package ignored;\") /* x */ package example2.示例; class Demo {}"));
        assertEquals("", IdeProjectIndex.packageName("// package ignored;\nclass Demo { String s=\"package ignored;\"; }"));
        assertNull(IdeProjectIndex.packageName("package example. ;"));
        assertNull(IdeProjectIndex.packageName("package \\u0061pi;"));
    }

    @Test public void layoutTagsFollowOwningModuleDraftAndReplacedDependency() throws Exception {
        File project = temporary.newFolder(), app = new File(project, "app"), other = new File(project, "other");
        File source = write(app, "src/Panel.java", "package sample.layout; class Panel {}\n");
        write(other, "src/PrivatePanel.java", "package sample.layout; class PrivatePanel {}\n");
        File jar = new File(project, "widget.jar");
        writeClassNames(jar, "library/widgets/Badge.class", "library/widgets/Badge$Nested.class");
        IdeModuleContexts.Module owner = new IdeModuleContexts(new JSONObject().put("modules", new JSONArray()
            .put(module(app, "app", jar)).put(module(other, "other", new File(project, "missing.jar"))))).modules.get(0);
        IdeProjectIndex.LayoutTags tags = new IdeProjectIndex.LayoutTags();
        assertEquals(List.of("library", "sample"), names(tags.candidates("scope", owner, "", new JSONArray())));
        assertEquals(List.of("sample.layout"), names(tags.candidates("scope", owner, "sample.la", new JSONArray())));
        assertEquals(List.of("sample.layout.Panel"), names(tags.candidates("scope", owner, "sample.layout.P", new JSONArray())));
        assertEquals(List.of("library.widgets.Badge"), names(tags.candidates("scope", owner, "library.widgets.", new JSONArray())));
        JSONArray drafts = new JSONArray().put(new JSONObject().put("file", source.getCanonicalPath())
            .put("text", "package draft.layout; class Panel {}"));
        assertTrue(names(tags.candidates("scope", owner, "sample.layout.P", drafts)).isEmpty());
        assertEquals(List.of("draft.layout.Panel"), names(tags.candidates("scope", owner, "draft.layout.P", drafts)));

        File moved = new File(project, "replaced.jar");
        writeClassNames(moved, "library/widgets/Card.class");
        Files.move(moved.toPath(), jar.toPath(), StandardCopyOption.REPLACE_EXISTING);
        assertEquals(List.of("library.widgets.Card"), names(tags.candidates("scope", owner, "library.widgets.", new JSONArray())));
        Files.delete(jar.toPath());
        assertTrue(names(tags.candidates("scope", owner, "library.widgets.", new JSONArray())).isEmpty());
    }

    private static List<String> names(JSONObject result) throws Exception {
        assertFalse(result.getBoolean("incomplete"));
        List<String> names = new ArrayList<>();
        JSONArray items = result.getJSONArray("items");
        for (int i = 0; i < items.length(); i++) names.add(items.getJSONObject(i).getString("name"));
        return names;
    }

    private static void writeClassNames(File jar, String... entries) throws IOException {
        try (JarOutputStream stream = new JarOutputStream(new FileOutputStream(jar))) {
            for (String name : entries) {
                stream.putNextEntry(new JarEntry(name));
                stream.write(0);
                stream.closeEntry();
            }
        }
    }
}
