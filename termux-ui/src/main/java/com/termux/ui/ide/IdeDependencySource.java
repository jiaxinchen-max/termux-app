package com.termux.ui.ide;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.json.*;

/** Immutable source-archive snapshot. Virtual editor paths never get extracted or written to a project. */
public final class IdeDependencySource {
    private static final int MAX_SDK_SOURCE_LENGTH = 2 * 1024 * 1024;
    public final String archive, entry, text;
    private final String identity;
    public IdeDependencySource(JSONObject source) throws Exception {
        this(source.getString("archive"), source.getString("entry"), source.getString("text"));
    }

    private IdeDependencySource(String archive, String entry, String text) throws Exception {
        File attachment = checkedAttachment(archive, entry);
        if (text.length() > maxLength(attachment) || text.indexOf('\0') >= 0)
            throw new IOException("Invalid dependency source text");
        this.archive = archive;
        this.entry = entry;
        this.text = text;
        byte[] digest = MessageDigest.getInstance("SHA-256").digest((archive + "\0" + entry + "\0" + text).getBytes(StandardCharsets.UTF_8));
        StringBuilder value = new StringBuilder();
        for (byte b : digest) value.append(String.format(Locale.ROOT, "%02x", b & 255));
        identity = value.toString();
    }

    private static File checkedAttachment(String archive, String entry) throws IOException {
        if (!new File(archive).isAbsolute() || archive.indexOf('\0') >= 0 || entry.startsWith("/")
                || entry.indexOf('\0') >= 0 || entry.indexOf('\\') >= 0 || !entry.endsWith(".java") || entry.length() > 2048)
            throw new IOException("Invalid dependency source");
        for (String part : entry.split("/", -1)) if (part.isEmpty() || part.equals(".") || part.equals(".."))
            throw new IOException("Invalid dependency source entry");
        return new File(archive);
    }

    private static int maxLength(File archive) {
        return IdeJavaSourceAttachments.isSdkSource(archive) ? MAX_SDK_SOURCE_LENGTH : IdeEditorBuffer.MAX_LENGTH;
    }

    /** Reload a saved location only if the same source bytes still back its editor path. */
    public static IdeDependencySource restore(String archive, String entry, File files, File path) throws Exception {
        File root = checkedAttachment(archive, entry);
        if (!root.equals(root.getCanonicalFile())) throw new IOException("Dependency source path changed");
        int maxBytes = maxLength(root) * 4;
        String text;
        if (root.isDirectory()) {
            File file = new File(root, entry);
            if (!file.equals(file.getCanonicalFile()) || !Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS))
                throw new IOException("Dependency source file is unavailable");
            try (InputStream in = Files.newInputStream(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                text = readText(in, file.length(), maxBytes);
            }
        } else {
            try (ZipFile zip = new ZipFile(root)) {
                ZipEntry member = zip.getEntry(entry);
                if (member == null || member.isDirectory()) throw new IOException("Dependency source entry is unavailable");
                try (InputStream in = zip.getInputStream(member)) {
                    text = readText(in, member.getSize(), maxBytes);
                }
            }
        }
        IdeDependencySource source = new IdeDependencySource(archive, entry, text);
        if (!source.virtualFile(files).equals(path)) throw new IOException("Dependency source changed");
        return source;
    }

    private static String readText(InputStream in, long size, int maxBytes) throws IOException {
        if (size > maxBytes) throw new IOException("Dependency source exceeds editor limit");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int count; (count = in.read(buffer)) != -1;) {
            if (count > maxBytes - out.size()) throw new IOException("Dependency source exceeds editor limit");
            out.write(buffer, 0, count);
        }
        return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(out.toByteArray())).toString();
    }
    public File virtualFile(File filesDirectory) {
        return new File(filesDirectory, "ide-dependency-sources/" + identity + "/" + new File(entry).getName()).getAbsoluteFile();
    }
    public String label() { return archive + "!/" + entry; }
    public JSONObject toJson() throws JSONException { return new JSONObject().put("archive", archive).put("entry", entry).put("text", text); }
}
