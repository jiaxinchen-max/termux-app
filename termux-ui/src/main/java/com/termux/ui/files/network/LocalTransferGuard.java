package com.termux.ui.files.network;

import android.system.*;

import java.io.*;

/** Only the existing browser's local roots; rejects symlinks at every existing component. */
public final class LocalTransferGuard implements RemoteTransfers.LocalGuard {
    private final File[] roots;

    public LocalTransferGuard(File... roots) {
        this.roots = roots.clone();
    }

    public void check(File file) throws IOException {
        File absolute = file.getAbsoluteFile(), canonical = file.getCanonicalFile();
        boolean permitted = false;
        for (File root : roots) {
            String r = root.getCanonicalPath(), p = canonical.getPath();
            if (p.equals(r) || p.startsWith(r + File.separator)) permitted = true;
        }
        if (!permitted) throw new IOException("outside_root");
        // /sdcard itself may be a platform alias. Start from each canonical allowed root.
        for (File root : roots) {
            File base = root.getCanonicalFile();
            String p = canonical.getPath(), r = base.getPath();
            if (p.equals(r) || p.startsWith(r + File.separator)) {
                File at = absolute;
                while (at != null && !at.equals(base)) {
                    if (link(at)) throw new IOException("link_not_followed");
                    at = at.getParentFile();
                }
                return;
            }
        }
    }

    public boolean link(File file) throws IOException {
        try {
            return OsConstants.S_ISLNK(Os.lstat(file.getPath()).st_mode);
        } catch (ErrnoException e) {
            if (e.errno == OsConstants.ENOENT) return false;
            throw new IOException("local_access_failed", e);
        }
    }
}
