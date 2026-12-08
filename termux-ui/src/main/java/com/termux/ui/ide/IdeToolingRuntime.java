package com.termux.ui.ide;

import android.content.Context;
import android.util.AtomicFile;
import com.termux.ui.components.*;
import com.termux.ui.data.FileComponentTaskRepository;
import com.termux.ui.domain.ComponentTask;
import com.termux.ui.domain.ComponentTaskState;
import java.io.*;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Properties;
import java.util.jar.JarFile;

/** Uses shared component downloading with IDE-owned tasks; no Wine installation gate or runtime. */
final class IdeToolingRuntime {
    private static final java.util.Map<String, java.util.Map<String, Object>> VERIFIED =
        new java.util.LinkedHashMap<String, java.util.Map<String, Object>>(16, .75f, true) {
            @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, java.util.Map<String, Object>> eldest) {
                return size() > 32;
            }
        };
    private static final int PROTOCOL = 1;
    private static final java.util.concurrent.locks.ReentrantLock INSTALLATION = new java.util.concurrent.locks.ReentrantLock();
    private static final java.util.concurrent.locks.ReentrantLock TOOLING_PREPARATION = new java.util.concurrent.locks.ReentrantLock();
    private static final java.util.concurrent.locks.ReentrantLock JAVA_PREPARATION = new java.util.concurrent.locks.ReentrantLock();
    private static final java.util.concurrent.locks.ReentrantLock XML_PREPARATION = new java.util.concurrent.locks.ReentrantLock();
    static final class Pin {
        final String sha256, url, toolingSha256;
        final String component, protocolAttribute;
        final long size;
        final int version;
        Pin(InputStream input) throws IOException {
            this(input, "tooling", "Termux-Tooling-Protocol");
        }
        Pin(InputStream input, String component, String protocolAttribute) throws IOException {
            this.component = component; this.protocolAttribute = protocolAttribute;
            Properties p = new Properties(); p.load(input);
            try {
                sha256 = p.getProperty("sha256", ""); url = p.getProperty("url", "");
                toolingSha256 = p.getProperty("toolingSha256", "");
                size = Long.parseLong(p.getProperty("size", "0"));
                version = Integer.parseInt(p.getProperty("version", "0"));
                if (!sha256.matches("[0-9a-f]{64}") || size < 1 || size > 64L * 1024 * 1024
                    || (!toolingSha256.isEmpty() && !toolingSha256.matches("[0-9a-f]{64}"))
                    || version < 1 || !"1".equals(p.getProperty("schemaVersion"))
                    || Integer.parseInt(p.getProperty("protocol", "0")) != PROTOCOL
                    || !url.startsWith("https://github.com/jiaxinchen-max/termux-app-packages/releases/download/"))
                    throw new IOException("Invalid IDE component pin");
            } catch (NumberFormatException e) { throw new IOException("Invalid IDE component pin", e); }
        }
    }
    private static final java.util.concurrent.locks.ReentrantLock LOG_PREPARATION = new java.util.concurrent.locks.ReentrantLock();
    static File prepareLogSender(Context context, DownloadControl control, Progress progress) throws Exception {
        while (!LOG_PREPARATION.tryLock(200, java.util.concurrent.TimeUnit.MILLISECONDS)) check(control);
        try (InputStream input = context.getAssets().open("ide/logsender/component.properties")) {
            return prepare(new File(context.getFilesDir(), "ide-components"), new Pin(input,"logsender","Termux-LogSender-Protocol"),control,progress,url -> (HttpURLConnection)url.openConnection());
        } finally { LOG_PREPARATION.unlock(); }
    }
    interface Progress { void update(long downloaded, long total) throws IOException; }
    static File prepare(Context context, DownloadControl control, Progress progress) throws Exception {
        while (!TOOLING_PREPARATION.tryLock(200, java.util.concurrent.TimeUnit.MILLISECONDS)) check(control);
        try {
            check(control);
            Pin pin;
            try (InputStream input = context.getAssets().open("ide/tooling/component.properties")) { pin = new Pin(input); }
            return prepare(new File(context.getFilesDir(), "ide-components"), pin, control, progress,
                url -> (HttpURLConnection) url.openConnection());
        } finally { TOOLING_PREPARATION.unlock(); }
    }
    static File prepareJava(Context context, DownloadControl control, Progress progress) throws Exception {
        while (!JAVA_PREPARATION.tryLock(200, java.util.concurrent.TimeUnit.MILLISECONDS)) check(control);
        try {
            check(control);
            Pin pin;
            try (InputStream input = context.getAssets().open("ide/java/component.properties")) {
                pin = new Pin(input, "java-language", "Termux-Java-Language-Protocol");
            }
            return prepare(new File(context.getFilesDir(), "ide-components"), pin, control, progress,
                url -> (HttpURLConnection) url.openConnection());
        } finally { JAVA_PREPARATION.unlock(); }
    }
    static File[] prepareXml(Context context, DownloadControl control, Progress progress) throws Exception {
        while (!XML_PREPARATION.tryLock(200, java.util.concurrent.TimeUnit.MILLISECONDS)) check(control);
        try {
            check(control);
            Pin xmlPin, toolingPin;
            try (InputStream input = context.getAssets().open("ide/xml/component.properties")) {
                xmlPin = new Pin(input, "xml-language", "Termux-XML-Language-Protocol");
            }
            try (InputStream input = context.getAssets().open("ide/tooling/component.properties")) { toolingPin = new Pin(input); }
            if (!toolingPin.sha256.equals(xmlPin.toolingSha256)) throw new IOException("Incompatible XML tooling dependency");
            File tooling;
            while (!TOOLING_PREPARATION.tryLock(200, java.util.concurrent.TimeUnit.MILLISECONDS)) check(control);
            try {
                tooling = prepare(new File(context.getFilesDir(), "ide-components"), toolingPin, control, progress,
                    url -> (HttpURLConnection) url.openConnection());
            } finally { TOOLING_PREPARATION.unlock(); }
            File xml = prepare(new File(context.getFilesDir(), "ide-components"), xmlPin, control, progress,
                url -> (HttpURLConnection) url.openConnection());
            return new File[] {xml, tooling};
        } finally { XML_PREPARATION.unlock(); }
    }
    private static final java.util.concurrent.locks.ReentrantLock RESOURCES_PREPARATION = new java.util.concurrent.locks.ReentrantLock();
    private static final java.util.concurrent.locks.ReentrantLock TEMPLATES_PREPARATION = new java.util.concurrent.locks.ReentrantLock();
    static File[] prepareTemplates(Context context, DownloadControl control, Progress progress) throws Exception {
        while (!TEMPLATES_PREPARATION.tryLock(200, java.util.concurrent.TimeUnit.MILLISECONDS)) check(control);
        try {
            String[] names = {"templates", "xml", "tooling", "java"};
            String[] components = {"templates", "xml-language", "tooling", "java-language"};
            String[] protocols = {"Termux-Templates-Protocol", "Termux-XML-Language-Protocol", "Termux-Tooling-Protocol", "Termux-Java-Language-Protocol"};
            File[] jars = new File[names.length];
            Pin[] pins = new Pin[names.length];
            for (int i = 0; i < names.length; i++) {
                try (InputStream input = context.getAssets().open("ide/" + names[i] + "/component.properties")) {
                    pins[i] = new Pin(input, components[i], protocols[i]);
                }
                jars[i] = prepare(new File(context.getFilesDir(), "ide-components"), pins[i], control, progress,
                    url -> (HttpURLConnection) url.openConnection());
            }
            try (JarFile jar = new JarFile(jars[0])) {
                for (int i = 1; i < names.length; i++)
                    if (!pins[i].sha256.equals(jar.getManifest().getMainAttributes().getValue("Termux-" + names[i] + "-SHA256")))
                        throw new IOException("Incompatible template engine dependency");
            }
            return jars;
        } finally { TEMPLATES_PREPARATION.unlock(); }
    }
    static File prepareResources(Context context,DownloadControl control,Progress progress)throws Exception{
        while(!RESOURCES_PREPARATION.tryLock(200,java.util.concurrent.TimeUnit.MILLISECONDS))check(control);
        try(InputStream input=context.getAssets().open("ide/resources/component.properties")){
            return prepare(new File(context.getFilesDir(),"ide-components"),new Pin(input,"resource-merger","Termux-Resources-Protocol"),control,progress,url->(HttpURLConnection)url.openConnection());
        }finally{RESOURCES_PREPARATION.unlock();}
    }
    static File prepareTemplateGallery(Context context, DownloadControl control, Progress progress) throws Exception {
        try (InputStream input = context.getAssets().open("ide/templates/gallery.properties")) {
            return prepareArchive(context, new Pin(input, "template-gallery", "Termux-Template-Gallery-Protocol"), control, progress);
        }
    }
    static File prepareDebugAgent(Context context, DownloadControl control, Progress progress) throws Exception {
        try (InputStream input = context.getAssets().open("ide/debug/component.properties")) {
            return prepareArchive(context, new Pin(input, "debug-agent", "Termux-Debug-Agent-Protocol"), control, progress);
        }
    }
    static File prepareArchive(Context context, Pin pin, DownloadControl control, Progress progress) throws Exception {
        return prepare(new File(context.getFilesDir(), "ide-components"), pin, control, progress,
            url -> (HttpURLConnection) url.openConnection());
    }
    static File prepare(File root, Pin pin, DownloadControl control, Progress progress,
                        HttpConnectionFactory connections) throws Exception {
        // A template dependency can share a destination with a language-service or toolchain request.
        while (!INSTALLATION.tryLock(200, java.util.concurrent.TimeUnit.MILLISECONDS)) check(control);
        try { return install(root, pin, control, progress, connections); }
        finally { INSTALLATION.unlock(); }
    }
    private static File install(File root, Pin pin, DownloadControl control, Progress progress,
                                HttpConnectionFactory connections) throws Exception {
        check(control);
        File directory = new File(root, "install");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot create IDE component storage");
        AtomicFile target = new AtomicFile(new File(directory, pin.component + "-" + pin.sha256 + ".jar"));
        // Recover AtomicFile backup before verification. Never execute the external download cache.
        try (InputStream ignored = target.openRead()) {
            if (valid(target.getBaseFile(), pin)) { progress.update(pin.size, pin.size); return target.getBaseFile(); }
        } catch (FileNotFoundException ignored) { }
        FileComponentTaskRepository repository = new FileComponentTaskRepository(new File(root, "tasks"));
        // A stable identity enables HTTP range/cached payload reuse after cancellation or process death.
        ComponentTask task = ComponentTask.queued(pin.component + "-" + pin.sha256, "ide-" + pin.component, pin.version,
            pin.url, pin.size, pin.sha256);
        repository.save(task);
        ComponentDownloader downloader = new ComponentDownloader(repository, new File(root, "downloads"), connections);
        ComponentDownloadResult result = downloader.download(task, control, updated -> {
            try { progress.update(updated.getDownloadedBytes(), pin.size); }
            catch (IOException e) { throw new java.io.UncheckedIOException(e); }
        });
        check(control);
        if (result.getTask().getState() != ComponentTaskState.VERIFIED || result.getArtifact() == null)
            throw new IOException("IDE component download did not finish. Run sync again to retry.");
        if (!valid(result.getArtifact(), pin)) throw new IOException("IDE component checksum or protocol mismatch");
        FileOutputStream output = null;
        try (InputStream input = new FileInputStream(result.getArtifact())) {
            output = target.startWrite();
            MessageDigest copied = MessageDigest.getInstance("SHA-256");
            byte[] bytes = new byte[32768]; int n; long count = 0;
            while ((n = input.read(bytes)) != -1) {
                check(control); count += n;
                if (count > pin.size) throw new IOException("IDE component size changed");
                copied.update(bytes, 0, n); output.write(bytes, 0, n);
            }
            StringBuilder sha = new StringBuilder();
            for (byte b : copied.digest()) sha.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
            if (count != pin.size || !pin.sha256.equals(sha.toString()))
                throw new IOException("IDE installed component verification failed");
            check(control); target.finishWrite(output); output = null;
        } catch (Exception e) { target.failWrite(output); throw e; }
        return target.getBaseFile();
    }
    static boolean valid(File file, Pin pin) throws Exception {
        if (!file.isFile() || file.length() != pin.size) return false;
        String key = file.getCanonicalPath() + "\n" + pin.sha256 + "\n" + pin.protocolAttribute + "\n" + pin.toolingSha256;
        java.util.Map<String, Object> before = fileState(file);
        synchronized (VERIFIED) {
            if (before != null && before.equals(VERIFIED.get(key))) return true;
            VERIFIED.remove(key);
        }
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream input = new FileInputStream(file)) {
            byte[] bytes = new byte[32768]; int n;
            while ((n = input.read(bytes)) != -1) digest.update(bytes, 0, n);
        }
        StringBuilder sha = new StringBuilder();
        for (byte b : digest.digest()) sha.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
        if (!pin.sha256.equals(sha.toString())) return false;
        try (JarFile jar = new JarFile(file)) {
            boolean verified = jar.getManifest() != null && Integer.toString(PROTOCOL).equals(
                jar.getManifest().getMainAttributes().getValue(pin.protocolAttribute)) &&
                (pin.toolingSha256.isEmpty() || pin.toolingSha256.equals(
                    jar.getManifest().getMainAttributes().getValue("Termux-Tooling-SHA256")));
            if (!verified) return false;
        }
        java.util.Map<String, Object> after = fileState(file);
        if (before != null && !before.equals(after)) return false;
        if (before != null) synchronized (VERIFIED) { VERIFIED.put(key, before); }
        return true;
    }
    private static java.util.Map<String, Object> fileState(File file) {
        if (android.os.Build.VERSION.SDK_INT < 26) return null;
        try {
            java.util.Map<String, Object> state = java.nio.file.Files.readAttributes(file.toPath(),
                "unix:dev,ino,ctime,lastModifiedTime,size,isRegularFile", java.nio.file.LinkOption.NOFOLLOW_LINKS);
            Object changed = state.get("ctime");
            if (!(changed instanceof java.nio.file.attribute.FileTime)) return null;
            long age = System.currentTimeMillis() - ((java.nio.file.attribute.FileTime) changed).toMillis();
            // Fresh writes can share a coarse filesystem clock tick. Never memoize that window.
            return age >= 2000 && Boolean.TRUE.equals(state.get("isRegularFile")) ? state : null;
        } catch (IOException | UnsupportedOperationException | IllegalArgumentException unavailable) {
            // Providers without nanosecond change time always perform the full validation.
            return null;
        }
    }
    private static void check(DownloadControl control) throws InterruptedException {
        if (Thread.currentThread().isInterrupted() || control.currentDecision() != DownloadControl.Decision.CONTINUE)
            throw new InterruptedException("IDE component preparation cancelled");
    }
    private IdeToolingRuntime() { }
}
