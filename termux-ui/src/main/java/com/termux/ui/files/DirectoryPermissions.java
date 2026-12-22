package com.termux.ui.files;

import android.os.ParcelFileDescriptor;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;
import java.io.FileDescriptor;
import java.io.IOException;
import java.nio.file.Path;

/** Linux O_PATH can hold an owned mode-000 directory without opening its contents. */
final class DirectoryPermissions {
    interface Repair { void apply(Path path) throws IOException; }
    static Repair repair = DirectoryPermissions::ownerAccess;
    // Public OsConstants omits O_PATH; this is the Linux ABI value on every Android ABI.
    private static final int O_PATH = 0x200000;
    private DirectoryPermissions() { }

    private static void ownerAccess(Path path) throws IOException {
        FileDescriptor descriptor = null;
        try {
            StructStat expected = Os.lstat(path.toString());
            if (!OsConstants.S_ISDIR(expected.st_mode) || expected.st_uid != Os.getuid())
                throw new IOException("private_asset_directory_owner_mismatch");
            descriptor = Os.open(path.toString(), O_PATH | OsConstants.O_NOFOLLOW | OsConstants.O_CLOEXEC, 0);
            StructStat held = Os.fstat(descriptor);
            if (!OsConstants.S_ISDIR(held.st_mode) || held.st_dev != expected.st_dev
                    || held.st_ino != expected.st_ino || held.st_uid != expected.st_uid)
                throw new IOException("private_asset_directory_changed");
            // chmod follows only the kernel-owned descriptor link, never a payload pathname.
            try (ParcelFileDescriptor handle = ParcelFileDescriptor.dup(descriptor)) {
                Os.chmod("/proc/self/fd/" + handle.getFd(), (held.st_mode & 07777) | 0700);
            }
        } catch (android.system.ErrnoException error) {
            throw new IOException("private_asset_directory_access_failed", error);
        } finally {
            if (descriptor != null) try { Os.close(descriptor); } catch (android.system.ErrnoException ignored) { }
        }
    }
}
