package com.termux.ui.components.offline;

import com.termux.ui.components.ComponentStoragePaths;
import com.termux.ui.data.PropertiesTaskStore;
import java.io.*;
import java.util.*;
import java.util.regex.Pattern;

/** One private snapshot at a time; no document URI or access token is persisted. */
public final class OfflineBundleStore {
    public enum Phase { COPYING, VERIFYING, READY, INSTALLING, COMPLETE, FAILED, CANCELLED, INTERRUPTED }
    public static final class Job {
        public final String id;
        public Phase phase = Phase.COPYING;
        public String component = "", error = "", sha256 = "";
        public long bytes, totalBytes, updated;
        public int completed, total;
        public final Map<String, String> fingerprints = new LinkedHashMap<>();
        public Job(String id) {
            if (!id.matches("[a-f0-9-]{36}")) throw new IllegalArgumentException("offline_batch_id");
            this.id = id;
        }
        public boolean busy() { return phase == Phase.COPYING || phase == Phase.VERIFYING || phase == Phase.INSTALLING; }
    }
    private final File root;
    private final PropertiesTaskStore<Job> store;
    public OfflineBundleStore(File files) {
        root = new File(new ComponentStoragePaths(files).getRoot(), "offline");
        store = new PropertiesTaskStore<>(new File(root, "tasks"), new PropertiesTaskStore.Codec<Job>() {
            public String taskId(Job job) { return job.id; }
            public Properties toProperties(Job j) {
                Properties p = new Properties(); p.setProperty("schemaVersion", "1"); p.setProperty("id", j.id);
                p.setProperty("state", j.phase.name()); p.setProperty("componentId", j.component); p.setProperty("errorCode", j.error);
                p.setProperty("sha256", j.sha256); p.setProperty("downloadedBytes", "" + j.bytes); p.setProperty("expectedSize", "" + j.totalBytes);
                p.setProperty("completedComponents", "" + j.completed); p.setProperty("componentCount", "" + j.total); p.setProperty("updatedAt", "" + j.updated);
                for (Map.Entry<String, String> value : j.fingerprints.entrySet()) p.setProperty("done." + value.getKey(), value.getValue());
                return p;
            }
            public Job fromProperties(Properties p) throws IOException {
                try {
                    if (!"1".equals(p.getProperty("schemaVersion"))) throw new IllegalArgumentException();
                    Job j = new Job(p.getProperty("id")); j.phase = Phase.valueOf(p.getProperty("state"));
                    j.component = p.getProperty("componentId", ""); j.error = p.getProperty("errorCode", ""); j.sha256 = p.getProperty("sha256", "");
                    j.bytes = Long.parseLong(p.getProperty("downloadedBytes")); j.totalBytes = Long.parseLong(p.getProperty("expectedSize"));
                    j.completed = Integer.parseInt(p.getProperty("completedComponents")); j.total = Integer.parseInt(p.getProperty("componentCount"));
                    j.updated = Long.parseLong(p.getProperty("updatedAt"));
                    for (String key : p.stringPropertyNames()) if (key.startsWith("done.")) j.fingerprints.put(key.substring(5), p.getProperty(key));
                    return j;
                } catch (RuntimeException error) { throw new IOException("offline_task_invalid", error); }
            }
        }, Pattern.compile("[a-f0-9-]{36}"), "Offline component bundle");
    }
    public File root() { return root; }
    public File work(String id) { new Job(id); return new File(new File(root, "work"), id); }
    public File snapshot(String id) { return new File(work(id), "snapshot"); }
    public File payloads(String id) { return new File(work(id), "payloads"); }
    public void save(Job j) throws IOException { j.updated = System.currentTimeMillis(); store.save(j); }
    public Job load(String id) throws IOException { return store.find(id).orElseThrow(() -> new IOException("offline_task_missing")); }
    public Job latest() throws IOException {
        Job result = null;
        for (Job job : store.list()) if (result == null || job.updated > result.updated) result = job;
        return result;
    }
    public Job create() throws IOException { synchronized (OfflineBundleStore.class) {
        File work = new File(root, "work"); File[] retained = work.listFiles();
        if (retained != null && retained.length > 0) throw new IOException("offline_clear_previous_first");
        Job job = new Job(UUID.randomUUID().toString());
        save(job);
        if (!work(job.id).mkdirs()) {
            job.phase = Phase.FAILED; job.error = "offline_work_create_failed"; save(job);
            throw new IOException("offline_work_create_failed");
        }
        return job;
    } }
}
