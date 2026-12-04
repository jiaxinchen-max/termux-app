package com.termux.ui.ide;

import org.json.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static com.termux.ui.ide.IdeGradleBuildPlan.Action.*;
import static org.junit.Assert.*;

/** Executes the production plan using a real offline Gradle multi-module fixture. */
public class IdeGradleBuildIntegrationTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private String output;
    private File project, script;
    private int gradle(List<String> tasks) throws Exception {
        List<String> command = new ArrayList<>(Arrays.asList("bash", script.getPath(), "gradle-batch"));
        command.addAll(tasks); command.add("--offline");
        File log = temp.newFile();
        ProcessBuilder builder = new ProcessBuilder(command).directory(project).redirectErrorStream(true).redirectOutput(log);
        builder.environment().put("JAVA_HOME", System.getProperty("java.home"));
        builder.environment().put("IDE_AAPT2", "/unused-in-base-plugin-fixture/aapt2");
        builder.environment().put("IDE_GRADLE_INSTALLATION", System.getProperty("ide.tooling.gradle"));
        Process process = builder.start();
        if (!process.waitFor(60, TimeUnit.SECONDS)) { process.destroyForcibly(); fail("Gradle fixture timeout"); }
        output = new String(Files.readAllBytes(log.toPath()), StandardCharsets.UTF_8);
        System.out.println(tasks + "\n" + output);
        return process.exitValue();
    }
    private void write(String name, String text) throws Exception {
        Path target = new File(project, name).toPath(); Files.createDirectories(target.getParent());
        Files.write(target, text.getBytes(StandardCharsets.UTF_8));
    }
    @Test(timeout=240000) public void realGradlePreservesIncrementalOutputsAndRebuildsOnlySelectedModule() throws Exception {
        project = temp.newFolder("project with spaces");
        script = temp.newFile("toolchain.sh");
        try (InputStream source = getClass().getClassLoader().getResourceAsStream("ide/toolchain.sh")) {
            Files.copy(source, script.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        write("settings.gradle", "rootProject.name='actions'\ninclude ':app', ':lib'\n");
        write("gradle.properties", "org.gradle.jvmargs=-Xmx256m\n");
        write("build.gradle", "subprojects {\n"
            + " apply plugin: 'base'\n"
            + " tasks.register('compileMarker') { outputs.file(layout.buildDirectory.file('marker.txt')); doLast { def f=layout.buildDirectory.file('marker.txt').get().asFile; f.parentFile.mkdirs(); f.text=path } }\n"
            + " tasks.named('assemble') { dependsOn tasks.named('compileMarker') }\n"
            + " tasks.named('check') { doLast { rootProject.file('checks.txt') << path + '\\n' } }\n"
            + "}\n");
        IdeGradleBuildPlan targets = new IdeGradleBuildPlan(IdeGradleBuildPlanTest.model(
            IdeGradleBuildPlanTest.module(":app", false, "clean", "assemble", "build"),
            IdeGradleBuildPlanTest.module(":lib", false, "clean", "assemble", "build")));
        assertEquals(0, targets.plan(MAKE, null).execute(this::gradle, () -> false));
        File library = new File(project, "lib/build/marker.txt");
        long libraryStamp = library.lastModified(); assertTrue(library.isFile());
        assertEquals(0, targets.plan(MAKE, null).execute(this::gradle, () -> false));
        assertTrue(output, output.contains(":app:compileMarker UP-TO-DATE"));
        assertTrue(output, output.contains(":lib:compileMarker UP-TO-DATE"));
        assertFalse(new File(project, "checks.txt").exists());
        assertEquals(0, targets.plan(REBUILD, ":app").execute(this::gradle, () -> false));
        assertTrue(new File(project, "app/build/marker.txt").isFile());
        assertEquals(libraryStamp, library.lastModified());
        assertEquals(Collections.singletonList(":app:check"), Files.readAllLines(new File(project, "checks.txt").toPath()));
        assertFalse(output, output.contains(":app:compileMarker UP-TO-DATE"));
        assertFalse(output, output.contains(":lib:compileMarker"));
    }
}
