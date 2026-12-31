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
    @Test public void windowsTargetSelectsTheExecutableAlongsideItsPdb() throws Exception {
        write(new File(root, IdeLinuxProject.WINDOWS_MARKER), "{\"version\":1,\"type\":\"windows-x64\"}");
        project = new IdeLinuxProject(root);
        targets("Win32App");
        File target = new File(project.build, ".cmake/api/v1/reply/Win32App.json");
        JSONObject metadata = new JSONObject(IdeLinuxProject.read(target, 4096));
        metadata.put("artifacts", new JSONArray()
            .put(new JSONObject().put("path", "Win32App.exe"))
            .put(new JSONObject().put("path", "Win32App.pdb")));
        write(target, metadata.toString());
        assertEquals(new File(project.build, "Win32App.exe"), project.requireTarget("Win32App", false).executable);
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
        assertTrue(calls.get(0).contains(project.root.getPath()));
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
    @Test public void freshImportConfiguresAndAutomaticallyBuildsItsOnlyTarget()throws Exception {
        assertFalse(project.build.exists()); List<List<String>> calls=new ArrayList<>(); List<String> observed=new ArrayList<>();
        IdeLinuxProject.Target built=IdeLinuxBuild.execute(project,new File("cmake"),"build",null,command->{
            calls.add(command);if(command.contains("-S"))targets("app");return 0;
        },()->false,new IdeLinuxBuild.Observer(){
            public void configured(List<IdeLinuxProject.Target> candidates){observed.add("count="+candidates.size());}
            public void selected(IdeLinuxProject.Target target){observed.add(target.name);}
        });
        assertEquals("app",built.name);assertEquals(2,calls.size());
        assertEquals("app",calls.get(1).get(4));assertEquals(Arrays.asList("count=1","app"),observed);
    }
    @Test public void multipleTargetsReturnSelectionResultWithoutBuildingAnyCandidate()throws Exception {
        targets("app","test_app");List<List<String>> calls=new ArrayList<>();
        IdeLinuxProject.TargetException error=assertThrows(IdeLinuxProject.TargetException.class,()->
            IdeLinuxBuild.execute(project,new File("cmake"),"run",null,c->{calls.add(c);return 0;},()->false));
        assertEquals(IdeLinuxProject.TargetProblem.SELECTION_REQUIRED,error.problem);assertEquals(1,calls.size());
        assertEquals("cmake_selection_required",error.code());
    }
    @Test public void noExecutableTargetsAndInvalidNamesAreDifferentFailures()throws Exception {
        targets();
        IdeLinuxProject.TargetException empty=assertThrows(IdeLinuxProject.TargetException.class,()->
            IdeLinuxBuild.execute(project,new File("cmake"),"run",null,c->0,()->false));
        assertEquals(IdeLinuxProject.TargetProblem.NO_EXECUTABLES,empty.problem);
        targets("app");
        IdeLinuxProject.TargetException invalid=assertThrows(IdeLinuxProject.TargetException.class,()->
            IdeLinuxBuild.execute(project,new File("cmake"),"run","../app",c->0,()->false));
        assertEquals(IdeLinuxProject.TargetProblem.INVALID_NAME,invalid.problem);
    }
    @Test public void missingExplicitTargetNeverFallsBackToTheOnlyRemainingProgram()throws Exception {
        targets("other");List<List<String>> calls=new ArrayList<>();
        IdeLinuxProject.TargetException error=assertThrows(IdeLinuxProject.TargetException.class,()->
            IdeLinuxBuild.execute(project,new File("cmake"),"run","removed",c->{calls.add(c);return 0;},()->false));
        assertEquals(IdeLinuxProject.TargetProblem.TARGET_CHANGED,error.problem);assertEquals(1,calls.size());
    }
    @Test public void successfulConfigureWithoutFileApiIsAModelFailure()throws Exception {
        IdeLinuxProject.TargetException error=assertThrows(IdeLinuxProject.TargetException.class,()->
            IdeLinuxBuild.execute(project,new File("cmake"),"run",null,c->0,()->false));
        assertEquals(IdeLinuxProject.TargetProblem.MODEL_INVALID,error.problem);
    }
    @Test public void explicitConfigurePublishesCandidatesWithoutRequiringSelection()throws Exception {
        targets("one","two");List<String> observed=new ArrayList<>();
        assertNull(IdeLinuxBuild.execute(project,new File("cmake"),"configure",null,c->0,()->false,new IdeLinuxBuild.Observer(){
            public void configured(List<IdeLinuxProject.Target> choices){for(IdeLinuxProject.Target t:choices)observed.add(t.name);}
            public void selected(IdeLinuxProject.Target t){fail("Configure must not select a program");}
        }));
        assertEquals(Arrays.asList("one","two"),observed);
    }
    @Test public void cancellationAfterPublishingCandidatesPreventsBuild()throws Exception {
        targets("app");List<List<String>> calls=new ArrayList<>();boolean[] cancelled={false};
        assertThrows(InterruptedException.class,()->IdeLinuxBuild.execute(project,new File("cmake"),"run",null,
            c->{calls.add(c);return 0;},()->cancelled[0],new IdeLinuxBuild.Observer(){
                public void configured(List<IdeLinuxProject.Target> choices){cancelled[0]=true;}
                public void selected(IdeLinuxProject.Target t){fail("Cancelled selection");}
            }));
        assertEquals(1,calls.size());
    }
    @Test public void malformedModelPreservesUnderlyingReasonWithoutRunning()throws Exception {
        targets("app");File reply=new File(project.build,".cmake/api/v1/reply");
        write(new File(reply,"model.json"),"{}");
        IdeLinuxProject.TargetException error=assertThrows(IdeLinuxProject.TargetException.class,()->project.targets());
        assertEquals(IdeLinuxProject.TargetProblem.MODEL_INVALID,error.problem);assertNotNull(error.getCause());
    }
    @Test public void emptyNameInCmakeModelIsAnInvalidNameRatherThanARequestForUserSelection()throws Exception {
        targets("");List<List<String>> calls=new ArrayList<>();
        IdeLinuxProject.TargetException error=assertThrows(IdeLinuxProject.TargetException.class,()->
            IdeLinuxBuild.execute(project,new File("cmake"),"run",null,c->{calls.add(c);return 0;},()->false));
        assertEquals(IdeLinuxProject.TargetProblem.INVALID_NAME,error.problem);assertEquals(1,calls.size());
    }
}
