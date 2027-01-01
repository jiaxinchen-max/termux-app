package com.termux.ui.ide.agent;

import android.content.Context;
import com.termux.ui.components.*;
import com.termux.ui.data.FileComponentTaskRepository;
import com.termux.ui.domain.*;
import com.termux.ui.ide.IdeSupervisor;
import com.termux.ui.ide.IdeToolchain;
import org.json.JSONObject;
import java.io.*;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.security.MessageDigest;

/** Optional npm engine lives in private component storage, never in the APK. */
@androidx.annotation.RequiresApi(26)
public final class IdeAgentRuntime {
    public static final String VERSION = "0.73.1";
    private final Context context;
    public final File root, engine;
    private final Properties pin = new Properties();
    private final String lockHash;
    private volatile boolean cancelled;
    private volatile File job;
    public IdeAgentRuntime(Context context) throws IOException {
        this.context = context.getApplicationContext();
        try (InputStream in = context.getAssets().open("ide/agent/component.properties")) { pin.load(in); }
        lockHash = pin.getProperty("dependencyLockSha256", "");
        if (!lockHash.matches("[0-9a-f]{64}")) throw new IOException("Agent 依赖锁定 pin 无效");
        root = new File(context.getFilesDir(), "ide-components/agent"); engine = new File(root, "pi-" + VERSION + "-" + lockHash.substring(0,12));
    }
    public boolean installed() {
        try {
            return (pin.getProperty("sha256")+"\n"+lockHash).equals(new String(Files.readAllBytes(new File(engine,".verified").toPath()),StandardCharsets.US_ASCII))
                && new File(engine,"node_modules/@mariozechner/pi-coding-agent/dist/index.js").isFile();
        } catch (IOException error) { return false; }
    }
    public void cancel() { cancelled = true; File current = job; if (current != null) IdeSupervisor.stop(current); }
    public File offlineForkScript()throws IOException {
        if(!installed())throw new IOException("请先安装 Agent 引擎");
        copyBridge();return new File(root,"session-fork.mjs");
    }
    private void check() throws InterruptedException { if (cancelled || Thread.currentThread().isInterrupted()) throw new InterruptedException("已停止"); }
    public File prepare(Consumer<String> status) throws Exception {
        check(); Files.createDirectories(root.toPath());
        try (RandomAccessFile file = new RandomAccessFile(new File(root, "install.lock"), "rw"); FileLock lock = awaitInstallLock(file,status)) {
            IdeToolchain tools = new IdeToolchain(context);
            restoreLegacyLz4(tools.prefix);
            List<String> missing = new ArrayList<>();
            for (String[] entry : new String[][]{{"node","nodejs-lts"},{"npm","npm"},{"rg","ripgrep"},{"fd","fd"}})
                if (!new File(tools.prefix, "bin/" + entry[0]).canExecute()) missing.add(entry[1]);
            if (!installed() || missing.contains("nodejs-lts")) missing.add("openssl");
            if (!missing.isEmpty()) {
                status.accept("安装 Agent 工具：" + String.join(", ", missing));
                List<String> command = apt(tools);
                command.addAll(missing); run(command, tools, 600, status);
                restoreLegacyLz4(tools.prefix);
            }
            List<String> nodeVersion = Arrays.asList(new File(tools.prefix,"bin/node").getPath(), "--version");
            try { run(nodeVersion, tools, 15, status); }
            catch (IOException incompatible) {
                status.accept("修复 Node/OpenSSL 运行依赖");
                List<String> repair = apt(tools); repair.addAll(Arrays.asList("nodejs-lts", "openssl"));
                run(repair, tools, 300, status);
                run(nodeVersion, tools, 15, status);
            }
            if (installed()) { copyBridge(); return engine; }
            String hash = pin.getProperty("sha256"); long size = Long.parseLong(pin.getProperty("size"));
            if (!VERSION.equals(pin.getProperty("version")) || !hash.matches("[0-9a-f]{64}") || size <= 0 || size > 32 * 1024 * 1024)
                throw new IOException("Agent pin 无效");
            FileComponentTaskRepository repository = new FileComponentTaskRepository(new File(root, "tasks"));
            ComponentTask task = ComponentTask.queued("agent-" + hash, "ide-agent-pi", 1, pin.getProperty("url"), size, hash);
            repository.save(task); status.accept("下载并校验 pi " + VERSION);
            ComponentDownloadResult download = new ComponentDownloader(repository, new File(root, "downloads"), new DefaultHttpConnectionFactory())
                .download(task, () -> cancelled ? DownloadControl.Decision.CANCEL : DownloadControl.Decision.CONTINUE, t -> {});
            check();
            if (download.getTask().getState() != ComponentTaskState.VERIFIED) throw new IOException("Agent 下载未完成");
            Files.createDirectories(engine.toPath());
            // npm validates the registry integrity of dependencies; package-lock records the resolved closure.
            status.accept("安装 pi 依赖（仅设备端，禁用安装脚本）");
            File archive = new File(root, "pi-" + VERSION + ".tgz");
            Files.copy(download.getArtifact().toPath(), archive.toPath(), StandardCopyOption.REPLACE_EXISTING);
            List<String> npm = Arrays.asList(new File(tools.prefix,"bin/node").getPath(), new File(tools.prefix,"lib/node_modules/npm/bin/npm-cli.js").getPath());
            List<String> cache = new ArrayList<>(npm); cache.addAll(Arrays.asList("cache","add",archive.getPath(),"--ignore-scripts"));
            run(cache, tools, 60, status);
            for (String name : Arrays.asList("package.json","package-lock.json")) {
                byte[] bytes; try(InputStream in=context.getAssets().open("ide/agent/"+name)) {
                    ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];
                    for(int n;(n=in.read(buffer))!=-1;)out.write(buffer,0,n);bytes=out.toByteArray();
                }
                if(name.equals("package-lock.json")) {
                    StringBuilder sha=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))sha.append(String.format(Locale.ROOT,"%02x",b&255));
                    if(!lockHash.equals(sha.toString()))throw new IOException("Agent 依赖锁定文件校验失败");
                }
                Files.write(new File(engine,name).toPath(),bytes);
            }
            List<String> install = new ArrayList<>(npm); install.addAll(Arrays.asList("ci","--prefix",engine.getPath(),"--ignore-scripts","--omit=optional",
                "--no-audit","--no-fund","--prefer-offline","--userconfig=/dev/null","--globalconfig="+new File(root,"empty-global.npmrc").getPath(),"--registry=https://registry.npmjs.org"));
            Files.write(new File(root,"empty-global.npmrc").toPath(),new byte[0]);
            run(install, tools, 600, status);
            Files.deleteIfExists(archive.toPath());
            JSONObject installed = new JSONObject(new String(Files.readAllBytes(new File(engine,"node_modules/@mariozechner/pi-coding-agent/package.json").toPath()), StandardCharsets.UTF_8));
            if (!VERSION.equals(installed.getString("version"))) throw new IOException("Agent 版本不匹配");
            Files.write(new File(engine,".verified").toPath(), (hash+"\n"+lockHash).getBytes(StandardCharsets.US_ASCII));
            copyBridge(); return engine;
        }
    }
    private FileLock awaitInstallLock(RandomAccessFile file,Consumer<String> status)throws Exception {
        boolean notified=false;
        while(true){
            check();try{FileLock lock=file.getChannel().tryLock();if(lock!=null)return lock;}catch(java.nio.channels.OverlappingFileLockException busy){}
            if(!notified){status.accept("等待 Agent 引擎准备");notified=true;}Thread.sleep(100);
        }
    }
    private void copyBridge() throws IOException {
        for(String name:Arrays.asList("bridge.mjs","workspace-resources.mjs","session-fork.mjs","tool-code.mjs","attachments.mjs","policy.mjs","context.mjs","context-guide.mjs","context-window.mjs","context-snapshots.mjs","ide-tools.mjs","ui-tools.mjs","gui-tools.mjs","execution-profile.mjs","reasoning-budget.mjs","request-policy.mjs","request-metrics.mjs","request-prefix.mjs"))
            try (InputStream input = context.getAssets().open("ide/agent/"+name)) {
                java.nio.file.Path temp=Files.createTempFile(root.toPath(),".adapter-",".tmp");
                try{Files.copy(input,temp,StandardCopyOption.REPLACE_EXISTING);Files.move(temp,new File(root,name).toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
                finally{Files.deleteIfExists(temp);}
            }
    }
    private static List<String> apt(IdeToolchain tools) {
        return new ArrayList<>(Arrays.asList(new File(tools.prefix,"bin/apt-get").getPath(), "-o", "Dpkg::Options::=--force-confold",
            "-o", "Dpkg::Options::=--force-confdef", "install", "-y"));
    }
    private static void restoreLegacyLz4(File prefix) throws IOException {
        // Existing Termux bootstraps use apt 2.4 linked to .so.1; current lz4 packages
        // retain its C ABI in an unversioned .so. Preserve apt after installing that dependency.
        Path library = new File(prefix,"lib/liblz4.so").toPath();
        Path legacy = new File(prefix,"lib/liblz4.so.1").toPath();
        if (!Files.exists(legacy, LinkOption.NOFOLLOW_LINKS) && Files.isRegularFile(library, LinkOption.NOFOLLOW_LINKS))
            Files.createSymbolicLink(legacy, Paths.get("liblz4.so"));
    }
    private void run(List<String> command, IdeToolchain tools, int seconds, Consumer<String> status) throws Exception {
        check(); job = new File(root, "install-job-" + UUID.randomUUID());
        File owned = job;
        Process process = null;
        try {
            ProcessBuilder builder = new ProcessBuilder(IdeSupervisor.command(context, owned, command)).directory(root).redirectErrorStream(true);
            builder.environment().clear(); builder.environment().putAll(tools.environment(context));
            builder.environment().put("DEBIAN_FRONTEND", "noninteractive");
            builder.environment().put("npm_config_cache", new File(root,"npm-cache").getPath());
            process = builder.start();
            process.getOutputStream().close();
            Process child = process;
            Thread output = new Thread(() -> { try (BufferedReader reader = new BufferedReader(new InputStreamReader(child.getInputStream(), StandardCharsets.UTF_8))) {
                for (String line; (line = reader.readLine()) != null;) { if (!line.isEmpty()) status.accept(line.length()>600 ? line.substring(0,600):line); }
            } catch (IOException ignored) {} }, "ide-agent-install-output"); output.setDaemon(true); output.start();
            long deadline = android.os.SystemClock.elapsedRealtime() + seconds * 1000L;
            while (!process.waitFor(200, TimeUnit.MILLISECONDS)) { check(); if (android.os.SystemClock.elapsedRealtime()>deadline) throw new IOException("Agent 安装超时"); }
            output.join(2000); check();
            if (process.exitValue()!=0) throw new IOException("Agent 安装失败，退出码 " + process.exitValue());
        } finally {
            IdeSupervisor.stop(owned);
            if (process != null && !process.waitFor(6, TimeUnit.SECONDS)) { process.destroy(); if (!process.waitFor(2,TimeUnit.SECONDS)) process.destroyForcibly().waitFor(); }
            job = null;
        }
    }
}
