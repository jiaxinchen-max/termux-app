package com.termux.ui.ide;

import android.content.Context;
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
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 26)
public class IdeRecentProjectsTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private Context context;
    private IdeWorkspace workspace;
    private IdeRecentProjects recent;

    @Before public void prepare() throws Exception {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("termux_ide_recent_projects", 0).edit().clear().commit();
        context.getSharedPreferences("termux_ide", 0).edit().clear().commit();
        workspace = new IdeWorkspace(temporary.newFolder("projects"));
        recent = new IdeRecentProjects(context, workspace);
    }

    private File project(String name) throws Exception {
        File project = workspace.project(name);
        assertTrue(project.mkdir());
        workspace.write(new File(project, "source.txt"), "source " + name);
        return project;
    }

    @Test public void removedRegistrationSurvivesReloadWithoutChangingFilesOrOtherHistory() throws Exception {
        File one = project("one"), two = project("two");
        byte[] original = Files.readAllBytes(new File(one, "source.txt").toPath());
        context.getSharedPreferences("termux_ide_recent_projects", 0).edit()
            .putLong(one.getPath(), 20).putLong(two.getPath(), 10).commit();
        assertEquals(Arrays.asList(one, two), recent.projects(false));

        recent.remove(one);
        IdeRecentProjects reloaded = new IdeRecentProjects(context, new IdeWorkspace(workspace.root));
        assertEquals(Collections.singletonList(two), reloaded.projects(false));
        assertTrue(reloaded.projects(true).contains(one));
        assertArrayEquals(original, Files.readAllBytes(new File(one, "source.txt").toPath()));
        assertFalse(context.getSharedPreferences("termux_ide_recent_projects", 0).contains(one.getPath()));
        assertEquals(10, context.getSharedPreferences("termux_ide_recent_projects", 0).getLong(two.getPath(), 0));
    }

    @Test public void removedProjectIsExcludedFromAutomaticReopenButExplicitOpenRestoresItInPlace() throws Exception {
        File one = project("one");
        recent.opened(one);
        IdeProjectStartup.save(context, true, false);
        assertEquals(one, IdeProjectStartup.load(context).lastOpened(context, recent.projects(false)));
        recent.remove(one);
        assertNull(IdeProjectStartup.load(context).lastOpened(context, recent.projects(false)));

        recent.opened(recent.projects(true).get(0));
        assertEquals(Collections.singletonList(one), new IdeRecentProjects(context, workspace).projects(false));
        assertEquals(one, IdeProjectStartup.load(context).lastOpened(context, recent.projects(false)));
        assertEquals("source one", new String(Files.readAllBytes(new File(one, "source.txt").toPath()), StandardCharsets.UTF_8));
        assertEquals(1, workspace.root.listFiles().length);
    }

    @Test public void successfulNewProjectAtAnOldPathIsVisibleOnceOpened() throws Exception {
        File one = project("one");
        recent.remove(one);
        workspace.deleteProject(one);
        File replacement = project("one");
        recent.opened(replacement);
        assertEquals(Collections.singletonList(replacement), recent.projects(false));
    }

    @Test public void activeTaskGuardPreventsPhysicalDeletionAndKeepsRegistration() throws Exception {
        File one = project("one"); recent.opened(one);
        try {
            recent.delete(one, () -> { throw new IOException("Active task"); });
            fail();
        } catch (IOException expected) { assertEquals("Active task", expected.getMessage()); }
        assertTrue(new File(one, "source.txt").isFile());
        assertEquals(Collections.singletonList(one), recent.projects(false));
    }

    @Test public void physicalDeletionCleansRegistrationWithoutFollowingLinks() throws Exception {
        File one = project("one"), two = project("two");
        File outside = temporary.newFile("keep");
        Files.createSymbolicLink(new File(one, "outside").toPath(), outside.toPath());
        Files.createSymbolicLink(new File(one, "other").toPath(), two.toPath());
        recent.opened(one); recent.remove(one);
        recent.delete(one, () -> {});
        assertFalse(one.exists());
        assertTrue(outside.isFile());
        assertTrue(new File(two, "source.txt").isFile());
        assertEquals(Collections.singletonList(two), recent.projects(true));
        assertFalse(context.getSharedPreferences("termux_ide_recent_projects", 0).contains("removed:" + one.getPath()));
    }

    @Test public void invalidTargetsCannotBeRemovedOrDeleted() throws Exception {
        File one = project("one");
        File alias = new File(workspace.root, "alias");
        Files.createSymbolicLink(alias.toPath(), one.toPath());
        for (File target : Arrays.asList(workspace.root, temporary.getRoot(), new File(one, "source.txt"), alias)) {
            try { recent.remove(target); fail("removed " + target); } catch (IOException expected) { }
            try { recent.delete(target, () -> {}); fail("deleted " + target); } catch (IOException expected) { }
        }
        assertTrue(new File(one, "source.txt").isFile());
    }
}
