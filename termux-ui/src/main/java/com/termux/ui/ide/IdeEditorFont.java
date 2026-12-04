package com.termux.ui.ide;

import android.graphics.Typeface;
import android.content.Context;
import android.util.AtomicFile;
import com.termux.shared.termux.TermuxConstants;
import java.io.*;
import java.security.MessageDigest;
import java.util.*;

/** AndroidIDE's optional font.ttf preference, using Termux's existing custom font file. */
public final class IdeEditorFont {
    private static final long MAX_BYTES = 8L * 1024 * 1024;
    private IdeEditorFont() { }
    public static Typeface load(Context context, boolean enabled) {
        return load(TermuxConstants.TERMUX_FONT_FILE, new File(context.getCacheDir(), "ide-editor-fonts"), enabled);
    }
    static synchronized Typeface load(File file, File directory, boolean enabled) {
        if (!enabled || !file.isFile() || file.length() < 12 || file.length() > MAX_BYTES) return Typeface.MONOSPACE;
        File target = null;
        try {
            byte[] bytes = read(file);
            // Reject obvious non-font data before entering Android's native font loader.
            try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes))) {
                int signature = input.readInt();
                if (signature != 0x00010000 && signature != 0x4f54544f && signature != 0x74746366
                        && signature != 0x74727565) return Typeface.MONOSPACE;
            }
            StringBuilder hash = new StringBuilder();
            for (byte value : MessageDigest.getInstance("SHA-256").digest(bytes)) hash.append(String.format(Locale.ROOT, "%02x", value));
            directory = directory.getCanonicalFile();
            if (!directory.isDirectory() && !directory.mkdirs()) return Typeface.MONOSPACE;
            target = new File(directory, "font-" + hash + ".ttf");
            if (!target.equals(target.getCanonicalFile())) return Typeface.MONOSPACE;
            AtomicFile atomic = new AtomicFile(target);
            // Android caches typefaces by path. A content-addressed snapshot makes
            // replacement of ~/.termux/font.ttf take effect, including malformed replacements.
            boolean valid = false;
            try (InputStream ignored = atomic.openRead()) { valid = Arrays.equals(bytes, read(target)); }
            catch (IOException ignored) { }
            if (!valid) {
                FileOutputStream output = null;
                try { output = atomic.startWrite(); output.write(bytes); atomic.finishWrite(output); }
                catch (IOException error) { atomic.failWrite(output); throw error; }
            }
            Typeface font = android.os.Build.VERSION.SDK_INT >= 26 ? new Typeface.Builder(target).build()
                : Typeface.createFromFile(target);
            // createFromFile may return DEFAULT for a malformed existing file instead of throwing.
            if (font == null || font == Typeface.DEFAULT) {
                atomic.delete(); return Typeface.MONOSPACE;
            }
            target.setLastModified(System.currentTimeMillis());
            prune(directory, target);
            return font;
        } catch (Exception error) {
            if (target != null) new AtomicFile(target).delete();
            return Typeface.MONOSPACE;
        }
    }
    private static byte[] read(File file) throws IOException {
        if (file.length() > MAX_BYTES) throw new IOException("Editor font exceeds size limit");
        try (InputStream input = new FileInputStream(file); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192]; int count;
            while ((count = input.read(buffer)) != -1) {
                if (output.size() + count > MAX_BYTES) throw new IOException("Editor font grew beyond limit");
                output.write(buffer, 0, count);
            }
            if (output.size() < 12) throw new IOException("Truncated editor font");
            return output.toByteArray();
        }
    }
    private static void prune(File directory, File current) {
        List<File> fonts = new ArrayList<>();
        for (File file : Optional.ofNullable(directory.listFiles()).orElse(new File[0])) {
            try {
                if (!file.equals(file.getCanonicalFile()) || !file.isFile()) continue;
                if (file.getName().matches("font-[0-9a-f]{64}\\.ttf\\.(new|bak)")) file.delete();
                else if (file.getName().matches("font-[0-9a-f]{64}\\.ttf")) fonts.add(file);
            } catch (IOException ignored) { }
        }
        fonts.sort((a, b) -> Long.compare(b.equals(current) ? Long.MAX_VALUE : b.lastModified(),
            a.equals(current) ? Long.MAX_VALUE : a.lastModified()));
        for (int i = 2; i < fonts.size(); i++) fonts.get(i).delete();
    }
}
