package com.termux.ui.diagnostics;

import org.json.JSONObject;

import java.io.*;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

/** Best-effort, bounded operation history, outside disposable runtime/container directories. */
public final class DiagnosticLog {
    static final int SEGMENT_BYTES = 2 * 1024 * 1024;
    private static final java.util.concurrent.atomic.AtomicLong DROPPED = new java.util.concurrent.atomic.AtomicLong();
    private static final ThreadPoolExecutor WRITER = new ThreadPoolExecutor(1, 1, 30,
        TimeUnit.SECONDS, new ArrayBlockingQueue<>(128), runnable -> {
            Thread thread = new Thread(runnable, "DiagnosticLog"); thread.setDaemon(true); return thread;
        }, (runnable, executor) -> DROPPED.incrementAndGet());
    private static final Map<String, String> STATES = new LinkedHashMap<>();
    private static final Pattern CREDENTIAL = Pattern.compile(
        "(?i)([\\\"']?(?:authorization|proxy-authorization|api[_-]?key|access[_-]?token|refresh[_-]?token|password|passwd|secret|token)[\\\"']?\\s*[:=]\\s*)(?:[\\\"'][^\\\"'\\r\\n]*[\\\"']|[^\\r\\n,;}&]+)");
    private static final Pattern URL = Pattern.compile("(?i)(?:https?|sftp|ftp|smb)://[^\\s\\\"'<>]+" );

    private DiagnosticLog() { }

    public static String clean(String value) {
        if (value == null) return "";
        String safe = value.length() > 16000 ? value.substring(0, 8000) + " [truncated] "
            + value.substring(value.length() - 8000) : value;
        java.util.regex.Matcher urls = URL.matcher(safe);
        StringBuffer result = new StringBuffer();
        while (urls.find()) {
            String url = urls.group();
            int scheme = url.indexOf("://") + 3;
            int end = url.length();
            for (char separator : new char[]{'?', '#'}) { int p = url.indexOf(separator, scheme); if (p >= 0) end = Math.min(end, p); }
            String base = url.substring(0, end);
            int at = base.indexOf('@', scheme), slash = base.indexOf('/', scheme);
            if (at >= 0 && (slash < 0 || at < slash)) base = base.substring(0, scheme) + "[redacted]@" + base.substring(at + 1);
            urls.appendReplacement(result, java.util.regex.Matcher.quoteReplacement(base + (end < url.length() ? "?[redacted]" : "")));
        }
        urls.appendTail(result);
        return CREDENTIAL.matcher(result.toString()).replaceAll("$1[redacted]")
            .replaceAll("(?i)\\bBearer\\s+[A-Za-z0-9._~+/-]+=*", "Bearer [redacted]")
            .replaceAll("\\b(?:gh[pousr]_[A-Za-z0-9_]{15,}|github_pat_[A-Za-z0-9_]+|sk-[A-Za-z0-9_:-]{12,})", "[redacted]");
    }

