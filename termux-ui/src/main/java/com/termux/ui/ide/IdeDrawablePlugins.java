package com.termux.ui.ide;

import android.content.Context;
import com.termux.ide.plugin.api.DrawablePlugin;
import com.termux.ui.components.DownloadControl;
import com.termux.ui.components.HttpConnectionFactory;
import dalvik.system.DexClassLoader;
import java.io.*;
import java.util.Enumeration;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/** Called off the UI thread with a host-owned pin. No project path or project-supplied code. */
final class IdeDrawablePlugins {
    static final String COMPONENT = "designer-drawables";
    static final String ATTRIBUTE = "Termux-Drawable-Protocol";
    private static final String ENTRY = "com.termux.ide.designer.drawables.VectorDrawablePlugin";
    private static String loadedSha;
    private static DrawablePlugin loaded;

    static DrawablePlugin prepare(Context context, DownloadControl control, IdeToolingRuntime.Progress progress) throws Exception {
        return prepare(context, pin(context), control, progress, url -> (java.net.HttpURLConnection) url.openConnection());
    }

    static IdeToolingRuntime.Pin pin(Context context) throws IOException {
        try (InputStream input = context.getAssets().open("ide/drawables/component.properties")) {
            return new IdeToolingRuntime.Pin(input, COMPONENT, ATTRIBUTE);
        }
    }

    static synchronized DrawablePlugin prepare(Context context, IdeToolingRuntime.Pin pin,
            DownloadControl control, IdeToolingRuntime.Progress progress,
            HttpConnectionFactory connections) throws Exception {
        if (!COMPONENT.equals(pin.component) || !ATTRIBUTE.equals(pin.protocolAttribute) ||
                pin.size > 2L * 1024 * 1024 || !pin.toolingSha256.isEmpty())
            throw new IOException("Invalid drawable plugin pin");
        File installed = IdeToolingRuntime.prepare(new File(context.getFilesDir(), "ide-components"),
                pin, control, progress, connections);
        if (control.currentDecision() != DownloadControl.Decision.CONTINUE || Thread.currentThread().isInterrupted())
            throw new InterruptedException("Drawable plugin loading cancelled");
        if (!IdeToolingRuntime.valid(installed, pin)) throw new IOException("Invalid installed drawable plugin");
        if (pin.sha256.equals(loadedSha)) return loaded;
        try (JarFile jar = new JarFile(installed)) {
            if (jar.getEntry("classes.dex") == null) throw new IOException("Drawable plugin has no DEX");
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (!name.equals("classes.dex") && !name.equals("META-INF/MANIFEST.MF") &&
                        !name.equals("LICENSE.txt") && !name.equals("NOTICE.txt") && !parserResource(name))
                    throw new IOException("Unexpected drawable plugin entry: " + name);
            }
        }
        File directory = new File(context.getCodeCacheDir(), "ide-drawable-plugins");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot create plugin code cache");
        File dex = new File(directory, pin.sha256 + ".jar");
        if (!IdeToolingRuntime.valid(dex, pin)) {
            File temporary = File.createTempFile("pending-", ".jar", directory);
            try {
                // Android 14+: mark code read-only BEFORE writing through the already-open descriptor.
                try (FileOutputStream output = new FileOutputStream(temporary);
                     InputStream input = new FileInputStream(installed)) {
                    if (!temporary.setReadOnly()) throw new IOException("Cannot protect plugin code");
                    byte[] buffer = new byte[32768]; int n;
                    while ((n = input.read(buffer)) != -1) output.write(buffer, 0, n);
                    output.getFD().sync();
                }
                if (!IdeToolingRuntime.valid(temporary, pin) || !temporary.renameTo(dex))
                    throw new IOException("Cannot install verified plugin code");
            } finally { if (temporary.exists() && !temporary.delete()) temporary.deleteOnExit(); }
        }
        if (!dex.setReadOnly()) throw new IOException("Cannot protect installed plugin code");
        ClassLoader parent = DrawablePlugin.class.getClassLoader();
        DexClassLoader loader = new DexClassLoader(dex.getPath(), directory.getPath(), null, parent);
        Class<?> type = loader.loadClass(ENTRY);
        if (type.getClassLoader() != loader) throw new IOException("Drawable implementation leaked into host");
        Object candidate = type.getDeclaredConstructor().newInstance();
        if (!(candidate instanceof DrawablePlugin) || ((DrawablePlugin) candidate).protocol() != 1)
            throw new IOException("Incompatible drawable plugin ABI");
        loaded = (DrawablePlugin) candidate; loadedSha = pin.sha256;
        return loaded;
    }

    private static boolean parserResource(String name) {
        // The entire payload is already checked against the host-owned SHA/size pin.
        // Restrict classloader resources to the fixed relocated JAXP bundle paths.
        return !name.contains("..") && name.endsWith(".properties") &&
            (name.startsWith("jaxp/sun/org/apache/xerces/internal/impl/xpath/regex/message") ||
             name.startsWith("jaxp/sun/org/apache/xml/internal/serializer/") ||
             name.equals("jaxp/sun/org/apache/xalan/internal/res/XSLTInfo.properties"));
    }

    private IdeDrawablePlugins() { }
}
