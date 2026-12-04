package com.termux.ui.ide;

import android.content.Context;
import android.os.Build;
import com.termux.ide.plugin.api.SyntaxPlugin;
import com.termux.ui.components.DownloadControl;
import com.termux.ui.components.HttpConnectionFactory;
import dalvik.system.DexClassLoader;
import java.io.*;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import java.util.jar.*;

/** Worker-only, host-pinned Android syntax DEX/JNI. Never loads project-provided code. */
final class IdeSyntaxPlugins {
    static final String COMPONENT = "treesitter", ATTRIBUTE = "Termux-Syntax-Protocol";
    private static final String ENTRY = "com.termux.ide.treesitter.SnapshotSyntax";
    private static final Set<String> LIBRARIES = new HashSet<>(Arrays.asList(
        "libandroid-tree-sitter.so", "libtree-sitter-java.so", "libtree-sitter-json.so",
        "libtree-sitter-kotlin.so", "libtree-sitter-log.so", "libtree-sitter-xml.so"));
    private static final Set<String> ABIS = new HashSet<>(Arrays.asList("arm64-v8a", "armeabi-v7a", "x86", "x86_64"));
    private static String loadedSha;
    private static SyntaxPlugin loaded;

    static SyntaxPlugin prepare(Context context, DownloadControl control, IdeToolingRuntime.Progress progress) throws Exception {
        return prepare(context, pin(context), control, progress, url -> (java.net.HttpURLConnection) url.openConnection());
    }

    static IdeToolingRuntime.Pin pin(Context context) throws IOException {
        try (InputStream input = context.getAssets().open("ide/syntax/component.properties")) {
            return new IdeToolingRuntime.Pin(input, COMPONENT, ATTRIBUTE);
        }
    }

