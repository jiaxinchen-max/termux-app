package com.termux.ui.diagnostics;

import android.content.Context;
import android.os.Build;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructStat;

import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.components.ComponentStoragePaths;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Read-only registered-source collector. Never calls repositories that recover or create data. */
public final class DiagnosticBundle {
    public static final int ENTRY_LIMIT = 2 * 1024 * 1024, MAX_ENTRIES = 256;
    public static final long BYTE_LIMIT = 64L * 1024 * 1024;
    private static final long WEEK = 7L * 24 * 60 * 60 * 1000;
    private static final Object CACHE_LOCK = new Object();
    private final File files, cache;
    private final JSONObject device;
    private final Logcat logcat;
    private final JSONArray entries = new JSONArray(), sources = new JSONArray();
    private final Map<String, Long> categoryBytes = new HashMap<>();
    private final Map<String, Integer> categoryEntries = new HashMap<>();
    private final Map<String, byte[]> supplements = new LinkedHashMap<>();
    private long used, deadline;
    private int count, visited;
    private boolean partial;

    public interface Logcat { String read() throws Exception; }
    public static final class Result {
        public final File file; public final boolean partial;
        Result(File file, boolean partial) { this.file = file; this.partial = partial; }
    }
    public DiagnosticBundle(File files, File cache, JSONObject device, Logcat logcat) throws IOException {
        this.files = files.getCanonicalFile(); this.cache = cache.getCanonicalFile();
        this.device = device; this.logcat = logcat;
    }

    public static DiagnosticBundle forApp(Context context) throws Exception {
        JSONObject info = new JSONObject();
        android.content.pm.PackageInfo app = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
        info.put("package", context.getPackageName()).put("version", app.versionName).put("versionCode", app.versionCode);
        info.put("android", Build.VERSION.RELEASE).put("sdk", Build.VERSION.SDK_INT)
            .put("manufacturer", Build.MANUFACTURER).put("model", Build.MODEL)
            .put("abis", new JSONArray(Arrays.asList(Build.SUPPORTED_ABIS)))
            .put("freeBytes", context.getFilesDir().getUsableSpace())
            .put("orientation", context.getResources().getConfiguration().orientation)
            .put("timezone", TimeZone.getDefault().getID());
        JSONObject settings = new JSONObject();
        settings.put("orientation", com.termux.ui.platform.OrientationPreference.load(context).getStorageValue());
        settings.put("theme", com.termux.ui.platform.UiThemePreference.load(context).name());
        settings.put("keyboard", com.termux.floatingime.KeyboardMode.builtIn(context) ? "builtin" : "system");
        for (com.termux.ui.platform.RootTabPreference tab : com.termux.ui.platform.RootTabPreference.values())
            settings.put("tab." + tab.name(), tab.isEnabled(context));
        info.put("settings", settings);
        DiagnosticBundle collector = new DiagnosticBundle(context.getFilesDir(), context.getCacheDir(), info, DiagnosticBundle::appLogcat);
        com.termux.ui.ide.IdeRunLogs.Snapshot run = com.termux.ui.ide.IdeRunLogs.snapshot("", 0);
        if (!run.sessionId.isEmpty()) collector.supplements.put("ide/runtime-session.txt",
            ("application=" + DiagnosticLog.clean(run.applicationId) + "\nsessionId=" + run.sessionId
                + "\nactive=" + run.active + "\ndropped=" + run.dropped + "\ncapturedAt=" + run.capturedAt
                + "\n" + scrubLines(run.text.getBytes(StandardCharsets.UTF_8))).getBytes(StandardCharsets.UTF_8));
        return collector;
    }

