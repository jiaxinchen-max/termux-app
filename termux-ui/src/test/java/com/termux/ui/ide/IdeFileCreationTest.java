package com.termux.ui.ide;

import static com.termux.ui.ide.IdeFileCreation.Kind.*;
import static org.junit.Assert.*;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class IdeFileCreationTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private IdeWorkspace workspace;
    private File project, java, resources;

    @Before public void fixture() throws IOException {
        workspace = new IdeWorkspace(temporary.newFolder("workspace"));
        project = workspace.project("demo");
        java = new File(project, "app/src/debug/java/dev/demo");
        resources = new File(project, "app/src/debug/res");
        assertTrue(java.mkdirs());
        assertTrue(resources.mkdir());
    }

    @Test public void createsUpstreamJavaKindsInTheChosenPackageAndSourceSet() throws IOException {
        assertEquals(Arrays.asList(CLASS, INTERFACE, ENUM, ACTIVITY, EMPTY), IdeFileCreation.choices(project, java));
        assertEquals("package dev.demo;\n\npublic class Example {\n}\n", text(create(java, CLASS, "Example.java", false)));
        assertTrue(text(create(java, INTERFACE, "Callback", false)).contains("public interface Callback"));
        assertTrue(text(create(java, ENUM, "Status", false)).contains("\tENUM_DECLARED"));
        assertTrue(text(create(java, ACTIVITY, "DemoActivity", true)).contains("\t\tsuper.onCreate(savedInstanceState);"));
        assertEquals("templates/xml/layout.xml", text(new File(resources, "layout/activity_demo.xml")));
        assertFalse(new File(project, "app/src/main/res").exists());
    }

    @Test public void resourcesFollowTheSelectedTypeAndPreserveQualifiers() throws IOException {
        assertEquals(Arrays.asList(LAYOUT, MENU, DRAWABLE, EMPTY), IdeFileCreation.choices(project, resources));
        File menu = create(resources, MENU, "actions", false);
        assertEquals(new File(resources, "menu/actions.xml"), menu);
        assertEquals("templates/xml/menu.xml", text(menu));
        File landscape = new File(resources, "layout-land");
        assertTrue(landscape.mkdir());
        assertEquals(Arrays.asList(LAYOUT, EMPTY), IdeFileCreation.choices(project, landscape));
        assertEquals(new File(landscape, "home.xml"), create(landscape, LAYOUT, "home.xml", false));
        assertThrows(IOException.class, () -> create(landscape, DRAWABLE, "wrong", false));
        assertThrows(IOException.class, () -> create(resources, LAYOUT, "Invalid_Name", false));
    }

    @Test public void collisionsAndBrokenLinksPreserveExistingContent() throws IOException {
        File layout = new File(resources, "layout/activity_demo.xml");
        workspace.write(layout, "keep");
        assertThrows(IOException.class, () -> create(java, ACTIVITY, "DemoActivity", true));
        assertFalse(new File(java, "DemoActivity.java").exists());
        assertEquals("keep", text(layout));
        assertThrows(IOException.class, () -> create(java, CLASS, "record", false));
        String openPath = new File(java, "Held.java").getPath();
        assertThrows(IOException.class, () -> IdeFileCreation.create(workspace, project, java, CLASS, "Held", false,
            "\t", Collections.singleton(openPath), asset -> asset));
        File link = new File(project, "dangling");
        Files.createSymbolicLink(link.toPath(), new File(project, "missing").toPath());
        assertThrows(IOException.class, () -> create(project, EMPTY, "dangling/child", false));
        assertTrue(Files.isSymbolicLink(link.toPath()));
        assertThrows(IOException.class, () -> create(project, EMPTY, "../escape", false));
    }

    @Test public void partialActivityCreationRollsBackWhenLayoutParentIsNotADirectory() throws IOException {
        File blocker = new File(resources, "layout");
        workspace.write(blocker, "keep");
        assertThrows(IOException.class, () -> create(java, ACTIVITY, "DemoActivity", true));
        assertFalse(new File(java, "DemoActivity.java").exists());
        assertEquals("keep", text(blocker));
        assertTrue(create(project, FOLDER, "nested/path", false).isDirectory());
        assertEquals("", text(create(project, EMPTY, "nested/path/note.txt", false)));
    }

    private File create(File directory, IdeFileCreation.Kind kind, String name, boolean layout) throws IOException {
        return IdeFileCreation.create(workspace, project, directory, kind, name, layout, "\t", Collections.emptySet(), asset -> asset);
    }

    private static String text(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }
}
