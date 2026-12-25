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
        return acquire(files, "installation.lock");
    }
    /** Covers selection admission, queued work and archive IO, independently of installation. */
    public static synchronized OfflineBundleLease acquireWork(File files) throws IOException {
        return acquire(files, "work.lock");
    }
    private static OfflineBundleLease acquire(File files, String name) throws IOException {
        OfflineBundleStore store = new OfflineBundleStore(files);
        store.requireSafeRoot();
        File root = store.root();
        if (!root.isDirectory() && !root.mkdirs()) throw new IOException("offline_lock_directory");
        File file = new File(root, name);
        if (java.nio.file.Files.isSymbolicLink(file.toPath())) throw new IOException("offline_path_invalid");
        String identity = file.getCanonicalPath();
        // On POSIX, closing another descriptor for this inode can release this process's lock.
        // Reject same-process probes before opening a descriptor, not just on tryLock failure.
        if (HELD.contains(identity)) throw new IOException("offline_installation_busy");
        FileChannel channel = new RandomAccessFile(file, "rw").getChannel();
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
                !identity.equals(new File(new OfflineBundleStore(files).root(), "installation.lock").getCanonicalPath()))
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
