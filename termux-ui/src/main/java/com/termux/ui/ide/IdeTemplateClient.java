package com.termux.ui.ide;

import android.content.Context;
import android.system.Os;
import android.system.OsConstants;
import com.termux.ui.components.DownloadControl;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.json.*;

/** Original recipes run in a native JVM task; ART only validates and publishes their output. */
public final class IdeTemplateClient {
    private static final java.util.concurrent.Semaphore REQUESTS = new java.util.concurrent.Semaphore(1, true);
    private volatile boolean cancelled;
    private volatile File task;
    private volatile Process process;
    public synchronized void cancel() {
        cancelled = true;
        if (process != null) new Thread(this::kill, "ide-template-cancel").start();
    }
    public JSONObject list(Context context) throws Exception { return execute(context, null, null, null); }
    public File create(Context context, IdeWorkspace workspace, String id, JSONObject parameters) throws Exception {
        String name = parameters.getString("project_app_name");
        if (workspace.project(name).exists()) throw new IOException("Project already exists");
        JSONObject result = execute(context, workspace, id, new JSONObject(parameters.toString()));
        return new File(result.getString("published"));
    }
    private JSONObject execute(Context context, IdeWorkspace workspace, String id, JSONObject parameters) throws Exception {
        while (!REQUESTS.tryAcquire(100, TimeUnit.MILLISECONDS)) check();
        IdeToolingRpc rpc = null;
        try {
            check();
            IdeToolchain tools = new IdeToolchain(context);
            DownloadControl control = () -> cancelled || Thread.currentThread().isInterrupted() ? DownloadControl.Decision.CANCEL : DownloadControl.Decision.CONTINUE;
            File[] jars = IdeToolingRuntime.prepareTemplates(context, control, (done, total) -> check());
            File tasks = new File(context.getFilesDir(), "ide-template-tasks").getCanonicalFile();
            if (!tasks.isDirectory() && !tasks.mkdirs()) throw new IOException("Cannot create template task storage");
            task = new File(tasks, UUID.randomUUID().toString());
            File root = new File(task, "output");
            if (!root.mkdirs()) throw new IOException("Cannot create template workspace");
            StringBuilder classpath = new StringBuilder();
            for (File jar : jars) { if (classpath.length() != 0) classpath.append(File.pathSeparator); classpath.append(jar.getPath()); }
            write(new File(task, "runner.sh"), IdeProcessIdentity.RUNNER_SCRIPT);
            write(new File(task, "toolchain.sh"), "set -eu\nexec " + IdeToolchain.quote(new File(tools.javaHome, "bin/java").getPath())
                + " -Xmx256m -XX:TieredStopAtLevel=1 -Dfile.encoding=UTF-8 -cp " + IdeToolchain.quote(classpath.toString())
                + " com.termux.ide.templates.Main --workspace " + IdeToolchain.quote(root.getPath()) + "\n");
            File setsid = new File(tools.prefix, "bin/setsid");
            if (!setsid.canExecute()) setsid = new File("/system/bin/setsid");
            if (!setsid.canExecute()) throw new IOException("Missing setsid. Install Termux util-linux.");
            ProcessBuilder builder = new ProcessBuilder(setsid.getPath(), new File(tools.prefix, "bin/bash").getPath(), new File(task, "runner.sh").getPath());
            builder.directory(task); builder.environment().clear(); builder.environment().putAll(tools.environment(context));
            builder.environment().put("IDE_JOB_DIR", task.getPath());
            check(); process = builder.start(); check();
            Process child = process;
            Thread errors = new Thread(() -> {
                try (InputStream input = child.getErrorStream()) { byte[] buffer = new byte[4096]; while (input.read(buffer) != -1) { } }
                catch (IOException ignored) { }
            }, "ide-template-stderr"); errors.setDaemon(true); errors.start();
            rpc = new IdeToolingRpc(child.getInputStream(), child.getOutputStream(), new IdeToolingRpc.Client() {
                public Object request(String method, Object params) throws IOException { throw new IOException("Unexpected template callback"); }
                public void notification(String method, Object params) { }
            });
            JSONObject metadata = (JSONObject) rpc.call("templates/list", null, 30);
            if (metadata.optInt("protocol") != 1 || !"original-eight-v1".equals(metadata.optString("templates"))
                    || metadata.getJSONArray("items").length() != 8) throw new IOException("Unsupported template engine");
            JSONObject result = parameters == null ? metadata : (JSONObject) rpc.call("templates/render",
                new JSONObject().put("template", id).put("parameters", parameters), 60);
            // EOF and normal exit precede inspection: the writer cannot race publication.
            child.getOutputStream().close();
            if (!child.waitFor(10, TimeUnit.SECONDS) || child.exitValue() != 0) throw new IOException("Template engine did not exit cleanly");
            check();
            if (parameters == null) {
                try {
                    File gallery = IdeToolingRuntime.prepareTemplateGallery(context, control, (done, total) -> check());
                    result.put("gallery", gallery.getName());
                } catch (IOException unavailable) {
                    check();
                }
            } else {
                String name = parameters.getString("project_app_name");
                if (!id.equals(result.optString("template")) || !name.equals(result.optString("name"))) throw new IOException("Template result mismatch");
                synchronized (this) {
                    check();
                    File published = IdeTemplate.publish(workspace, name, new File(root, name), result.getJSONArray("files"));
                    result.put("published", published.getPath());
                }
            }
            return result;
        } finally {
            kill();
            if (process != null) process.destroy();
            if (rpc != null) try { rpc.close(); } catch (IOException ignored) { }
            process = null;
            if (task != null) delete(task);
            REQUESTS.release();
        }
    }
    private void check() throws InterruptedIOException {
        if (cancelled || Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Template request cancelled");
    }
    private void kill() {
        File directory = task; if (directory == null) return;
        try {
            int pid = Integer.parseInt(read(new File(directory, "pid")).trim());
            if (IdeProcessIdentity.isTaskLeader(pid, read(new File("/proc/" + pid + "/cmdline")), read(new File("/proc/" + pid + "/stat")), new File(directory, "runner.sh")))
                Os.kill(-pid, OsConstants.SIGKILL);
        } catch (Exception ignored) { }
    }
    private static void write(File file, String value) throws IOException {
        try (OutputStream out = new FileOutputStream(file)) { out.write(value.getBytes(StandardCharsets.UTF_8)); }
    }
    private static String read(File file) throws IOException {
        try (InputStream in = new FileInputStream(file)) { byte[] data = new byte[16384]; int n = in.read(data); return n < 0 ? "" : new String(data, 0, n, StandardCharsets.UTF_8); }
    }
    private static void delete(File file) {
        try {
            if (file.getAbsoluteFile().equals(file.getCanonicalFile()) && file.isDirectory())
                for (File child : Optional.ofNullable(file.listFiles()).orElse(new File[0])) delete(child);
            file.delete();
        } catch (IOException ignored) { }
    }
}
