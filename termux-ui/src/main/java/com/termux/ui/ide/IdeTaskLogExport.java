package com.termux.ui.ide;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Bounded private snapshot of a completed task, fixed before the document picker opens. */
public final class IdeTaskLogExport {
    public static final int LOG_LIMIT = 2 * 1024 * 1024, SNAPSHOT_LIMIT = 2 * LOG_LIMIT + 8192, MAX_SNAPSHOTS = 8;
    private static final long MAX_AGE = 24 * 60 * 60 * 1000L;
    private static final Object LOCK = new Object();
    private static final String UUID_PATTERN = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
    private final File root;
    public IdeTaskLogExport(File cache) { root = new File(cache, "ide-log-exports"); }
    /** Owns a prepared snapshot until delivery to an Activity; destruction cancels either race. */
    public static final class Pending {
        private final IdeTaskLogExport owner;
        private File snapshot;
        private boolean closed;
        public Pending(IdeTaskLogExport owner) { this.owner = owner; }
        public synchronized void complete(File file) {
            if (closed) owner.remove(file.getPath()); else snapshot = file;
        }
        public synchronized File take() {
            if (closed) return null;
            closed = true; File result = snapshot; snapshot = null; return result;
        }
        public synchronized void cancel() {
            closed = true;
            if (snapshot != null) owner.remove(snapshot.getPath()); snapshot = null;
        }
    }
    public File create(File jobs, Properties task) throws IOException {
        synchronized (LOCK) {
            String id = task.getProperty("id");
            if (id == null || !id.matches(UUID_PATTERN)) throw new UnavailableException();
            if (IdeJobStore.active(task)) throw new RunningException();
            if (!Arrays.asList("succeeded", "failed", "cancelled", "interrupted").contains(task.getProperty("state")))
                throw new UnavailableException();
            prepare();
            File directory = plain(new File(jobs, id));
            if (!directory.isDirectory()) throw new UnavailableException();
            ByteArrayOutputStream content = new ByteArrayOutputStream();
            for (String name : new String[]{"output.previous.log", "output.log"}) {
                File source = plain(new File(directory, name));
                if (!source.exists()) continue;
                if (!source.isFile() || source.length() > LOG_LIMIT) throw new IOException("Invalid task log");
                try (InputStream input = new FileInputStream(source)) {
                    byte[] buffer = new byte[8192]; int n, size = 0;
                    while ((n = input.read(buffer)) != -1) {
                        size += n; if (size > LOG_LIMIT) throw new IOException("Task log changed");
                        content.write(buffer, 0, n);
                    }
                }
            }
            StringBuilder header = new StringBuilder("Termux IDE task log\n");
            for (String key : new String[]{"id", "operation", "project", "gradleTask", "state", "exit", "started", "finished"}) {
                String value = task.getProperty(key, "");
                header.append(key).append(": ").append(value.substring(0, Math.min(value.length(), 128)).replaceAll("[\\p{Cntrl}]", " ")).append('\n');
            }
            // Decode both rotation segments together so a split UTF8 character is preserved.
            byte[] bytes = (header.append('\n') + new String(content.toByteArray(), StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8);
            // Invalid UTF8 may expand to replacement characters; keep the final snapshot bounded too.
            if (bytes.length > SNAPSHOT_LIMIT) throw new IOException("Task log export exceeds limit");
            File snapshot = new File(root, UUID.randomUUID() + ".txt");
            if (!snapshot.createNewFile()) throw new IOException("Cannot create log snapshot");
            try (OutputStream output = new FileOutputStream(snapshot)) { output.write(bytes); }
            catch (IOException error) { snapshot.delete(); throw error; }
            if (!snapshot.setReadOnly()) { snapshot.delete(); throw new IOException("Cannot protect log snapshot"); }
            return snapshot;
        }
    }
    public File checked(String path) throws IOException {
        if (path == null) throw new UnavailableException();
        File file = plain(new File(path)); File directory = plain(root);
        if (!directory.equals(file.getParentFile()) || !file.getName().matches(UUID_PATTERN + "\\.txt")
                || !file.isFile() || file.length() > SNAPSHOT_LIMIT) throw new UnavailableException();
        return file;
    }
    public void remove(String path) {
        if (path == null) return;
        synchronized (LOCK) { try { checked(path).delete(); } catch (IOException ignored) { } }
    }
    private void prepare() throws IOException {
        plain(root);
        if (!root.isDirectory() && !root.mkdirs()) throw new IOException("Cannot create log export storage");
        int count = 0;
        for (File file : Optional.ofNullable(root.listFiles()).orElse(new File[0])) {
            if (!file.getName().matches(UUID_PATTERN + "\\.txt")) continue;
            try {
                plain(file);
                if (file.isFile() && System.currentTimeMillis() - file.lastModified() > MAX_AGE && file.delete()) continue;
            } catch (IOException ignored) { }
            count++;
        }
        if (count >= MAX_SNAPSHOTS) throw new CapacityException();
    }
    private static File plain(File file) throws IOException {
        File absolute = file.getAbsoluteFile();
        if (!absolute.equals(absolute.getCanonicalFile())) throw new IOException("Redirected log path");
        return absolute;
    }
    public static final class RunningException extends IOException { }
    public static final class UnavailableException extends IOException { }
    public static final class CapacityException extends IOException { }
}
