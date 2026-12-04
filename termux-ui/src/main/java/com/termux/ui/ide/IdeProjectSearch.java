package com.termux.ui.ide;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import io.github.rosemoe.sora.text.TextUtils;

/** Bounded project search with unsaved overlays and Sora-compatible regex options. */
public final class IdeProjectSearch {
    public static final int MAX_FILES = 2048, MAX_BYTES = 16 * 1024 * 1024, MAX_RESULTS = 500;
    private static final Set<String> EXCLUDED = new HashSet<>(Arrays.asList(".git", ".gradle", ".idea", "build", "node_modules", ".termux-ide.properties"));
    public static final class Match {
        public final File file;
        public final int start, end, line, column;
        public final String relative, preview;
        private final byte[] digest;
        Match(File root, File file, String text, int start, int end, byte[] digest) {
            this.file = file; this.start = start; this.end = end; this.digest = digest;
            relative = root.toPath().relativize(file.toPath()).toString();
            int line = 1, lineStart = 0;
            for (int i = 0; i < start; i++) {
                if (text.charAt(i) == '\r') {
                    if (i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                        // An offset inside CRLF still belongs to the preceding Sora line.
                        if (i + 1 == start) break;
                        i++;
                    }
                    line++; lineStart = i + 1;
                } else if (text.charAt(i) == '\n') { line++; lineStart = i + 1; }
            }
            this.line = line; column = start - lineStart + 1;
            int stop = lineStart;
            while (stop < text.length() && text.charAt(stop) != '\r' && text.charAt(stop) != '\n') stop++;
            int previewStart = Math.max(lineStart, start - 60);
            if (previewStart > 0 && Character.isLowSurrogate(text.charAt(previewStart))) previewStart--;
            int previewEnd = Math.min(stop, previewStart + 160);
            if (previewEnd > previewStart && Character.isHighSurrogate(text.charAt(previewEnd - 1))) previewEnd--;
            preview = text.substring(previewStart, previewEnd);
        }
        public boolean accepts(String text) { return Arrays.equals(digest, digest(text)); }
        @Override public String toString() { return relative + ":" + line + ":" + column + "\n" + preview; }
    }
    public static final class Result {
        public final List<Match> matches = new ArrayList<>();
        public int files, skipped;
        public boolean limited;
    }
    private final File root;
    private final String query;
    private final boolean insensitive;
    private final Pattern expression;
    private final Predicate<File> files;
    private final Result result = new Result();
    private final Set<File> visited = new HashSet<>();
    private int bytes, entries, examined;
    private IdeProjectSearch(File project, String query, boolean matchCase, boolean regex, Predicate<File> files) throws IOException {
        root = project.getCanonicalFile(); this.query = query; insensitive = !matchCase;
        this.files = files;
        if (!root.isDirectory() || query.isEmpty() || query.length() > 1024) throw new IOException("Invalid search project or query");
        checkCancelled();
        try {
            expression = regex ? Pattern.compile(query, Pattern.MULTILINE | (insensitive ? Pattern.CASE_INSENSITIVE : 0)) : null;
        } catch (StackOverflowError tooDeep) {
            throw new java.util.regex.PatternSyntaxException("Expression nesting is too deep", query, -1);
        }
    }
    public static Result search(File project, String query, boolean matchCase, Map<File, String> drafts) throws IOException {
        return search(project, query, matchCase, false, drafts);
    }
    public static Result search(File project, String query, boolean matchCase, boolean regex, Map<File, String> drafts) throws IOException {
        return search(project, query, matchCase, regex, drafts, file -> true);
    }
    static Result search(File project, String query, boolean matchCase, boolean regex, Map<File, String> drafts,
                         Predicate<File> files) throws IOException {
        IdeProjectSearch scan = new IdeProjectSearch(project, query, matchCase, regex, files);
        TreeMap<File, String> ordered = new TreeMap<>(drafts);
        for (Map.Entry<File, String> draft : ordered.entrySet()) {
            scan.checkCancelled();
            File file = draft.getKey().getAbsoluteFile();
            File suppliedRoot = project.getAbsoluteFile();
            if (file.getPath().startsWith(suppliedRoot.getPath() + File.separator))
                file = new File(scan.root, suppliedRoot.toPath().relativize(file.toPath()).toString());
            if (!scan.allowed(file) || !file.equals(file.getCanonicalFile()) || !files.test(file)) continue;
            scan.visited.add(file); scan.examined++; scan.scan(file, draft.getValue(), true);
            if (scan.result.limited) break;
        }
        if (!scan.result.limited) scan.walk(scan.root, 0);
        return scan.result;
    }
    private boolean allowed(File file) {
        if (!file.getPath().startsWith(root.getPath() + File.separator)) return false;
        for (Path part : root.toPath().relativize(file.toPath()))
            if (EXCLUDED.contains(part.toString()) || part.toString().startsWith(".ide-")) return false;
        return true;
    }
    private void walk(File directory, int depth) throws IOException {
        checkCancelled();
        if (depth > 24) { result.skipped++; result.limited = true; return; }
        try (DirectoryStream<Path> children = Files.newDirectoryStream(directory.toPath())) {
            for (Path child : children) {
                checkCancelled();
                if (++entries > 10000) { result.limited = true; return; }
                File file = child.toFile().getAbsoluteFile();
                if (!allowed(file) || !file.equals(file.getCanonicalFile())) continue;
                if (file.isDirectory()) walk(file, depth + 1);
                else if (!visited.contains(file) && file.isFile() && files.test(file)) {
                    if (++examined > MAX_FILES || bytes >= MAX_BYTES) { result.limited = true; return; }
                    if (file.length() > IdeEditorBuffer.MAX_LENGTH) { result.skipped++; continue; }
                    try (InputStream input = Files.newInputStream(file.toPath(), StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
                         ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                        byte[] buffer = new byte[8192]; int n;
                        while ((n = input.read(buffer)) != -1) {
                            checkCancelled();
                            if (bytes + n > MAX_BYTES) { result.limited = true; return; }
                            bytes += n;
                            if (output.size() + n > IdeEditorBuffer.MAX_LENGTH) throw new IOException("File grew during search");
                            output.write(buffer, 0, n);
                        }
                        byte[] data = output.toByteArray();
                        for (byte value : data) if (value == 0) throw new IOException("Binary file");
                        String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString();
                        scan(file, text, false);
                    } catch (InterruptedIOException e) { throw e; }
                    catch (IOException e) { result.skipped++; }
                }
                if (result.limited) return;
            }
        } catch (InterruptedIOException e) { throw e; }
        catch (DirectoryIteratorException | IOException e) { result.skipped++; }
    }
    private void scan(File file, String text, boolean chargeBytes) throws IOException {
        if (text.length() > IdeEditorBuffer.MAX_LENGTH) { result.skipped++; return; }
        if (examined > MAX_FILES || chargeBytes && bytes + (long) text.length() * 2 > MAX_BYTES) { result.limited = true; return; }
        result.files++; if (chargeBytes) bytes += text.length() * 2;
        int offset = 0; byte[] hash = null;
        Matcher matcher = expression == null ? null : expression.matcher(text);
        while (offset < text.length()) {
            checkCancelled();
            int start, end;
            if (matcher == null) {
                start = TextUtils.indexOf(text, query, insensitive, offset);
                if (start < 0) break;
                end = start + query.length();
            } else {
                try {
                    if (!matcher.find(offset)) break;
                } catch (StackOverflowError tooDeep) {
                    result.limited = true; return;
                }
                start = matcher.start(); end = matcher.end();
            }
            checkCancelled();
            // Same policy as Sora EditorSearcher: skip empty matches, then advance.
            offset = end == start ? end + 1 : end;
            if (end == start) continue;
            if (result.matches.size() >= MAX_RESULTS) { result.limited = true; break; }
            if (hash == null) hash = digest(text);
            result.matches.add(new Match(root, file, text, start, end, hash));
        }
    }
    private void checkCancelled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Project search cancelled");
    }
    private static byte[] digest(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            for (int i = 0; i < text.length(); i++) { char c = text.charAt(i); digest.update((byte) (c >> 8)); digest.update((byte) c); }
            return digest.digest();
        }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}
