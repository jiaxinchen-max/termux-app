package com.termux.ui.ide;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.security.MessageDigest;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Iterator;
import java.util.Map;
import java.util.TreeMap;
import org.json.JSONException;
import org.json.JSONObject;

/** Gradle inputs observed during synchronization that can change a cached model. */
final class IdeGradleConfiguration {
    private static final int MAX_FILES = 512;
    private static final int MAX_TREE_ENTRIES = 8192;
    private static final long MAX_BYTES = 32L * 1024 * 1024;
    private static final String REPORT = "configuration-inputs.json";

    private IdeGradleConfiguration() { }

    static File userHome(File filesDirectory) {
        return new File(filesDirectory, "home/.gradle");
    }

    static File prepare(Context context, File job, File project) throws Exception {
        try (InputStream script = context.getAssets().open("ide/configuration-inputs.gradle")) {
            return prepare(job, project, read(script, 16384));
        }
    }

    static File prepare(File job, File project, String template) throws IOException {
        File init = new File(job, "configuration-inputs.gradle");
        String script = template.replace("@@PROJECT@@", IdeGradleResourceInputs.groovyLiteral(project.getCanonicalPath()))
            .replace("@@OUTPUT@@", IdeGradleResourceInputs.groovyLiteral(new File(job, REPORT).getAbsolutePath()));
        Files.write(init.toPath(), script.getBytes(StandardCharsets.UTF_8));
        return init;
    }

    static String fingerprintUserHome(File home) throws Exception {
        TreeMap<String, File> inputs = new TreeMap<>();
        File properties = new File(home, "gradle.properties");
        if (properties.isFile()) inputs.put(properties.getName(), properties);
        // Gradle chooses the first root init script, then runs matching init.d files in path order.
        File init = new File(home, "init.gradle");
        if (!init.isFile()) init = new File(home, "init.gradle.kts");
        if (init.isFile()) inputs.put(init.getName(), init);
        File directory = new File(home, "init.d");
        if (directory.isDirectory()) {
            File[] scripts = directory.listFiles(file -> file.isFile()
                && (file.getName().endsWith(".gradle") || file.getName().endsWith(".gradle.kts")));
            if (scripts == null || scripts.length > MAX_FILES - inputs.size())
                throw new IOException("Cannot inventory Gradle user init scripts");
            for (File script : scripts) inputs.put("init.d/" + script.getName(), script);
        }
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        Hashes hashes = new Hashes();
        for (Map.Entry<String, File> input : inputs.entrySet()) {
            File real = input.getValue().getCanonicalFile();
            IdeModelFingerprint.frame(digest, input.getKey());
            IdeModelFingerprint.frame(digest, real.getPath());
            IdeModelFingerprint.frame(digest, hashes.file(real));
        }
        return IdeModelFingerprint.hex(digest.digest());
    }

    static JSONObject observed(File job, File project, String userHomeFingerprint) throws Exception {
        File report = new File(job, REPORT);
        JSONObject files = new JSONObject();
        boolean observed = report.isFile();
        String gradleVersion = "";
        boolean fileAccessObserved = false;
        if (observed) {
            JSONObject result;
            try (InputStream input = new FileInputStream(report)) {
                result = new JSONObject(read(input, 1024 * 1024));
            }
            if (result.getInt("schemaVersion") != 1 || !project.getCanonicalPath().equals(result.getString("project"))
                    || result.getBoolean("invalid"))
                throw new IOException("Gradle external inputs could not be captured consistently. Synchronize again.");
            files = result.getJSONObject("files");
            gradleVersion = result.optString("gradleVersion");
            fileAccessObserved = result.optBoolean("fileAccessObserved");
        }
        return new JSONObject().put("schemaVersion", 1).put("userHomeFingerprint", userHomeFingerprint)
            .put("scriptsObserved", observed).put("fileAccessObserved", fileAccessObserved)
            .put("gradleVersion", gradleVersion).put("files", files);
    }

