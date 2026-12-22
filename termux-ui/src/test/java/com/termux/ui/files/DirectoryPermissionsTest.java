package com.termux.ui.files;

import android.os.ParcelFileDescriptor;
import android.system.*;
import java.io.*;
import java.nio.file.Paths;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.*;
import org.robolectric.shadow.api.Shadow;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, shadows = {DirectoryPermissionsTest.Syscalls.class, DirectoryPermissionsTest.Handles.class})
public class DirectoryPermissionsTest {
    @Before public void reset() {
        com.termux.ui.diagnostics.DiagnosticOs.configure();
        org.robolectric.util.ReflectionHelpers.setStaticField(OsConstants.class, "O_CLOEXEC", 0x80000);
        Syscalls.owner = 1001; Syscalls.inodeChanged = false; Syscalls.link = false;
        Syscalls.deny = false; Syscalls.opens = Syscalls.closes = Handles.closed = 0;
        Syscalls.chmodPath = null;
    }
    @Implements(Os.class) public static class Syscalls {
        static int owner, opens, closes, flags, chmodMode;
        static boolean inodeChanged, link, deny;
        static String chmodPath;
        @Implementation protected static int getuid() { return 1001; }
        static StructStat stat(long inode, int mode) {
            return new StructStat(1, inode, mode, 1, owner, 1001, 0, 0, 0, 0, 0, 0, 0);
        }
        @Implementation protected static StructStat lstat(String path) { return stat(7, OsConstants.S_IFDIR | 0050); }
        @Implementation protected static FileDescriptor open(String path, int value, int mode) {
            assertEquals("/private/locked", path); flags = value; opens++; return new FileDescriptor();
        }
        @Implementation protected static StructStat fstat(FileDescriptor fd) {
            return stat(inodeChanged ? 8 : 7, link ? OsConstants.S_IFLNK : OsConstants.S_IFDIR | 0050);
        }
        @Implementation protected static void chmod(String path, int mode) throws ErrnoException {
            if (deny) throw new ErrnoException("chmod", 13);
            chmodPath = path; chmodMode = mode;
        }
        @Implementation protected static void close(FileDescriptor fd) { closes++; }
    }
    @Implements(ParcelFileDescriptor.class) public static class Handles {
        static int closed;
        @Implementation protected static ParcelFileDescriptor dup(FileDescriptor fd) {
            return Shadow.newInstanceOf(ParcelFileDescriptor.class);
        }
        @Implementation protected int getFd() { return 42; }
        @Implementation protected void close() { closed++; }
    }
    @Test public void repairsHeldInodeOnlyAndPreservesGroupBits() throws Exception {
        DirectoryPermissions.repair.apply(Paths.get("/private/locked"));
        assertEquals("/proc/self/fd/42", Syscalls.chmodPath);
        assertEquals(0750, Syscalls.chmodMode);
        assertEquals(0x200000 | OsConstants.O_NOFOLLOW | OsConstants.O_CLOEXEC, Syscalls.flags);
        assertEquals(1, Syscalls.closes); assertEquals(1, Handles.closed);
    }
    @Test public void replacedDirectoryOrSymlinkNeverGetsChmod() throws Exception {
        for (boolean link : new boolean[]{false, true}) {
            Syscalls.inodeChanged = !link; Syscalls.link = link;
            try { DirectoryPermissions.repair.apply(Paths.get("/private/locked")); fail(); }
            catch (IOException expected) { assertEquals("private_asset_directory_changed", expected.getMessage()); }
            assertNull(Syscalls.chmodPath);
        }
        assertEquals(2, Syscalls.closes); assertEquals(0, Handles.closed);
    }
    @Test public void foreignOwnerIsRejectedBeforeOpening() throws Exception {
        Syscalls.owner = 2000;
        try { DirectoryPermissions.repair.apply(Paths.get("/private/locked")); fail(); }
        catch (IOException expected) { assertEquals("private_asset_directory_owner_mismatch", expected.getMessage()); }
        assertEquals(0, Syscalls.opens); assertNull(Syscalls.chmodPath);
    }
    @Test public void errnoSurvivesFailureAndBothHandlesClose() throws Exception {
        Syscalls.deny = true;
        try { DirectoryPermissions.repair.apply(Paths.get("/private/locked")); fail(); }
        catch (IOException expected) { assertEquals(13, ((ErrnoException)expected.getCause()).errno); }
        assertEquals(1, Syscalls.closes); assertEquals(1, Handles.closed);
    }
}
