package com.termux.ui.ide;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Immutable, bounded runtime-log export, independent of the current live session. */
public final class IdeRunLogExport {
    public static final int LIMIT = 3 * IdeRunLogs.MAX_CHARS + 8192, MAX_SNAPSHOTS = 8;
    private static final long MAX_AGE = 24 * 60 * 60 * 1000L;
    private static final String UUID_PATTERN = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    private static final Object LOCK = new Object();
    private final File root;

    public IdeRunLogExport(File cache) { root = new File(cache, "ide-run-log-exports"); }

    public static final class Pending {
        private final IdeRunLogExport owner;
        private File file;
        private boolean closed;
        public Pending(IdeRunLogExport owner) { this.owner = owner; }
        public synchronized void complete(File value) { if (closed) owner.remove(value.getPath()); else file = value; }
        public synchronized File take() { if (closed) return null; closed = true; File value = file; file = null; return value; }
        public synchronized void cancel() { closed = true; if (file != null) owner.remove(file.getPath()); file = null; }
    }

    public File create(IdeRunLogs.Snapshot snapshot) throws IOException {
        if (!snapshot.sessionId.matches(UUID_PATTERN) || !IdeLaunchTargets.validApplicationId(snapshot.applicationId)
                || snapshot.text.length() > IdeRunLogs.MAX_CHARS || snapshot.filter.length() > 120
                || snapshot.minimum < 0 || snapshot.minimum > 7) throw new IOException("No runtime log session to export");
        String header = "Termux IDE runtime log\n"
            + "session: " + snapshot.sessionId + "\napplication: " + snapshot.applicationId
            + "\ncaptured: " + snapshot.capturedAt + "\nactive: " + snapshot.active
            + "\nreaders: " + snapshot.connections + "\ndropped: " + snapshot.dropped
            + "\nminimum: " + (snapshot.minimum == 0 ? "ALL" : String.valueOf("VDIWEFAS".charAt(snapshot.minimum)))
            + "\nfilter: " + snapshot.filter.replaceAll("[\\p{Cntrl}]", " ") + "\n\n";
        byte[] bytes = (header + snapshot.text).getBytes(StandardCharsets.UTF_8);
        if (bytes.length > LIMIT) throw new IOException("Runtime log snapshot exceeds limit");
        synchronized (LOCK) {
            prepare();
            File file = new File(root, UUID.randomUUID() + ".txt");
            if (!file.createNewFile()) throw new IOException("Cannot create runtime log snapshot");
            try (OutputStream output = new FileOutputStream(file)) { output.write(bytes); }
            catch (IOException error) { file.delete(); throw error; }
            if (!file.setReadOnly()) { file.delete(); throw new IOException("Cannot protect runtime log snapshot"); }
            return file;
        }
    }

    public File checked(String path) throws IOException {
        if (path == null) throw new IOException("Missing runtime log snapshot");
        File file = plain(new File(path)), directory = plain(root);
        if (!directory.equals(file.getParentFile()) || !file.getName().matches(UUID_PATTERN + "\\.txt")
                || !file.isFile() || file.length() > LIMIT) throw new IOException("Invalid runtime log snapshot");
        return file;
    }

    public void remove(String path) {
        synchronized (LOCK) { try { checked(path).delete(); } catch (IOException ignored) { } }
    }

    private void prepare() throws IOException {
        plain(root);
        if (!root.isDirectory() && !root.mkdirs()) throw new IOException("Cannot create runtime log export storage");
        int count = 0;
        File[] files = root.listFiles();
        if (files == null) throw new IOException("Cannot list runtime log exports");
        for (File file : files) {
            if (!file.getName().matches(UUID_PATTERN + "\\.txt")) continue;
            try {
                plain(file);
                if (file.isFile() && System.currentTimeMillis() - file.lastModified() > MAX_AGE && file.delete()) continue;
            } catch (IOException ignored) { }
            count++;
        }
        if (count >= MAX_SNAPSHOTS) throw new IOException("Finish or cancel existing runtime log exports first");
    }

    private static File plain(File value) throws IOException {
        File file = value.getAbsoluteFile();
        if (!file.equals(file.getCanonicalFile())) throw new IOException("Redirected runtime log snapshot");
        return file;
    }
}
