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
public class IdeLinuxTemplateTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    @Test public void bothOfflineTemplatesPublishWithoutAndroidOrGradle()throws Exception {
        IdeWorkspace workspace=new IdeWorkspace(temporary.newFolder("projects"));
        for(String framework:Arrays.asList("gtk3","qt6")){
            File root=IdeLinuxTemplate.create(workspace,framework+" project",framework,path->getClass().getClassLoader().getResourceAsStream(path));
            assertTrue(new File(root,"main.ui").isFile());
            IdeLinuxUiDocument ui=new IdeLinuxUiDocument(new String(Files.readAllBytes(new File(root,"main.ui").toPath()),java.nio.charset.StandardCharsets.UTF_8));
            assertEquals(4,ui.items().size());assertEquals("button",ui.name("0/1"));
            if(framework.equals("gtk3"))assertTrue(new File(root,"resources.xml").isFile());
            assertTrue(new File(root,"CMakeLists.txt").isFile());assertFalse(new File(root,"gradlew").exists());
            assertEquals(framework,new IdeLinuxProject(root).framework);
            assertTrue(new File(root,framework.equals("gtk3")?"main.c":"main.cpp").isFile());
            byte[] original=Files.readAllBytes(new File(root,"CMakeLists.txt").toPath());
            assertThrows(IOException.class,()->IdeLinuxTemplate.create(workspace,root.getName(),framework,path->{throw new IOException();}));
            assertArrayEquals(original,Files.readAllBytes(new File(root,"CMakeLists.txt").toPath()));
        }
        assertEquals(2,workspace.projects().size());
    }
    @Test public void consoleTemplateHasInputAndOutputWithoutGuiDependencies()throws Exception {
        IdeWorkspace workspace=new IdeWorkspace(temporary.newFolder("projects"));
        File root=IdeLinuxTemplate.create(workspace,"Console project","console",path->getClass().getClassLoader().getResourceAsStream(path));
        assertEquals("console",new IdeLinuxProject(root).framework);assertFalse(new File(root,"main.ui").exists());
        String source=new String(Files.readAllBytes(new File(root,"main.c").toPath()),java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(source.contains("fgets("));
        String cmake=new String(Files.readAllBytes(new File(root,"CMakeLists.txt").toPath()),java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(cmake.contains("add_executable(hello main.c)"));assertFalse(cmake.contains("find_package"));
    }
    @Test public void windowsTemplatePublishesItsOwnProjectKindAndOutputDirectory() throws Exception {
        IdeWorkspace workspace = new IdeWorkspace(temporary.newFolder("projects"));
        File root = IdeLinuxTemplate.create(workspace, "Windows app", IdeLinuxProfile.WINDOWS.type,
            path -> getClass().getClassLoader().getResourceAsStream(path));
        IdeLinuxProject.validateRoot(root);
        assertEquals(IdeProjectCapabilities.WINDOWS_NATIVE, IdeProjectCapabilities.read(root));
        assertTrue(IdeLinuxProject.isNative(root));
        assertFalse(IdeLinuxProject.isLinux(root));
        assertFalse(new File(root, IdeLinuxProject.MARKER).exists());
        IdeLinuxProject project = new IdeLinuxProject(root);
        assertEquals(IdeLinuxProfile.WINDOWS, project.profile);
        assertEquals(new File(root, "build/windows-x64"), project.build);
        assertTrue(new File(root, "cmake/windows-x64.cmake").isFile());
        assertTrue(new File(root, "main.cpp").isFile());
        assertThrows(IOException.class, () -> IdeLinuxBuild.execute(project, new File("/cmake"),
            "run", null, command -> { throw new AssertionError("Windows target reached the native runner"); }, () -> false));
    }
    @Test public void failedRecipePublishesNothingAndCleansStaging()throws Exception {
        IdeWorkspace workspace=new IdeWorkspace(temporary.newFolder("projects"));
        assertThrows(IOException.class,()->IdeLinuxTemplate.create(workspace,"Broken","gtk3",path->{throw new IOException("missing asset");}));
        assertEquals(0,workspace.root.list().length);
        assertThrows(IOException.class,()->IdeLinuxTemplate.create(workspace,"../escape","qt6",path->{throw new AssertionError();}));
    }
}
