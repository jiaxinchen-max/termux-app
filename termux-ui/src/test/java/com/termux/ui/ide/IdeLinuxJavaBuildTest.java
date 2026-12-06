package com.termux.ui.ide;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=26)
public class IdeLinuxJavaBuildTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private IdeLinuxProject project()throws Exception {
        return new IdeLinuxProject(IdeLinuxTemplate.create(new IdeWorkspace(temp.newFolder()),"Java with spaces","java-console",
            path->org.robolectric.RuntimeEnvironment.getApplication().getAssets().open(path)));
    }
    @Test public void javaTemplateUsesCoreGradleAndIsRecognizedWithoutCmakeOrAndroid()throws Exception {
        IdeLinuxProject project=project();assertTrue(IdeLinuxProject.isLinux(project.root));IdeLinuxProject.validateRoot(project.root);
        assertEquals(IdeLinuxProfile.JAVA,project.profile);assertFalse(new File(project.root,"CMakeLists.txt").exists());
        String script=new String(Files.readAllBytes(new File(project.root,"build.gradle").toPath()),java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(script.contains("id 'application'"));assertFalse(script.contains("android"));
        assertEquals("application",project.targets().get(0).name);
    }
    @Test public void buildFailureCannotLaunchAnExistingDistribution()throws Exception {
        IdeLinuxProject project=project();File script=project.targets().get(0).executable;script.getParentFile().mkdirs();Files.write(script.toPath(),new byte[]{1});script.setExecutable(true);
        List<List<String>> calls=new ArrayList<>();
        assertThrows(IOException.class,()->IdeLinuxJavaBuild.execute(project,new File("bash"),null,Collections.emptyList(),"run",c->{calls.add(c);return 1;},()->false));
        assertEquals(1,calls.size());assertTrue(calls.get(0).contains("installDist"));assertFalse(calls.get(0).contains(script.getPath()));
    }
    @Test public void rebuildRunsOrderedCoreTasksAndRespectsCancellation()throws Exception {
        IdeLinuxProject project=project();List<List<String>> calls=new ArrayList<>();
        IdeLinuxJavaBuild.execute(project,new File("bash"),null,Arrays.asList("--offline"),"rebuild",c->{calls.add(c);return 0;},()->false);
        assertEquals(1,calls.size());List<String> command=calls.get(0);
        assertTrue(command.indexOf("clean")<command.indexOf("build"));assertTrue(command.contains("--no-daemon"));assertTrue(command.contains("--offline"));
        assertThrows(InterruptedException.class,()->IdeLinuxJavaBuild.execute(project,new File("bash"),null,Collections.emptyList(),"run",c->{throw new AssertionError();},()->true));
    }
    @Test public void successfulTaskMustPublishExpectedBoundedDistribution()throws Exception {
        IdeLinuxProject project=project();
        assertThrows(IOException.class,()->IdeLinuxJavaBuild.execute(project,new File("bash"),null,Collections.emptyList(),"run",c->0,()->false));
        File expected=project.targets().get(0).executable;expected.getParentFile().mkdirs();Files.createSymbolicLink(expected.toPath(),temp.newFile().toPath());
        assertThrows(IOException.class,()->project.targets());
    }
    @Test public void v2ConfigurationIsStrictAndDoesNotFallBackToAndroid()throws Exception {
        IdeLinuxProject project=project();File marker=new File(project.root,IdeLinuxProject.MARKER);
        for(String type:Arrays.asList("unknown","../gtk3")) {
            Files.write(marker.toPath(),("{\"version\":2,\"environment\":\"termux-native\",\"type\":\""+type+"\"}").getBytes());
            assertTrue(IdeLinuxProject.isLinux(project.root));assertThrows(IOException.class,()->IdeLinuxProject.validateRoot(project.root));
        }
    }
    @Test public void incompatibleJdkIsRejectedBeforeStartingGradle()throws Exception {
        File home=temp.newFolder(),bin=new File(home,"bin");bin.mkdir();
        for(String name:Arrays.asList("java","javac")){File executable=new File(bin,name);Files.write(executable.toPath(),new byte[]{1});executable.setExecutable(true);}
        File release=new File(home,"release");
        for(String version:Arrays.asList("17.0.21","21.0.8")){Files.write(release.toPath(),("JAVA_VERSION=\""+version+"\"\n").getBytes());IdeLinuxJavaBuild.requireJdk(home);}
        for(String version:Arrays.asList("11.0.1","22.0.1")){Files.write(release.toPath(),("JAVA_VERSION=\""+version+"\"\n").getBytes());assertThrows(IOException.class,()->IdeLinuxJavaBuild.requireJdk(home));}
    }
    @Test public void cppCmdHasIndependentTypeAndLanguage()throws Exception {
        File root=IdeLinuxTemplate.create(new IdeWorkspace(temp.newFolder()),"CPP","cpp-console",path->org.robolectric.RuntimeEnvironment.getApplication().getAssets().open(path));
        IdeLinuxProject project=new IdeLinuxProject(root);assertEquals(IdeLinuxProfile.CPP,project.profile);assertFalse(project.profile.graphics);
        assertTrue(new File(root,"main.cpp").isFile());assertFalse(new File(root,"main.c").exists());
    }
}
