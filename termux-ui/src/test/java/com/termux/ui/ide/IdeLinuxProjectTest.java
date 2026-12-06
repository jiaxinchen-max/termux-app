package com.termux.ui.ide;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.json.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=26)
public class IdeLinuxProjectTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    File root;
    IdeLinuxProject project;
    @Before public void setup() throws Exception {
        root=temporary.newFolder("project with spaces");write(new File(root,"CMakeLists.txt"),"project(Test LANGUAGES C)\n");
        project=new IdeLinuxProject(root);
    }
    static void write(File file,String text)throws Exception {
        file.getParentFile().mkdirs();Files.write(file.toPath(),text.getBytes(StandardCharsets.UTF_8));
    }
    void targets(String... names)throws Exception {
        File reply=new File(project.build,".cmake/api/v1/reply");JSONArray refs=new JSONArray();
        for(String name:names){
            refs.put(new JSONObject().put("jsonFile",name+".json"));
            write(new File(reply,name+".json"),new JSONObject().put("name",name).put("type","EXECUTABLE")
                .put("artifacts",new JSONArray().put(new JSONObject().put("path","bin/"+name))).toString());
        }
        write(new File(reply,"model.json"),new JSONObject().put("paths",new JSONObject().put("source",root.getPath()).put("build",project.build.getPath()))
            .put("configurations",new JSONArray().put(new JSONObject().put("targets",refs))).toString());
        write(new File(reply,"index-test.json"),new JSONObject().put("objects",new JSONArray().put(new JSONObject()
            .put("kind","codemodel").put("version",new JSONObject().put("major",2)).put("jsonFile","model.json"))).toString());
    }
    @Test public void cmakeImportsDoNotCaptureExistingAndroidProjects()throws Exception {
        assertTrue(IdeLinuxProject.isLinux(root));IdeLinuxProject.validateRoot(root);
        write(new File(root,"gradlew"),"#!/bin/sh\n");write(new File(root,"settings.gradle"),"");
        assertFalse(IdeLinuxProject.isLinux(root));IdeLinuxProject.validateRoot(root);
    }
    @Test public void unsupportedEnvironmentDoesNotFallBackToAndroid()throws Exception {
        write(new File(root,IdeLinuxProject.MARKER),"{\"version\":1,\"environment\":\"ubuntu\",\"framework\":\"qt6\"}");
        assertTrue(IdeLinuxProject.isLinux(root));
        assertThrows(IOException.class,()->new IdeLinuxProject(root));
    }
    @Test public void targetsAreActualExecutablesAndRequireExplicitSelectionWhenMultiple()throws Exception {
        targets("second","first");
        assertEquals("first",project.targets().get(0).name);
        assertThrows(IOException.class,()->IdeLinuxBuild.execute(project,new File("cmake"),"build",null,c->0,()->false));
        assertEquals(new File(project.build,"bin/second"),project.requireTarget("second",false).executable);
    }
    @Test public void artifactAndReplyTraversalAreRejected()throws Exception {
        targets("app");File reply=new File(project.build,".cmake/api/v1/reply");
        write(new File(reply,"app.json"),"{\"name\":\"app\",\"type\":\"EXECUTABLE\",\"artifacts\":[{\"path\":\"../../../outside\"}]}");
        assertThrows(IOException.class,()->project.targets());
        write(new File(reply,"index-test.json"),"{\"objects\":[{\"kind\":\"codemodel\",\"version\":{\"major\":2},\"jsonFile\":\"../../outside.json\"}]}");
        assertThrows(IOException.class,()->project.targets());
    }
    @Test public void failedConfigureNeverBuildsOrRunsAnOldBinary()throws Exception {
        targets("app");List<List<String>> calls=new ArrayList<>();
        assertThrows(IOException.class,()->IdeLinuxBuild.execute(project,new File("cmake"),"run","app",command->{calls.add(command);return 1;},()->false));
        assertEquals(1,calls.size());assertEquals("-S",calls.get(0).get(1));
    }
    @Test public void deletedTargetAfterReconfigureCannotRunAnOldArtifact()throws Exception {
        targets("app");File old=new File(project.build,"bin/app");write(old,"#!/bin/sh\n");old.setExecutable(true);
        assertThrows(IOException.class,()->IdeLinuxBuild.execute(project,new File("cmake"),"run","app",command->{targets();return 0;},()->false));
        assertTrue(old.isFile());
    }
    @Test public void rebuildCleansBeforeBuildingTheSelectedTarget()throws Exception {
        targets("app");List<List<String>> calls=new ArrayList<>();
        IdeLinuxBuild.execute(project,new File("cmake"),"rebuild","app",command->{calls.add(command);return 0;},()->false);
        assertEquals(3,calls.size());assertEquals("clean",calls.get(1).get(4));assertEquals("app",calls.get(2).get(4));
        assertTrue(calls.get(0).contains(root.getPath()));
    }
    @Test public void cancellationAfterCleanPreventsTheBuildPhase()throws Exception {
        targets("app");List<List<String>> calls=new ArrayList<>();boolean[] cancelled={false};
        assertThrows(InterruptedException.class,()->IdeLinuxBuild.execute(project,new File("cmake"),"rebuild","app",command->{
            calls.add(command);if(calls.size()==2)cancelled[0]=true;return 0;
        },()->cancelled[0]));assertEquals(2,calls.size());
    }
    @Test public void successfulExitWithoutAnExecutableCannotLaunch()throws Exception {
        targets("app");assertThrows(IOException.class,()->IdeLinuxBuild.execute(project,new File("cmake"),"run","app",c->0,()->false));
    }
    @Test public void symlinkBuildDirectoryCannotEscapeProject()throws Exception {
        File outside=temporary.newFolder("outside");new File(root,"build").mkdir();
        Files.createSymbolicLink(new File(root,"build/termux-native").toPath(),outside.toPath());
        assertThrows(IOException.class,()->new IdeLinuxProject(root));
    }
}