    static boolean isCurrent(JSONObject snapshot, File home) throws Exception {
        try {
            if (snapshot == null || snapshot.getInt("schemaVersion") != 1
                    || !snapshot.getString("userHomeFingerprint").equals(fingerprintUserHome(home))) return false;
            JSONObject files = snapshot.getJSONObject("files");
            if (files.length() > MAX_FILES) return false;
            Hashes hashes = new Hashes();
            for (Iterator<String> keys = files.keys(); keys.hasNext();) {
                String name = keys.next();
                File path = new File(name);
                if (name.length() > 4096 || !path.isAbsolute()
                        || !name.equals(path.toPath().normalize().toString())) return false;
                File real = path.getCanonicalFile();
                JSONObject recorded = files.getJSONObject(name);
                if (!real.getPath().equals(recorded.getString("real"))) return false;
                if (recorded.has("entryKind") && !entryKind(real).equals(recorded.getString("entryKind"))) return false;
                String kind = recorded.optString("kind", "file");
                String checksum;
                if (kind.equals("file")) checksum = hashes.file(real);
                else if (kind.equals("tree")) checksum = hashes.tree(real);
                else if (kind.equals("entry")) checksum = entryKind(real);
                else if (kind.equals("directory")) checksum = hashes.directory(real);
                else return false;
                if (!checksum.equals(recorded.getString("sha256"))) return false;
            }
            return true;
        } catch (InterruptedIOException cancelled) {
            throw cancelled;
        } catch (IOException | JSONException unreadable) {
            return false;
        }
    }

    private static String entryKind(File file) {
        if (file.isFile()) return "file";
        if (file.isDirectory()) return "directory";
        return file.exists() ? "other" : "-";
    }

    private static String read(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            IdeModelFingerprint.checkCancelled();
            if (output.size() + count > limit) throw new IOException("Gradle configuration report size limit");
            output.write(buffer, 0, count);
        }
        return new String(output.toByteArray(), StandardCharsets.UTF_8);
    }

    private static final class Hashes {
        private long bytes;
        private int entries;
        private final byte[] buffer = new byte[8192];

        String file(File real) throws Exception {
            IdeModelFingerprint.checkCancelled();
            if (!real.isFile()) return "-";
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input = Files.newInputStream(real.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                int count;
                while ((count = input.read(buffer)) != -1) {
                    IdeModelFingerprint.checkCancelled();
                    bytes += count;
                    if (bytes > MAX_BYTES) throw new IOException("External Gradle input size limit");
                    digest.update(buffer, 0, count);
                }
            }
            return IdeModelFingerprint.hex(digest.digest());
        }

        String directory(File root) throws Exception {
            IdeModelFingerprint.checkCancelled();
            if (!root.isDirectory()) return entryKind(root);
            String[] names = root.list();
            if (names == null || names.length > MAX_TREE_ENTRIES - entries)
                throw new IOException("Gradle directory inventory limit");
            entries += names.length;
            Arrays.sort(names);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (String name : names) IdeModelFingerprint.frame(digest, name);
            return IdeModelFingerprint.hex(digest.digest());
        }

        String tree(File root) throws Exception {
            if (!root.exists()) return "-";
            if (!root.isDirectory()) throw new IOException("Build logic source root is not a directory");
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            ArrayDeque<File> pending = new ArrayDeque<>();
            pending.add(root);
            while (!pending.isEmpty()) {
                IdeModelFingerprint.checkCancelled();
                File entry = pending.removeFirst();
                if (++entries > MAX_TREE_ENTRIES || !entry.equals(entry.getCanonicalFile()))
                    throw new IOException("Cannot inventory build logic source tree");
                IdeModelFingerprint.frame(digest, root.toPath().relativize(entry.toPath()).toString());
                if (entry.isDirectory()) {
                    IdeModelFingerprint.frame(digest, "directory");
                    File[] children = entry.listFiles();
                    if (children == null || children.length > MAX_TREE_ENTRIES - entries - pending.size())
                        throw new IOException("Build logic source inventory limit");
                    Arrays.sort(children, Comparator.comparing(File::getName));
                    pending.addAll(Arrays.asList(children));
                } else if (entry.isFile()) {
                    IdeModelFingerprint.frame(digest, file(entry));
                } else {
                    throw new IOException("Unsupported build logic source entry");
                }
            }
            return IdeModelFingerprint.hex(digest.digest());
        }
    }
}
