package com.termux.ui.components.offline;

import java.io.*;
import java.nio.channels.*;

/** OS-owned mutation lease. A killed process cannot leave the installation gate wedged. */
public final class OfflineBundleLease implements AutoCloseable {
    private static final java.util.Set<String> HELD = new java.util.HashSet<>();
    private final FileChannel channel;
    private final FileLock lock;
    private final String identity;
    private boolean closed;
    private OfflineBundleLease(FileChannel channel, FileLock lock, String identity) { this.channel = channel; this.lock = lock; this.identity = identity; }
    public static synchronized OfflineBundleLease acquire(File files) throws IOException {
        File root = new OfflineBundleStore(files).root();
        if (!root.isDirectory() && !root.mkdirs()) throw new IOException("offline_lock_directory");
        String identity = root.getCanonicalPath();
        // On POSIX, closing another descriptor for this inode can release this process's lock.
        // Reject same-process probes before opening a descriptor, not just on tryLock failure.
        if (HELD.contains(identity)) throw new IOException("offline_installation_busy");
        FileChannel channel = new RandomAccessFile(new File(root, "installation.lock"), "rw").getChannel();
        try {
            FileLock lock = channel.tryLock();
            if (lock == null) throw new IOException("offline_installation_busy");
            HELD.add(identity);
            return new OfflineBundleLease(channel, lock, identity);
        } catch (OverlappingFileLockException e) { channel.close(); throw new IOException("offline_installation_busy"); }
        catch (IOException e) { channel.close(); throw e; }
    }
    public static void requireAvailable(File files) throws IOException {
        try (OfflineBundleLease ignored = acquire(files)) { }
    }
    /** Unforgeable ownership capability for this batch's nested cleanup, not a bypass flag. */
    public void requireOwned(File files) throws IOException {
        synchronized (OfflineBundleLease.class) {
            if (closed || !lock.isValid() || !HELD.contains(identity) ||
                !identity.equals(new OfflineBundleStore(files).root().getCanonicalPath()))
                throw new IOException("offline_lease_not_owned");
        }
    }
    @Override public void close() throws IOException {
        synchronized (OfflineBundleLease.class) {
            if (closed) return;
            try { lock.release(); } finally { try { channel.close(); } finally { HELD.remove(identity); closed = true; } }
        }
    }
}