    public Result create() throws Exception {
        DiagnosticLog.flush();
        deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        File target;
        synchronized (CACHE_LOCK) {
            File directory = exportDirectory(cache);
            cleanOld(directory);
            target = new File(directory, UUID.randomUUID() + ".zip");
            if (!target.createNewFile()) throw new IOException("diagnostic_snapshot_create_failed");
        }
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(target)))) {
            GameStoragePaths games = new GameStoragePaths(files);
            ComponentStoragePaths components = new ComponentStoragePaths(files);
            put(zip, "state/storage.txt", storageSummary(games).getBytes(StandardCharsets.UTF_8), false);
            // State and operation history go first: these survive removal of runtime payloads.
            directory(zip, "tasks", new File(files, "front/diagnostics"), Kind.LOG, 0, true);
            directory(zip, "state", new File(games.getRuntimeDirectory(), "wine-uninstall"), Kind.STATE, 0, true);
            directory(zip, "tasks", new File(games.getRuntimeSetupDirectory(), "dependencies"), Kind.STATE, 1, true);
            directory(zip, "state", games.getLaunchLocksDirectory(), Kind.STATE, 0, true);
            directory(zip, "state", games.getContainersDirectory(), Kind.PROPERTIES, 0, true);
            directory(zip, "state", games.getProfilesDirectory(), Kind.PROPERTIES, 0, true);
            directory(zip, "state", games.getLibraryDirectory(), Kind.PROPERTIES, 0, true);
            directory(zip, "state", new File(games.getRuntimeDirectory(), "proot-bindings/configurations"), Kind.BINDINGS, 0, true);
            directory(zip, "state", components.getInstallDirectory(), Kind.PROPERTIES, 1, true);
            directory(zip, "tasks", components.getTasksDirectory(), Kind.PROPERTIES, 0, true);
            directory(zip, "install", new File(components.getRoot(), "logs"), Kind.LOG, 0, false);
            directory(zip, "launch", new File(games.getRuntimeDirectory(), "preparation"), Kind.LOG, 0, false);
            directory(zip, "launch", games.getLaunchTasksDirectory(), Kind.PROPERTIES, 0, true);
            directory(zip, "launch", games.getLaunchEventsDirectory(), Kind.LOG, 0, false);
            directory(zip, "wine", games.getLaunchLogsDirectory(), Kind.LOG, 0, false);
            taskSources(zip, "install", games.getRuntimeSetupDirectory());
            taskSources(zip, "wine", games.getPrefixSetupDirectory());
            taskSources(zip, "install", games.getCustomComponentInstallDirectory());
            taskSources(zip, "tasks", games.getResetDirectory());
            taskSources(zip, "tasks", games.getBackupDirectory());
            directory(zip, "desktop", games.getDesktopLogsDirectory(), Kind.LOG, 0, false);
            directory(zip, "desktop", games.getDesktopStateDirectory(), Kind.STATE, 0, true);
            directory(zip, "desktop", games.getDesktopDistrosDirectory(), Kind.PROPERTIES, 0, true);
            single(zip, "desktop", new File(games.getDesktopDirectory(), "archive-task.properties"), Kind.PROPERTIES);
            directory(zip, "ide", new File(files, "ide-jobs"), Kind.IDE, 1, false);
            for (Map.Entry<String, byte[]> entry : supplements.entrySet()) put(zip, entry.getKey(), entry.getValue(), false);
            for (String name : new String[]{"crash_log.md", "crash_log_backup.md"})
                single(zip, "app", new File(files, "home/" + name), Kind.LOG);
            if (logcat != null && available() && deadline - System.nanoTime() >= TimeUnit.SECONDS.toNanos(10)) {
                try { put(zip, "app/logcat.txt", logcat.read().getBytes(StandardCharsets.UTF_8), false); }
                catch (InterruptedException error) { throw error; }
                catch (Exception error) { source("app/logcat", "unavailable", error.toString()); }
            }
            else if (logcat != null) source("app/logcat", "budget", "insufficient collection time remaining");
            put(zip, "settings/current.txt", settingsSummary(), false);
            JSONObject manifest = new JSONObject().put("format", 1).put("capturedAt", new Date().toString())
                .put("device", device).put("entries", entries).put("sources", sources)
                .put("partial", partial).put("bytesBeforeCompression", used).put("journalDroppedThisProcess", DiagnosticLog.dropped())
                .put("limits", new JSONObject().put("entryBytes", ENTRY_LIMIT).put("entries", MAX_ENTRIES)
                    .put("totalBytes", BYTE_LIMIT).put("recentDays", 7));
            write(zip, "manifest.json", manifest.toString(2).getBytes(StandardCharsets.UTF_8));
            String summary = "Termux diagnostics\nCaptured: " + new Date() + "\n" + device.toString(2)
                + "\nResult: " + (partial ? "PARTIAL (see manifest.json)" : "Collected available sources")
                + "\nEntries: " + count + "\nEach source is a bounded, independent snapshot; running jobs were not stopped."
                + "\nModule locations: wine/, desktop/, ide/, settings/, install/, launch/, tasks/, app/, state/."
                + "\nOperation history is in tasks/ (front/diagnostics); correlate operationId, taskId, gameId, containerId and componentId."
                + "\nAbsent historical logs cannot be reconstructed. Hangover uses ARM64 Wine; other Proot/glibc Wine may use Box64."
                + "\nThis is a local export; program output may contain user paths or other application-provided text.\n";
            write(zip, "summary.txt", summary.getBytes(StandardCharsets.UTF_8));
        } catch (Exception error) { target.delete(); throw error; }
        return new Result(target, partial);
    }

    private void taskSources(ZipOutputStream zip, String category, File root) throws Exception {
        directory(zip, category, new File(root, "tasks"), Kind.PROPERTIES, 0, true);
        directory(zip, category, new File(root, "events"), Kind.LOG, 0, false);
        directory(zip, category, new File(root, "logs"), Kind.LOG, 0, false);
    }
    private enum Kind { LOG, PROPERTIES, BINDINGS, STATE, IDE }

    private void directory(ZipOutputStream zip, String category, File root, Kind kind, int depth, boolean allAges) throws Exception {
        if (!available()) { source(relative(root), "budget", "collection deadline/entry limit"); return; }
        try {
            checked(root, true);
            List<File> children = new ArrayList<>();
            // Only registered shallow directories are traversed, never container/RootFS contents.
            File[] listed = root.listFiles(file -> {
                if (children.size() >= 1024 || System.nanoTime() >= deadline) return false;
                children.add(file); return false;
            });
            if (listed == null) throw new IOException("directory_unreadable");
            children.sort(Comparator.comparingLong(File::lastModified).reversed().thenComparing(File::getName));
            int selected = 0, skipped = 0;
            for (File child : children) {
                if (++visited > 8192 || !available()) { skipped++; continue; }
                // Keep the newest source even after a long gap between reproductions.
                if (!allAges && selected > 0 && child.lastModified() < System.currentTimeMillis() - WEEK) { skipped++; continue; }
                try {
                    StructStat stat = lstat(child);
                    if (OsConstants.S_ISDIR(stat.st_mode) && depth > 0) {
                        directory(zip, category, child, kind, depth - 1, allAges); continue;
                    }
                    if (!OsConstants.S_ISREG(stat.st_mode)) { if (!OsConstants.S_ISDIR(stat.st_mode)) source(relative(child), "unsafe", "not a regular file"); continue; }
                    if (!accept(child, kind)) continue;
                    if (selected++ >= 24) { skipped++; continue; }
                    collect(zip, category, child, kind);
                } catch (InterruptedException error) { throw error; }
                catch (Exception error) { source(relative(child), "unavailable", error.toString()); }
            }
            if (skipped > 0 || children.size() >= 1024)
                source(relative(root), "omitted", "age/budget/count selection; skipped=" + skipped + "; listed=" + children.size());
            else source(relative(root), children.isEmpty() ? "empty" : "scanned", "");
        } catch (InterruptedException error) { throw error; }
        catch (FileNotFoundException absent) { source(relative(root), "missing", "not recorded or already removed"); }
        catch (Exception error) { source(relative(root), "unavailable", error.toString()); }
    }

    private static boolean accept(File file, Kind kind) {
        String name = file.getName();
        if (kind == Kind.PROPERTIES) return name.endsWith(".properties") || name.endsWith(".properties.bak");
        if (kind == Kind.BINDINGS) return name.endsWith(".bindings");
        if (kind == Kind.LOG) return name.endsWith(".log") || name.endsWith(".jsonl") || name.endsWith(".error")
            || name.endsWith(".events") || name.endsWith(".out") || name.endsWith(".md");
        if (kind == Kind.IDE) return name.equals("current.properties") || name.equals("current.properties.bak")
            || name.equals("output.log") || name.equals("output.previous.log") || name.equals("debug-agent.log");
        return true;
    }

    private void single(ZipOutputStream zip, String category, File file, Kind kind) throws Exception {
        try { collect(zip, category, file, kind); }
        catch (InterruptedException error) { throw error; }
        catch (FileNotFoundException missing) { source(relative(file), "missing", "not recorded or already removed"); }
        catch (Exception error) { source(relative(file), "unavailable", error.toString()); }
    }

    private void collect(ZipOutputStream zip, String category, File file, Kind kind) throws Exception {
        checked(file, false);
        String entryName = category + "/" + relative(file).replaceAll("[^A-Za-z0-9/._-]", "_") + ".txt";
        boolean properties = kind == Kind.PROPERTIES || kind == Kind.BINDINGS || file.getName().endsWith(".properties") || file.getName().endsWith(".properties.bak");
        Data data = read(file, properties ? 128 * 1024 : ENTRY_LIMIT);
        byte[] raw = data.bytes;
        long length = data.stat.st_size;
        boolean truncated = length > raw.length;
        String text;
        if (properties) {
            if (truncated) throw new IOException("structured_source_oversized");
            Properties values = new Properties(); values.load(new ByteArrayInputStream(raw));
            if (kind == Kind.BINDINGS) {
                for (String key : new String[]{"winePackage", "dxWrapper", "translator", "box64ComponentId"}) {
                    String encoded = values.getProperty(key);
                    if (encoded != null) values.setProperty(key, new String(android.util.Base64.decode(encoded, android.util.Base64.DEFAULT), StandardCharsets.UTF_8));
                }
            }
            text = DiagnosticLog.summary(values);
            if (file.getName().equals("archive-task.properties")) text += "log=" + DiagnosticLog.clean(values.getProperty("log", "")) + "\n";
            String wine = values.getProperty("winePackage", "");
            if (!wine.isEmpty()) text += "wineArchitecture=" + (wine.contains("hangover") ? "ARM64 (Hangover)" : "x86/x64 (Box64 when required)") + "\n";
            if (text.isEmpty()) text = "No allowlisted diagnostic fields; raw configuration excluded.\n";
        } else {
            text = scrubLines(raw);
            if (truncated) text = "[tail snapshot; originalBytes=" + length + "; startOffset=" + Math.max(0, length - raw.length) + "]\n" + text;
        }
        if (truncated) partial = true;
        if (put(zip, entryName, text.getBytes(StandardCharsets.UTF_8), truncated))
            entries.put(new JSONObject().put("entry", entryName).put("source", relative(file))
                .put("sourceBytes", length).put("modified", file.lastModified()).put("tail", truncated)
                .put("device", data.stat.st_dev).put("inode", data.stat.st_ino)
                .put("capturedAt", System.currentTimeMillis()));
    }

    static String scrubLines(byte[] bytes) {
        String text = new String(bytes, StandardCharsets.UTF_8);
        StringBuilder safe = new StringBuilder();
        // Each bounded chunk is sanitized too, so a malformed huge line cannot exhaust memory.
        for (String line : text.split("\n", -1)) safe.append(DiagnosticLog.clean(line)).append('\n');
        return safe.toString();
    }

    private boolean put(ZipOutputStream zip, String name, byte[] bytes, boolean truncated) throws Exception {
        if (bytes.length > ENTRY_LIMIT) {
            int end = ENTRY_LIMIT;
            while (end > 0 && (bytes[end] & 0xc0) == 0x80) end--;
            bytes = Arrays.copyOf(bytes, end); truncated = true;
            source(name, "truncated", "sanitized output reached entry limit");
        }
        String categoryName = name.substring(0, name.indexOf('/'));
        long category = categoryBytes.getOrDefault(categoryName, 0L);
        int categoryCount = categoryEntries.getOrDefault(categoryName, 0);
        long categoryLimit = name.startsWith("tasks/front/diagnostics/") ? 4L * 1024 * 1024 : 6L * 1024 * 1024;
        if (!available() || categoryCount >= 24 || used + bytes.length > BYTE_LIMIT - 1024 * 1024 || category + bytes.length > categoryLimit) {
            source(name, "budget", "module/total/entry/time limit"); return false;
        }
        write(zip, name, bytes); used += bytes.length; count++;
        categoryBytes.put(categoryName, category + bytes.length);
        categoryEntries.put(categoryName, categoryCount + 1);
        if (truncated) partial = true;
        return true;
    }
    private static void write(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        zip.putNextEntry(new ZipEntry(name)); zip.write(bytes); zip.closeEntry();
    }
    private void source(String path, String status, String reason) throws Exception {
        if (!Arrays.asList("scanned", "empty", "missing").contains(status)) partial = true;
        if (sources.length() < 1024) sources.put(new JSONObject().put("source", DiagnosticLog.clean(path))
            .put("status", status).put("reason", DiagnosticLog.clean(reason)));
    }
    private boolean available() throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException("diagnostic_cancelled");
        return count < MAX_ENTRIES - 2 && System.nanoTime() < deadline && used < BYTE_LIMIT - 1024 * 1024;
    }
    private String relative(File file) {
        String path = file.getAbsolutePath(), prefix = files.getAbsolutePath() + File.separator;
        return path.startsWith(prefix) ? path.substring(prefix.length()) : "outside-registered-root";
    }
    private StructStat lstat(File file) throws Exception {
        try { return Os.lstat(file.getPath()); }
        catch (android.system.ErrnoException error) { if (error.errno == OsConstants.ENOENT) throw new FileNotFoundException(); throw error; }
    }
    private void checked(File file, boolean directory) throws Exception {
        if (!file.getAbsolutePath().startsWith(files.getPath() + File.separator)
                || !file.getAbsoluteFile().equals(file.getCanonicalFile())) throw new IOException("source_path_escape");
        StructStat stat = lstat(file);
        if (directory ? !OsConstants.S_ISDIR(stat.st_mode) : !OsConstants.S_ISREG(stat.st_mode)) throw new IOException("source_not_plain");
    }
    private static final class Data {
        final byte[] bytes; final StructStat stat;
        Data(byte[] bytes, StructStat stat) { this.bytes = bytes; this.stat = stat; }
    }
    private Data read(File file, int limit) throws Exception {
        checked(file, false);
        StructStat expected = lstat(file);
        try (FileInputStream input = new FileInputStream(Os.open(file.getPath(), OsConstants.O_RDONLY | OsConstants.O_NOFOLLOW | OsConstants.O_NONBLOCK, 0))) {
            StructStat stat = Os.fstat(input.getFD());
            checked(file, false);
            if (!OsConstants.S_ISREG(stat.st_mode) || expected.st_dev != stat.st_dev || expected.st_ino != stat.st_ino)
                throw new IOException("source_replaced_or_not_regular");
            long start = Math.max(0, stat.st_size - limit);
            input.getChannel().position(start);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192]; int remaining = (int)Math.min(stat.st_size, limit), n;
            while (remaining > 0 && (n = input.read(buffer, 0, Math.min(buffer.length, remaining))) != -1) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                output.write(buffer, 0, n); remaining -= n;
            }
            return new Data(output.toByteArray(), stat);
        }
    }

    private String storageSummary(GameStoragePaths paths) {
        StringBuilder text = new StringBuilder("Read-only filesystem metadata; no container traversal.\n");
        for (File root : new File[]{files, paths.getContainersDirectory(), paths.getSharedRootfsDirectory(),
                paths.getProotDistroContainersDirectory(), new File(files, "usr/glibc"), paths.getRuntimeDirectory()}) {
            try {
                StructStat stat = lstat(root);
                text.append(root.equals(files) ? "files" : relative(root)).append(" mode=").append(Integer.toOctalString(stat.st_mode))
                    .append(" uid=").append(stat.st_uid).append(" gid=").append(stat.st_gid)
                    .append(" device=").append(stat.st_dev).append(" inode=").append(stat.st_ino).append('\n');
            } catch (Exception error) { text.append(relative(root)).append(" unavailable: ").append(error.getClass().getSimpleName()).append('\n'); }
        }
        return text.toString();
    }

    private byte[] settingsSummary() {
        return ("Current settings (allowlisted): " + device.optJSONObject("settings") + "\n"
            + "Settings changes: see tasks/front/diagnostics operation history.\n"
            + "Full preferences, environments and launch specs are intentionally excluded.\n")
            .getBytes(StandardCharsets.UTF_8);
    }

    public static File exportDirectory(File cache) throws IOException {
        File directory = new File(cache.getCanonicalFile(), "diagnostic-exports");
        if (!directory.equals(directory.getCanonicalFile())) throw new IOException("diagnostic_cache_redirected");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("diagnostic_cache_unavailable");
        return directory;
    }
    public static File snapshot(File cache, String name) throws IOException {
        if (name == null || !name.matches("[0-9a-f-]{36}\\.zip")) throw new IOException("diagnostic_snapshot_invalid");
        File file = new File(exportDirectory(cache), name);
        if (!file.equals(file.getCanonicalFile()) || !file.isFile() || file.length() > BYTE_LIMIT + 1024 * 1024)
            throw new IOException("diagnostic_snapshot_missing");
        return file;
    }
    private static void cleanOld(File directory) throws IOException {
        File[] old = directory.listFiles(); int count = 0;
        if (old == null) throw new IOException("diagnostic_cache_unreadable");
        for (File file : old) {
            if (!file.getName().matches("[0-9a-f-]{36}\\.zip")) continue;
            if (file.equals(file.getCanonicalFile()) && file.isFile()
                    && System.currentTimeMillis() - file.lastModified() > 24L * 60 * 60 * 1000) file.delete();
            else count++;
        }
        if (count >= 3) throw new IOException("diagnostic_finish_existing_exports");
    }

    /** Current UID includes native/Java subprocesses and earlier PIDs still in the ring buffer. */
    private static String appLogcat() throws Exception {
        List<String> command = new ArrayList<>(Arrays.asList("/system/bin/logcat", "-d", "-t", "3000", "-v", "threadtime"));
        if (Build.VERSION.SDK_INT >= 24) command.add("--uid=" + android.os.Process.myUid());
        else command.add("-s"); // Legacy platforms cannot scope a full UID: do not broaden capture.
        if (Build.VERSION.SDK_INT < 24) return "UID-scoped logcat unavailable on this Android version; see module logs and crash reports.\n";
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        ExecutorService reader = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "DiagnosticLogcat"); t.setDaemon(true); return t; });
        Future<String> output = reader.submit(() -> {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(); byte[] buffer = new byte[8192]; int n;
            try (InputStream input = process.getInputStream()) {
                while ((n = input.read(buffer)) != -1) {
                    if (bytes.size() + n > ENTRY_LIMIT) break;
                    bytes.write(buffer, 0, n);
                }
            }
            return scrubLines(bytes.toByteArray());
        });
        try {
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            String value = output.get(10, TimeUnit.SECONDS);
            int exit;
            while (true) {
                try { exit = process.exitValue(); break; }
                catch (IllegalThreadStateException running) {
                    if (System.nanoTime() >= end) throw new IOException("logcat_timeout");
                    Thread.sleep(20);
                }
            }
            if (exit != 0) throw new IOException("logcat_failed: " + DiagnosticLog.clean(value));
            return value.isEmpty() ? "No readable App logcat entries.\n" : value;
        } finally { process.destroy(); output.cancel(true); reader.shutdownNow(); }
    }
}