    static synchronized SyntaxPlugin prepare(Context context, IdeToolingRuntime.Pin pin, DownloadControl control,
            IdeToolingRuntime.Progress progress, HttpConnectionFactory connections) throws Exception {
        if (Build.VERSION.SDK_INT < 26) throw new IOException("Syntax plugin requires Android 8 or newer");
        if (!COMPONENT.equals(pin.component) || !ATTRIBUTE.equals(pin.protocolAttribute)
                || pin.size > 8L * 1024 * 1024 || !pin.toolingSha256.isEmpty())
            throw new IOException("Invalid syntax plugin pin");
        check(control);
        File installed = IdeToolingRuntime.prepare(new File(context.getFilesDir(), "ide-components"), pin, control, progress, connections);
        check(control);
        if (!IdeToolingRuntime.valid(installed, pin)) throw new IOException("Invalid installed syntax plugin");
        if (pin.sha256.equals(loadedSha)) return loaded;
        File root = new File(context.getCodeCacheDir(), "ide-syntax-plugins/" + pin.sha256);
        if (!root.isDirectory() && !root.mkdirs()) throw new IOException("Cannot create syntax code cache");
        String abi = processAbi();
        File library = new File(root, abi);
        if (!library.isDirectory() && !library.mkdirs()) throw new IOException("Cannot create syntax JNI cache");
        Set<String> names = new HashSet<>(), selected = new HashSet<>();
        long total = 0;
        try (JarFile jar = new JarFile(installed)) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                check(control);
                JarEntry entry = entries.nextElement(); String name = entry.getName();
                if (!names.add(name) || names.size() > 96 || !allowed(name)
                        || entry.getSize() < 0 || entry.getSize() > 8L * 1024 * 1024
                        || (total += entry.getSize()) > 40L * 1024 * 1024)
                    throw new IOException("Invalid syntax archive entry: " + name);
                if (name.startsWith("lib/" + abi + "/")) {
                    String filename = name.substring(name.lastIndexOf('/') + 1);
                    byte[] bytes;
                    try (InputStream input = jar.getInputStream(entry)) { bytes = read(input, entry.getSize(), control); }
                    if (bytes.length < 20 || bytes[0] != 0x7f || bytes[1] != 'E' || bytes[2] != 'L' || bytes[3] != 'F')
                        throw new IOException("Invalid syntax ELF");
                    installBytes(new File(library, filename), bytes);
                    selected.add(filename);
                }
            }
        }
        if (!names.contains("classes.dex") || !selected.equals(LIBRARIES)) throw new IOException("Incomplete syntax ABI: " + abi);
        check(control);
        File code = new File(root, "plugin.jar");
        if (!IdeToolingRuntime.valid(code, pin)) {
            File temporary = File.createTempFile("pending-", ".jar", root);
            try {
                try (FileOutputStream output = new FileOutputStream(temporary); InputStream input = new FileInputStream(installed)) {
                    if (!temporary.setReadOnly()) throw new IOException("Cannot protect syntax code");
                    byte[] buffer = new byte[32768]; int n;
                    while ((n = input.read(buffer)) != -1) { check(control); output.write(buffer, 0, n); }
                    output.getFD().sync();
                }
                if (!IdeToolingRuntime.valid(temporary, pin) || !temporary.renameTo(code)) throw new IOException("Cannot install syntax code");
            } finally { if (temporary.exists()) temporary.delete(); }
        }
        if (!code.setReadOnly()) throw new IOException("Cannot protect installed syntax code");
        check(control);
        DexClassLoader loader = new DexClassLoader(code.getPath(), root.getPath(), library.getPath(), SyntaxPlugin.class.getClassLoader());
        Class<?> type = loader.loadClass(ENTRY);
        if (type.getClassLoader() != loader) throw new IOException("Syntax implementation leaked into host");
        Object candidate = type.getDeclaredConstructor().newInstance();
        if (!(candidate instanceof SyntaxPlugin) || ((SyntaxPlugin)candidate).protocol() != 1) throw new IOException("Invalid syntax ABI");
        loaded = (SyntaxPlugin)candidate; loadedSha = pin.sha256;
        return loaded;
    }

    static boolean allowed(String name) {
        if (Arrays.asList("classes.dex", "META-INF/MANIFEST.MF", "LICENSE.txt", "LICENSE-LGPL-2.1.txt", "NOTICE.txt").contains(name)) return true;
        if (name.matches("queries/(java|xml|json|kt|log)/(highlights|locals|blocks|brackets|indents)\\.scm")) return true;
        if (name.matches("schemes/(java|xml|json|kotlin|log)\\.json")) return true;
        if (name.matches("licenses/(android-tree-sitter|tree-sitter-lib|java|json|kotlin|xml|nvim-treesitter)\\.txt")) return true;
        String[] parts = name.split("/", -1);
        return parts.length == 3 && parts[0].equals("lib") && ABIS.contains(parts[1]) && LIBRARIES.contains(parts[2]);
    }

    private static String processAbi() throws IOException {
        boolean bits64 = android.os.Process.is64Bit();
        for (String abi : Build.SUPPORTED_ABIS)
            if (ABIS.contains(abi) && bits64 == (abi.equals("arm64-v8a") || abi.equals("x86_64"))) return abi;
        throw new IOException("Unsupported syntax process ABI");
    }
    private static void installBytes(File target, byte[] bytes) throws Exception {
        if (target.isFile() && target.length() == bytes.length && MessageDigest.isEqual(Files.readAllBytes(target.toPath()), bytes)) {
            if (!target.setReadOnly()) throw new IOException("Cannot protect syntax JNI");
            return;
        }
        File temporary = File.createTempFile("pending-", ".so", target.getParentFile());
        try {
            try (FileOutputStream output = new FileOutputStream(temporary)) {
                if (!temporary.setReadOnly()) throw new IOException("Cannot protect syntax JNI");
                output.write(bytes); output.getFD().sync();
            }
            if (!temporary.renameTo(target)) throw new IOException("Cannot install syntax JNI");
        } finally { if (temporary.exists()) temporary.delete(); }
    }
    private static byte[] read(InputStream input, long size, DownloadControl control) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(); byte[] buffer = new byte[32768]; int n;
        while ((n = input.read(buffer)) != -1) { check(control); if (bytes.size() + n > size) throw new IOException("Syntax entry grew"); bytes.write(buffer, 0, n); }
        if (bytes.size() != size) throw new IOException("Truncated syntax JNI");
        return bytes.toByteArray();
    }
    private static void check(DownloadControl control) throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted() || control.currentDecision() != DownloadControl.Decision.CONTINUE)
            throw new InterruptedIOException("Syntax preparation cancelled");
    }
    private IdeSyntaxPlugins() {}
}
