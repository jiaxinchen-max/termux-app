package com.termux.ui.files;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class PrivateTreeDeletionTest {
    @org.junit.Before public void permissionAdapter() { com.termux.ui.files.HostDirectoryPermissions.install(); }
    @org.junit.After public void resetPermissionAdapter() { com.termux.ui.files.HostDirectoryPermissions.reset(); }
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private void file(File target) throws Exception {
        target.getParentFile().mkdirs(); Files.write(target.toPath(), new byte[]{1});
    }
    @Test public void deletesRealUnreadableAndUnsearchableOwnedDirectories() throws Exception {
        File root = temp.newFolder(), selected = new File(root, "payload");
        File child = new File(selected, "locked/deeper/file"); file(child);
        File locked = selected.toPath().resolve("locked").toFile();
        Files.setPosixFilePermissions(locked.toPath(), PosixFilePermissions.fromString("---------"));
        assertNull("test must exercise real access denial", locked.listFiles());
        PrivateTreeDeletion.delete(root, selected, "test");
        assertFalse(selected.exists());
        PrivateTreeDeletion.delete(root, selected, "test");
    }
    @Test public void neverFollowsNestedOrDanglingLinksOrParentAliases() throws Exception {
        File root = temp.newFolder(), selected = new File(root, "payload");
        File outside = temp.newFolder(), keep = new File(outside, "keep"); file(keep);
        selected.mkdirs();
        Files.createSymbolicLink(new File(selected, "outside").toPath(), outside.toPath());
        Files.createSymbolicLink(new File(selected, "dangling").toPath(), new File(outside, "absent").toPath());
        PrivateTreeDeletion.delete(root, selected, "test");
        assertTrue(keep.isFile()); assertFalse(selected.exists());
        Files.createSymbolicLink(new File(root, "alias").toPath(), outside.toPath());
        try { PrivateTreeDeletion.delete(root, new File(root, "alias/keep"), "test"); fail(); }
        catch (IOException expected) { assertTrue(expected.getMessage().contains("path_escape")); }
        assertTrue(keep.isFile());
    }
    @Test public void deniedParentFailsInsteadOfPretendingTargetWasDeleted() throws Exception {
        File root = temp.newFolder(), parent = new File(root, "parent"), selected = new File(parent, "payload");
        file(selected);
        Files.setPosixFilePermissions(parent.toPath(), PosixFilePermissions.fromString("r-x------"));
        try {
            try { PrivateTreeDeletion.delete(root, selected, "test"); fail(); }
            catch (IOException expected) {
                assertEquals("test_delete_failed", expected.getMessage());
                assertTrue(expected.getCause() instanceof AccessDeniedException); assertTrue(selected.exists());
            }
            assertEquals("r-x------", PosixFilePermissions.toString(Files.getPosixFilePermissions(parent.toPath())));
        } finally { Files.setPosixFilePermissions(parent.toPath(), PosixFilePermissions.fromString("rwx------")); }
        PrivateTreeDeletion.delete(root, selected, "test"); assertFalse(selected.exists());
    }
    @Test public void pathsOutsideBoundaryAreRejected() throws Exception {
        File root = temp.newFolder(), outside = temp.newFile();
        try { PrivateTreeDeletion.delete(root, outside, "test"); fail(); }
        catch (IOException expected) { assertEquals("test_path_escape", expected.getMessage()); }
        assertTrue(outside.isFile());
    }
}
