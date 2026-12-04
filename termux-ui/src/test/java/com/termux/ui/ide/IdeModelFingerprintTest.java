package com.termux.ui.ide;

import java.io.*;
import java.nio.file.*;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class IdeModelFingerprintTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private void write(File root, String path, String value) throws Exception {
        File file = new File(root, path); file.getParentFile().mkdirs();
        Files.write(file.toPath(), value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }
    @Test public void contentChangesAreDetectedEvenWhenLengthAndTimestampArePreserved() throws Exception {
        File project = temporary.newFolder(); write(project, "build.gradle", "plugins{}\n");
        File script = new File(project, "build.gradle"); long timestamp = script.lastModified();
        String before = IdeModelFingerprint.capture(project);
        write(project, "build.gradle", "// edit  \n"); assertTrue(script.setLastModified(timestamp));
        assertNotEquals(before, IdeModelFingerprint.capture(project));
    }
    @Test public void wrappersCatalogsAndConventionSourcesInvalidateButBuildOutputsAndSourceEditsDoNot() throws Exception {
        File project = temporary.newFolder(); write(project, "app/build.gradle", "plugins {}\n");
        write(project, "app/src/main/java/build/Build.java", "class Build {}\n");
        String before = IdeModelFingerprint.capture(project);
        write(project, "app/build/generated/source/Generated.java", "class Generated {}\n");
        write(project, ".gradle/local.properties", "cache=1\n");
        write(project, "app/src/main/java/build/Build.java", "class Build {int x;}\n");
        assertEquals(before, IdeModelFingerprint.capture(project));
        for (String path : new String[] {"gradle/libs.versions.toml", "gradle/wrapper/gradle-wrapper.properties",
                "buildSrc/src/main/kotlin/Plugin.kt", "build-logic/src/main/java/Plugin.java", "local.properties"}) {
            String current = IdeModelFingerprint.capture(project);
            write(project, path, "changed\n");
            assertNotEquals(path, current, IdeModelFingerprint.capture(project));
        }
        String current = IdeModelFingerprint.capture(project);
        assertTrue(new File(project, "gradle/libs.versions.toml").delete());
        assertNotEquals(current, IdeModelFingerprint.capture(project));
    }
    @Test public void linkedInputsAreRejectedAndCancellationStopsTraversal() throws Exception {
        File project = temporary.newFolder(), external = temporary.newFile();
        Files.createSymbolicLink(new File(project, "build.gradle").toPath(), external.toPath());
        try { IdeModelFingerprint.capture(project); fail(); } catch (IOException expected) { }
        assertTrue(new File(project, "build.gradle").delete());
        Thread.currentThread().interrupt();
        try { IdeModelFingerprint.capture(project); fail(); } catch (InterruptedIOException expected) { }
        finally { Thread.interrupted(); }
    }
}
