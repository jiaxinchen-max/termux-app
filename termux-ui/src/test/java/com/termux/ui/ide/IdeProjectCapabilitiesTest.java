package com.termux.ui.ide;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import static org.junit.Assert.*;

public class IdeProjectCapabilitiesTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    @Test public void creationProfileWinsOverIncidentalGradleFiles() throws Exception {
        File root=temporary.newFolder();
        Files.write(new File(root,"CMakeLists.txt").toPath(),new byte[0]);
        Files.write(new File(root,"build.gradle").toPath(),new byte[0]);
        assertEquals(IdeProjectCapabilities.LINUX_NATIVE,IdeProjectCapabilities.read(root));
        Files.write(new File(root,IdeLinuxProject.MARKER).toPath(),"{\"version\":2,\"environment\":\"termux-native\",\"type\":\"java-console\"}".getBytes("UTF-8"));
        Files.write(new File(root,"settings.gradle").toPath(),new byte[0]);
        Files.write(new File(root,"gradlew").toPath(),new byte[0]);
        assertEquals(IdeProjectCapabilities.LINUX_JAVA,IdeProjectCapabilities.read(root));
        assertTrue(new File(root,IdeLinuxProject.MARKER).delete());
        assertEquals(IdeProjectCapabilities.ANDROID,IdeProjectCapabilities.read(root));
    }
    @Test public void jvmEnvironmentKeepsJdkAndGradleWithoutAndroidTools() {
        Map<String,String> env=new HashMap<>();
        env.put("JAVA_HOME","/jdk");env.put("GRADLE_USER_HOME","/gradle");
        env.put("ANDROID_HOME","/sdk");env.put("ANDROID_SDK_ROOT","/sdk");env.put("IDE_AAPT2","/aapt2");
        IdeProjectCapabilities.LINUX_JAVA.configureEnvironment(env);
        assertEquals(new HashSet<>(Arrays.asList("JAVA_HOME","GRADLE_USER_HOME")),env.keySet());
    }
}
