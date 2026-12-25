package com.termux.ui.components.offline;

import com.termux.ui.components.ComponentStoragePaths;
import com.termux.ui.data.PropertiesTaskStore;
import java.io.*;
import java.util.*;
import java.util.regex.Pattern;

/** One borrowed shared-storage source and one private staging area at a time. */
public final class OfflineBundleStore {
    public enum Phase { VERIFYING, READY, INSTALLING, COMPLETE, FAILED, CANCELLED, INTERRUPTED }
    public enum Cleanup { NONE, RUNNING, COMPLETE, FAILED }
    public enum ItemPhase { WAITING, VERIFYING, VERIFIED, PREPARING, REMOVING, INSTALLING, DEPLOYING, COMPLETE, FAILED, CANCELLED, NOT_RUN }
    public static final class Item {
        public final String id, name;
        public ItemPhase phase = ItemPhase.WAITING;
        public long bytes, totalBytes;
        public String error = "";
        public Item(String id, String name) { this.id = id; this.name = name; }
        public boolean indeterminate() { return phase == ItemPhase.PREPARING || phase == ItemPhase.REMOVING || phase == ItemPhase.INSTALLING || phase == ItemPhase.DEPLOYING ||
            phase == ItemPhase.VERIFYING && totalBytes == 0; }
        public int percent() { return phase == ItemPhase.COMPLETE ? 100 : phase == ItemPhase.VERIFYING && totalBytes > 0
            ? (int)Math.min(100, 100d * bytes / totalBytes) : 0; }
    }
    public static final class Job {
        public final String id;
        public Phase phase = Phase.VERIFYING;
        public String component = "", error = "", sourcePath = "";
        public String runtimeSetupId = "";
        public long sourceBytes, sourceModified;
        public long bytes, totalBytes, updated;
        public int completed, total;
        public final Set<String> selected = new LinkedHashSet<>(), effective = new LinkedHashSet<>();
        public boolean frozen;
        public String menuPath = "";
        public final Map<String, Item> items = new LinkedHashMap<>();
        public Cleanup cleanup = Cleanup.NONE;
        public String cleanupError = "";
        public Job(String id) {
            if (!id.matches("[a-f0-9-]{36}")) throw new IllegalArgumentException("offline_batch_id");
            this.id = id;
        }
        public boolean busy() { return phase == Phase.VERIFYING || phase == Phase.INSTALLING || cleanup == Cleanup.RUNNING; }
        public boolean terminal() { return phase != Phase.READY && phase != Phase.VERIFYING && phase != Phase.INSTALLING; }
    }
    private final File root;
    private final PropertiesTaskStore<Job> store;
    public OfflineBundleStore(File files) {
        root = new File(new ComponentStoragePaths(files).getRoot(), "offline");
        store = new PropertiesTaskStore<>(new File(root, "tasks"), new PropertiesTaskStore.Codec<Job>() {
            public String taskId(Job job) { return job.id; }
            public Properties toProperties(Job j) {
                Properties p = new Properties(); p.setProperty("schemaVersion", "5"); p.setProperty("id", j.id);
                p.setProperty("runtimeSetupId", j.runtimeSetupId);
                p.setProperty("state", j.phase.name()); p.setProperty("componentId", j.component); p.setProperty("errorCode", j.error);
                p.setProperty("sourcePath", j.sourcePath); p.setProperty("sourceBytes", "" + j.sourceBytes);
                p.setProperty("sourceModified", "" + j.sourceModified);
                p.setProperty("downloadedBytes", "" + j.bytes); p.setProperty("expectedSize", "" + j.totalBytes);
                p.setProperty("completedComponents", "" + j.completed); p.setProperty("componentCount", "" + j.total); p.setProperty("updatedAt", "" + j.updated);
                p.setProperty("selectedComponents", String.join(",", j.selected));
                p.setProperty("effectiveComponents", String.join(",", j.effective));
                p.setProperty("selectionFrozen", Boolean.toString(j.frozen));
                p.setProperty("menuPath", j.menuPath);
                p.setProperty("cleanup", j.cleanup.name()); p.setProperty("cleanupError", j.cleanupError);
                p.setProperty("itemCount", "" + j.items.size());
                int itemIndex = 0;
                for (Item item : j.items.values()) {
                    String key = "item." + itemIndex++ + ".";
                    p.setProperty(key + "id", item.id); p.setProperty(key + "name", item.name);
                    p.setProperty(key + "phase", item.phase.name()); p.setProperty(key + "bytes", "" + item.bytes);
                    p.setProperty(key + "totalBytes", "" + item.totalBytes); p.setProperty(key + "error", item.error);
                }
                return p;
            }
            public Job fromProperties(Properties p) throws IOException {
                try {
                    if (!"5".equals(p.getProperty("schemaVersion"))) throw new IllegalArgumentException();
                    Job j = new Job(p.getProperty("id")); j.phase = Phase.valueOf(p.getProperty("state"));
                    j.runtimeSetupId = Objects.requireNonNull(p.getProperty("runtimeSetupId"));
                    if (!j.runtimeSetupId.isEmpty() && !j.runtimeSetupId.matches("setup-[a-f0-9-]{36}")) throw new IllegalArgumentException();
                    j.component = p.getProperty("componentId", ""); j.error = p.getProperty("errorCode", "");
                    j.sourcePath = Objects.requireNonNull(p.getProperty("sourcePath"));
                    j.sourceBytes = Long.parseLong(p.getProperty("sourceBytes")); j.sourceModified = Long.parseLong(p.getProperty("sourceModified"));
                    if (j.sourceBytes < 0 || j.sourceModified < 0 || (!j.sourcePath.isEmpty() && !new File(j.sourcePath).isAbsolute()))
                        throw new IllegalArgumentException();
                    j.bytes = Long.parseLong(p.getProperty("downloadedBytes")); j.totalBytes = Long.parseLong(p.getProperty("expectedSize"));
                    j.completed = Integer.parseInt(p.getProperty("completedComponents")); j.total = Integer.parseInt(p.getProperty("componentCount"));
                    j.updated = Long.parseLong(p.getProperty("updatedAt"));
                    decodeIds(p.getProperty("selectedComponents"), j.selected);
                    decodeIds(p.getProperty("effectiveComponents"), j.effective);
                    String frozen = p.getProperty("selectionFrozen");
                    if (!"true".equals(frozen) && !"false".equals(frozen)) throw new IllegalArgumentException();
                    j.frozen = Boolean.parseBoolean(frozen);
                    j.menuPath = Objects.requireNonNull(p.getProperty("menuPath"));
                    j.cleanup = Cleanup.valueOf(p.getProperty("cleanup"));
                    j.cleanupError = Objects.requireNonNull(p.getProperty("cleanupError"));
                    int count = Integer.parseInt(p.getProperty("itemCount"));
                    if (count < 0 || count > 1024) throw new IllegalArgumentException();
                    for (int i = 0; i < count; i++) {
                        String key = "item." + i + ".";
                        String id = Objects.requireNonNull(p.getProperty(key + "id"));
                        if (!id.matches("[A-Za-z0-9._-]{1,240}") || j.items.containsKey(id)) throw new IllegalArgumentException();
                        Item item = new Item(id, Objects.requireNonNull(p.getProperty(key + "name")));
                        item.phase = ItemPhase.valueOf(p.getProperty(key + "phase"));
                        item.bytes = Long.parseLong(p.getProperty(key + "bytes"));
                        item.totalBytes = Long.parseLong(p.getProperty(key + "totalBytes"));
                        item.error = Objects.requireNonNull(p.getProperty(key + "error"));
                        if (item.bytes < 0 || item.totalBytes < 0 || item.bytes > item.totalBytes) throw new IllegalArgumentException();
                        j.items.put(id, item);
                    }
                    if (!j.menuPath.isEmpty() && com.termux.ui.components.index.ComponentMenuCatalog.get().groupInfo(j.menuPath) == null) throw new IllegalArgumentException();
                    if (j.frozen && (j.selected.isEmpty() || !j.effective.containsAll(j.selected))) throw new IllegalArgumentException();
                    return j;
                } catch (RuntimeException error) { throw new IOException("offline_task_invalid", error); }
            }
        }, Pattern.compile("[a-f0-9-]{36}"), "Offline component bundle");
    }
    private static void decodeIds(String value, Set<String> output) {
        if (value == null) throw new IllegalArgumentException();
        if (!value.isEmpty()) for (String id : value.split(",", -1)) {
            if (!id.matches("[A-Za-z0-9._-]{1,240}") || !output.add(id) || output.size() > 1024) throw new IllegalArgumentException();
        }
    }
    public File root() { return root; }
    public File work(String id) { new Job(id); return new File(new File(root, "work"), id); }
    public File catalog(String id) { return new File(work(id), "catalog"); }
    public File payloads(String id) { return new File(work(id), "payloads"); }
    public void save(Job j) throws IOException { j.updated = System.currentTimeMillis(); store.save(j); }
    public void updateSelection(String id, Collection<String> ids, String route) throws IOException {
        synchronized (OfflineBundleStore.class) {
            Job job = load(id);
            if (job.frozen || job.phase != Phase.READY || OfflineBundleRunner.active(id)) throw new IOException("offline_selection_frozen");
            job.selected.clear(); job.selected.addAll(ids); job.menuPath = route; save(job);
        }
    }
    public Job load(String id) throws IOException { return store.find(id).orElseThrow(() -> new IOException("offline_task_missing")); }
    public Job latest() throws IOException {
        requireSafeRoot();
        if (java.nio.file.Files.isSymbolicLink(new File(root, "tasks").toPath())) return null;
        Job result = null;
        for (Job job : store.list()) if (result == null || job.updated > result.updated) result = job;
        return result;
    }
    public boolean hasTemporaryFiles() throws IOException {
        requireSafeRoot();
        for (String name : new String[]{"work"}) {
            File dir = new File(root, name);
            if (java.nio.file.Files.isSymbolicLink(dir.toPath())) return true;
            if (dir.exists() && !dir.isDirectory()) return true;
            File[] entries = children(dir);
            if (entries.length > 0) return true;
        }
        // Valid result records are deliberately retained and are not temporary payloads.
        File tasks = new File(root, "tasks");
        if (java.nio.file.Files.isSymbolicLink(tasks.toPath()) || tasks.exists() && !tasks.isDirectory()) return true;
        for (Job job : store.list()) if (job.cleanup == Cleanup.FAILED || job.cleanup == Cleanup.RUNNING) return true;
        return false;
    }
    /** Enumerate ownership from filenames; cleanup does not depend on decodable records. */
    Set<String> temporaryOwners() throws IOException {
        Set<String> owners = new LinkedHashSet<>();
        for (String name : new String[]{"work", "tasks"}) {
            File dir = new File(root, name);
            if (java.nio.file.Files.isSymbolicLink(dir.toPath()) || !dir.isDirectory()) continue;
            for (File entry : children(dir)) {
                String id = entry.getName().replaceFirst("\\.properties(?:\\.bak)?$", "");
                if (id.matches("[a-f0-9-]{36}")) owners.add(id);
            }
        }
        return owners;
    }
    void clearTemporaryFiles() throws IOException {
        requireSafeRoot();
        for (String name : new String[]{"work", "tasks"}) OfflineBundleArchive.delete(new File(root, name));
    }
    private File[] children(File dir) throws IOException {
        requireSafeRoot();
        if (!dir.exists()) return new File[0];
        File[] entries = dir.listFiles();
        if (entries == null) throw new IOException("offline_cleanup_failed");
        return entries;
    }
    void requireSafeRoot() throws IOException {
        for (File dir = root, stop = root.getParentFile().getParentFile().getParentFile(); !dir.equals(stop); dir = dir.getParentFile())
            if (java.nio.file.Files.isSymbolicLink(dir.toPath())) throw new IOException("offline_path_invalid");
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
