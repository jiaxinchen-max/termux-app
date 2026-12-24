package com.termux.ui.ide;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.*;
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry;
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class IdeProjectArchiveTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private final IdeProjectArchive archive = new IdeProjectArchive(IdeProjectArchive.NONE);
    private File write(File base, String name, String text) throws Exception {
        File file = new File(base, name); file.getParentFile().mkdirs();
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8)); return file;
    }
    private File gradle(File base) throws Exception {
        write(base, "gradlew", "#!/bin/sh\nexec gradle \"$@\"\n");
        write(base, "settings.gradle", "include ':app'\n"); write(base, "build.gradle", "// root\n");
        write(base, "app/build.gradle.kts", "// app\n"); return base;
    }
    private File zip(String... pairs) throws Exception {
        File zip = temporary.newFile();
        try (ZipArchiveOutputStream out = new ZipArchiveOutputStream(zip)) {
            for (int i = 0; i < pairs.length; i += 2) {
                out.putArchiveEntry(new ZipArchiveEntry(pairs[i]));
                out.write(pairs[i + 1].getBytes(StandardCharsets.UTF_8)); out.closeArchiveEntry();
            }
        }
        return zip;
    }
    private void fails(IdeProjectArchive.Problem problem, Work work) throws Exception {
        try { work.run(); fail("Expected " + problem); }
        catch (IdeProjectArchive.Failure error) { assertEquals(error.toString(), problem, error.problem); }
    }
    private File rawZip(String path) throws Exception {
        File file = temporary.newFile();
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(file))) {
            out.putNextEntry(new ZipEntry(path)); out.write(1); out.closeEntry();
        }
        return file;
    }
    private interface Work { void run() throws Exception; }
    private File stage(IdeWorkspace workspace) { return new File(workspace.root, ".import-" + UUID.randomUUID()); }

    @Test public void androidZipRoundTripPreservesSourcesAndEmptyFoldersButRemovesMachineState() throws Exception {
        File source = gradle(temporary.newFolder("中文项目"));
        write(source, "app/src/main/文本.txt", "中文😀\r\n");
        write(source, "gradle/wrapper/gradle-wrapper.properties", "distributionUrl=example");
        write(source, ".gitignore", "build/\n"); new File(source, "empty").mkdir();
        for (String name : Arrays.asList(".git/config", ".gradle/cache", ".cxx/obj", ".externalNativeBuild/obj",
                "build/result.apk", "app/build/result.apk", "local.properties", ".termux-ide.properties")) write(source, name, "excluded");
        write(source, "app/src/main/assets/build/value", "business resource");
        File output = temporary.newFile(); archive.writeZip(source, output);
        IdeWorkspace workspace = new IdeWorkspace(temporary.newFolder("workspace"));
        File imported = archive.publish(workspace, archive.readZip(output, stage(workspace)), "副本");
        assertEquals("中文😀\r\n", new String(Files.readAllBytes(new File(imported, "app/src/main/文本.txt").toPath()), StandardCharsets.UTF_8));
        assertTrue(new File(imported, "empty").isDirectory());
        assertTrue(new File(imported, "gradlew").canExecute());
        assertTrue(new File(imported, "gradle/wrapper/gradle-wrapper.properties").isFile());
        assertTrue(new File(imported, ".gitignore").isFile());
        assertTrue(new File(imported, "app/src/main/assets/build/value").isFile());
        assertTrue(new File(imported, ".termux-ide.properties").isFile());
        for (String path : Arrays.asList(".git", ".gradle", ".cxx", ".externalNativeBuild", "build", "app/build", "local.properties"))
            assertFalse(path, new File(imported, path).exists());
        assertEquals("excluded", new String(Files.readAllBytes(new File(source, "local.properties").toPath()), StandardCharsets.UTF_8));
    }
    @Test public void directoryImportUsesTheSamePortableContentPolicy() throws Exception {
        File source = gradle(temporary.newFolder());
        write(source, "app/build/ignored", "compiled"); write(source, "assets/build/keep", "source");
        write(source, ".gradle/cached", "cache"); write(source, "local.properties", "sdk=/machine");
        IdeWorkspace workspace = new IdeWorkspace(temporary.newFolder());
        File imported = archive.publish(workspace, archive.readDirectory(IdeProjectArchive.source(source), stage(workspace)), "Directory");
        assertFalse(new File(imported, "app/build").exists()); assertFalse(new File(imported, ".gradle").exists());
        assertFalse(new File(imported, "local.properties").exists()); assertTrue(new File(imported, "assets/build/keep").isFile());
    }
    @Test public void cmakeAndCurrentJavaProjectsCanRoundTripWithoutExecutingAnything() throws Exception {
        for (boolean java : new boolean[]{false, true}) {
            File source = java ? gradle(temporary.newFolder()) : temporary.newFolder();
            if (java) write(source, IdeLinuxProject.MARKER, "{\"version\":2,\"environment\":\"termux-native\",\"type\":\"java-console\"}");
            else write(source, "CMakeLists.txt", "cmake_minimum_required(VERSION 3.22)\n");
            write(source, "src/main.c", "int main(){return 0;}\n");
            File output = temporary.newFile(); archive.writeZip(source, output);
            IdeWorkspace workspace = new IdeWorkspace(temporary.newFolder());
            File imported = archive.publish(workspace, archive.readZip(output, stage(workspace)), "Imported");
            IdeLinuxProject.validateRoot(imported);
            assertEquals(java ? IdeLinuxProfile.JAVA : IdeLinuxProfile.C, new IdeLinuxProject(imported).profile);
        }
    }
    @Test public void zipSupportsRootAndSingleWrapperAndRejectsMultipleProjects() throws Exception {
        IdeWorkspace workspace = new IdeWorkspace(temporary.newFolder());
        for (String prefix : Arrays.asList("", "wrapper/")) {
            File root = archive.readZip(zip(prefix + "CMakeLists.txt", "project(demo)"), stage(workspace));
            assertTrue(new File(root, "CMakeLists.txt").isFile());
        }
        fails(IdeProjectArchive.Problem.PROJECT, () -> archive.readZip(zip("one/CMakeLists.txt", "a", "two/CMakeLists.txt", "b"), stage(workspace)));
        fails(IdeProjectArchive.Problem.PROJECT, () -> archive.readZip(zip("readme.txt", "no project"), stage(workspace)));
    }
    @Test public void publicationNeverOverwritesExistingProjectOrDanglingLink() throws Exception {
        IdeWorkspace workspace = new IdeWorkspace(temporary.newFolder());
        File existing = workspace.project("Existing"); existing.mkdir(); write(existing, "keep", "original");
        File root = archive.readZip(zip("CMakeLists.txt", "project(x)"), stage(workspace));
        fails(IdeProjectArchive.Problem.EXISTS, () -> archive.publish(workspace, root, "Existing"));
        assertEquals("original", new String(Files.readAllBytes(new File(existing, "keep").toPath()), StandardCharsets.UTF_8));
        Files.createSymbolicLink(new File(workspace.root, "Dangling").toPath(), new File(workspace.root, "Missing").toPath());
        fails(IdeProjectArchive.Problem.EXISTS, () -> archive.publish(workspace, root, "Dangling"));
    }
    @Test public void pathsLinksSpecialTypesAndFileDirectoryConflictsAreRejected() throws Exception {
        IdeWorkspace workspace = new IdeWorkspace(temporary.newFolder());
        for (String path : Arrays.asList("../escape", "/absolute", "C:/drive", "a\\b", "a//b", "a/./b", "a/../b"))
            fails(IdeProjectArchive.Problem.PATH, () -> archive.readZip(rawZip(path), stage(workspace)));
        for (String[] paths : Arrays.asList(new String[]{"a", "a/b"}, new String[]{"a/b", "a"}, new String[]{"a", "a"}, new String[]{"a/", "a"}))
            fails(IdeProjectArchive.Problem.DUPLICATE, () -> archive.readZip(zip(paths[0], "", paths[1], ""), stage(workspace)));
        for (int mode : new int[]{0120777, 0020600, 0010600}) {
            File output = temporary.newFile();
            try (ZipArchiveOutputStream out = new ZipArchiveOutputStream(output)) {
                ZipArchiveEntry entry = new ZipArchiveEntry("special"); entry.setUnixMode(mode);
                out.putArchiveEntry(entry); out.write("target".getBytes(StandardCharsets.UTF_8)); out.closeArchiveEntry();
            }
            fails(IdeProjectArchive.Problem.LINK, () -> archive.readZip(output, stage(workspace)));
        }
        assertFalse(new File(workspace.root.getParentFile(), "escape").exists());
    }
    @Test public void localLinksAreRejectedEvenInsideExcludedCache() throws Exception {
        File source = gradle(temporary.newFolder());
        new File(source, ".gradle").mkdir();
        Files.createSymbolicLink(new File(source, ".gradle/link").toPath(), source.toPath());
        fails(IdeProjectArchive.Problem.LINK, () -> archive.writeZip(source, temporary.newFile()));
        fails(IdeProjectArchive.Problem.LINK, () -> archive.readDirectory(IdeProjectArchive.source(source), new File(temporary.newFolder(), "stage")));
    }
    @Test public void crcAndTruncatedCentralDirectoriesCannotProduceAProject() throws Exception {
        File corrupt = zip("CMakeLists.txt", "project(x)");
        byte[] bytes = Files.readAllBytes(corrupt.toPath());
        for (int i = 0; i < bytes.length - 20; i++) if (bytes[i] == 0x50 && bytes[i + 1] == 0x4b && bytes[i + 2] == 1 && bytes[i + 3] == 2) {
            bytes[i + 16] ^= 1; break;
        }
        Files.write(corrupt.toPath(), bytes);
        fails(IdeProjectArchive.Problem.ARCHIVE, () -> archive.readZip(corrupt, new File(temporary.newFolder(), "stage")));
        File truncated = temporary.newFile(); Files.write(truncated.toPath(), Arrays.copyOf(bytes, bytes.length - 8));
        fails(IdeProjectArchive.Problem.ARCHIVE, () -> archive.readZip(truncated, new File(temporary.newFolder(), "stage")));
    }
    @Test public void allQuotaTypesApplyBeforeFilteringAndDeclaredSizesAreNotTrusted() throws Exception {
        File source = gradle(temporary.newFolder()); write(source, ".gradle/large", String.join("", Collections.nCopies(2048, "x")));
        IdeProjectArchive small = new IdeProjectArchive(new IdeProjectArchive.Limits(1024, 100, 40), IdeProjectArchive.NONE);
        fails(IdeProjectArchive.Problem.LIMIT, () -> small.readDirectory(IdeProjectArchive.source(source), new File(temporary.newFolder(), "stage")));
        IdeProjectArchive few = new IdeProjectArchive(new IdeProjectArchive.Limits(65536, 2, 40), IdeProjectArchive.NONE);
        fails(IdeProjectArchive.Problem.LIMIT, () -> few.readZip(zip("a", "", "b", "", "c", ""), new File(temporary.newFolder(), "stage")));
        IdeProjectArchive shallow = new IdeProjectArchive(new IdeProjectArchive.Limits(65536, 100, 2), IdeProjectArchive.NONE);
        fails(IdeProjectArchive.Problem.LIMIT, () -> shallow.readZip(zip("a/b/c", "x"), new File(temporary.newFolder(), "stage")));
        File compressed = zip("CMakeLists.txt", "project(x)", ".gradle/large", String.join("", Collections.nCopies(10000, "x")));
        assertTrue(compressed.length() < 1024);
        fails(IdeProjectArchive.Problem.LIMIT, () -> small.readZip(compressed, new File(temporary.newFolder(), "stage")));
    }
    @Test public void cancellationSourceMutationAndDestinationWriteFailureAreExplicit() throws Exception {
        File source = gradle(temporary.newFolder()); File content = write(source, "source.txt", "before");
        AtomicBoolean changed = new AtomicBoolean();
        IdeProjectArchive mutating = new IdeProjectArchive(new IdeProjectArchive.Monitor() {
            public void check() { }
            public void update(String phase, long entries, long bytes) {
                if (phase.equals("export") && changed.compareAndSet(false, true)) try { write(source, "added.txt", "new"); }
                catch (Exception error) { throw new AssertionError(error); }
            }
        });
        fails(IdeProjectArchive.Problem.CHANGED, () -> mutating.writeZip(source, temporary.newFile()));
        IdeProjectArchive cancelled = new IdeProjectArchive(new IdeProjectArchive.Monitor() {
            public void check() throws IOException { throw new IdeProjectArchive.Failure(IdeProjectArchive.Problem.CANCELLED, "cancelled"); }
            public void update(String phase, long entries, long bytes) { }
        });
        fails(IdeProjectArchive.Problem.CANCELLED, () -> cancelled.writeZip(source, temporary.newFile()));
        try {
            archive.writeDestination(content, new OutputStream() { public void write(int value) throws IOException { throw new IOException("disk full"); } });
            fail("Write failure hidden");
        } catch (IOException expected) { assertEquals("disk full", expected.getMessage()); }
    }
}