    public static void event(File files, String module, String operation, String id,
                             String phase, String detail, Throwable failure) {
        try {
            JSONObject value = new JSONObject();
            java.text.SimpleDateFormat format = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US);
            format.setTimeZone(TimeZone.getTimeZone("UTC"));
            value.put("time", format.format(new Date()));
            value.put("timezone", TimeZone.getDefault().getID());
            value.put("pid", android.os.Process.myPid());
            value.put("level", DiagnosticLevel.eventLevel(phase, failure).name());
            value.put("module", clean(module)); value.put("operation", clean(operation));
            value.put("operationId", clean(id)); value.put("phase", clean(phase));
            value.put("thread", Thread.currentThread().getName()); value.put("detail", clean(detail));
            if (failure != null) {
                StringWriter stack = new StringWriter(); failure.printStackTrace(new PrintWriter(stack));
                value.put("error", clean(stack.toString()));
            }
            byte[] bytes = (value.toString() + "\n").getBytes(StandardCharsets.UTF_8);
            if (bytes.length <= 64 * 1024) WRITER.execute(() -> append(files, bytes)); else DROPPED.incrementAndGet();
        } catch (Exception ignored) { DROPPED.incrementAndGet(); }
    }

    public static long dropped() { return DROPPED.get(); }

    /** Flush only from a background worker, before preparing an export. */
    static void flush() {
        CountDownLatch done = new CountDownLatch(1);
        try { WRITER.execute(done::countDown); done.await(1, TimeUnit.SECONDS); }
        catch (InterruptedException error) { Thread.currentThread().interrupt(); }
        catch (RuntimeException ignored) { }
    }

    private static void append(File files, byte[] bytes) {
        try {
            File root = files.getCanonicalFile(), directory = new File(root, "front/diagnostics");
            if (!directory.getAbsoluteFile().equals(directory.getCanonicalFile())) return;
            if (!directory.isDirectory() && !directory.mkdirs()) return;
            File lockFile = new File(directory, "writer.lock");
            if (!plain(lockFile)) return;
            try (FileOutputStream lock = openOutput(lockFile, false);
                 FileLock held = lock.getChannel().tryLock()) {
                if (held == null) return;
                File current = new File(directory, "operations.jsonl");
                for (int i = 0; i < 4; i++) if (!plain(segment(directory, i))) return;
                if (current.length() + bytes.length > SEGMENT_BYTES) {
                    File last = segment(directory, 3);
                    if (last.exists() && !last.delete()) return;
                    for (int i = 2; i >= 0; i--) {
                        File from = segment(directory, i);
                        if (from.exists() && !from.renameTo(segment(directory, i + 1))) return;
                    }
                }
                try (FileOutputStream output = openOutput(current, true)) { output.write(bytes); }
            }
        } catch (Exception ignored) { DROPPED.incrementAndGet(); }
    }

    private static File segment(File directory, int index) {
        return new File(directory, index == 0 ? "operations.jsonl" : "operations." + index + ".jsonl");
    }
    private static FileOutputStream openOutput(File file, boolean append) throws Exception {
        int flags = android.system.OsConstants.O_WRONLY | android.system.OsConstants.O_CREAT
            | android.system.OsConstants.O_NOFOLLOW | android.system.OsConstants.O_NONBLOCK;
        if (append) flags |= android.system.OsConstants.O_APPEND;
        FileOutputStream output = new FileOutputStream(android.system.Os.open(file.getPath(), flags, 0600));
        try {
            if (!android.system.OsConstants.S_ISREG(android.system.Os.fstat(output.getFD()).st_mode)
                    || !file.getAbsoluteFile().equals(file.getCanonicalFile()))
                throw new IOException("diagnostic_journal_not_regular");
            return output;
        } catch (Exception error) { output.close(); throw error; }
    }
    private static boolean plain(File file) throws IOException {
        if (!file.getAbsoluteFile().equals(file.getCanonicalFile())) return false;
        try { return android.system.OsConstants.S_ISREG(android.system.Os.lstat(file.getPath()).st_mode); }
        catch (android.system.ErrnoException error) { return error.errno == android.system.OsConstants.ENOENT; }
    }

    /** Locate app files only through its known front subtree; never infer it from arbitrary paths. */
    public static File owner(File path) {
        for (File current = path; current != null; current = current.getParentFile())
            if ("front".equals(current.getName())) return current.getParentFile();
        return null;
    }

    public static void pathFailure(File path, Throwable error) {
        try {
            File files = owner(path);
            if (files != null) pathFailure(files, path, "filesystem-entry", error);
        } catch (Exception ignored) { DROPPED.incrementAndGet(); }
    }

    public static void pathFailure(File files, File path, String operation, Throwable error) {
        try {
            StringBuilder detail = new StringBuilder("path=").append(path.getPath())
                .append(" readable=").append(path.canRead()).append(" writable=").append(path.canWrite())
                .append(" executable=").append(path.canExecute());
            for (File entry : new File[]{path, path.getParentFile()}) {
                if (entry == null) continue;
                detail.append(entry.equals(path) ? " entry{" : " parent{").append(entry.getPath());
                try {
                    android.system.StructStat stat = android.system.Os.lstat(entry.getPath());
                    detail.append(" mode=").append(Integer.toOctalString(stat.st_mode))
                        .append(" uid=").append(stat.st_uid).append(" gid=").append(stat.st_gid)
                        .append(" device=").append(stat.st_dev).append(" inode=").append(stat.st_ino);
                } catch (android.system.ErrnoException statError) { detail.append(" statErrno=").append(statError.errno); }
                detail.append('}');
            }
            for (Throwable cause = error; cause != null; cause = cause.getCause()) {
                if (cause instanceof android.system.ErrnoException)
                    detail.append(" errno=").append(((android.system.ErrnoException) cause).errno);
                if (cause.getCause() == cause) break;
            }
            event(files, "wine", operation, path.getName(), "failed", detail.toString(), error);
        } catch (Exception ignored) { DROPPED.incrementAndGet(); }
    }

    /** Observe persisted transitions without logging every download-progress update. */
    public static void task(File directory, Properties value) {
        try {
            File files = owner(directory);
            if (files == null) return;
            String id = value.getProperty("taskId", value.getProperty("id", ""));
            String state = value.getProperty("state", value.getProperty("status", ""));
            if (id.isEmpty() || state.isEmpty()) return;
            String key = directory.getPath() + "/" + id;
            synchronized (STATES) {
                if (state.equals(STATES.get(key))) return;
                if (STATES.size() >= 256) STATES.remove(STATES.keySet().iterator().next());
                STATES.put(key, state);
            }
            event(files, "tasks", "state", id, state, summary(value), null);
        } catch (Exception ignored) { }
    }

    public static String summary(Properties values) {
        StringBuilder out = new StringBuilder();
        for (String key : SAFE_FIELDS) if (values.containsKey(key))
            out.append(key).append('=').append(clean(values.getProperty(key))).append('\n');
        return out.toString();
    }

    static final String[] SAFE_FIELDS = {"schemaVersion", "taskId", "id", "parentTaskId", "gameId", "containerId",
        "profileId", "packageName", "componentId", "version", "state", "status", "operation", "type", "phase",
        "backendType", "runtimeBackend", "backend", "winePackage", "box64Package", "dxvkPackage", "graphicsDriver",
        "turnipPackage", "vkd3dPackage", "errorCode", "errorMessage", "failureCode", "message", "exitCode", "exit",
        "started", "finished", "createdAt", "updatedAt", "pid", "downloadedBytes", "expectedSize", "desktopId",
        "distroId", "prootDistro", "de", "renderer", "architecture", "arch", "wineVersion", "wine", "box64",
        "dxvk", "vkd3d", "turnip", "launchDesktop", "outputResolution", "resolution", "stage", "result",
        "runtimeBackendType", "rootfsPackage", "translator", "dxWrapper", "audioDriver", "box64Preset",
        "startedAt", "recoverable", "active", "previous", "box64ComponentId", "bindingCount", "componentCount", "completedComponents",
        "linuxAction", "linuxTarget", "linuxConfigureResult", "linuxTargetCount", "linuxTargetNames", "linuxTargetsTruncated"};
}
