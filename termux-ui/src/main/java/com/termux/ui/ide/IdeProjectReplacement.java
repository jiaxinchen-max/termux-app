package com.termux.ui.ide;

import io.github.rosemoe.sora.util.IntPair;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;

/** Preview and disk preflight only; committing this plan edits session drafts, never files. */
public final class IdeProjectReplacement {
    public static final class ChangedException extends IOException {
        public ChangedException() { super("Preview targets changed"); }
    }
    public static final class LimitException extends IOException {
        public final boolean drafts;
        LimitException(boolean drafts) { super(drafts ? "Draft capacity exceeded" : "Search results incomplete"); this.drafts = drafts; }
    }
    public static final class Draft {
        public final String text, saved;
        public final long version;
        public Draft(String text, String saved, long version) { this.text = text; this.saved = saved; this.version = version; }
    }
    private static final class Disk {
        final String text;
        final BasicFileAttributes attributes;
        Disk(String text, BasicFileAttributes attributes) { this.text = text; this.attributes = attributes; }
    }
    public static final class Entry {
        public final File file;
        public final String relative, before, after;
        public final int matches;
        public final Draft draft;
        private final Disk disk;
        Entry(File root, File file, String before, String after, int matches, Draft draft, Disk disk) {
            this.file = file; this.before = before; this.after = after; this.matches = matches;
            this.draft = draft; this.disk = disk; relative = root.toPath().relativize(file.toPath()).toString();
        }
        public String savedText() { return disk.text; }
        @Override public String toString() {
            int first = 0;
            while (first < before.length() && first < after.length() && before.charAt(first) == after.charAt(first)) first++;
            return relative + " (" + matches + ")\n" + snippet(before, first) + "\n→ " + snippet(after, first);
        }
    }
    public static final class Plan {
        public final File project;
        public final List<Entry> entries;
        public final int matches, skipped;
        Plan(File project, List<Entry> entries, int skipped) {
            this.project = project; this.entries = Collections.unmodifiableList(new ArrayList<>(entries)); this.skipped = skipped;
            int count = 0; for (Entry entry : entries) count += entry.matches; matches = count;
        }
        public void validateFiles() throws IOException {
            for (Entry entry : entries) {
                checkCancelled(); Disk current = read(project, entry.file);
                if (!same(entry.disk.attributes, current.attributes) || !entry.disk.text.equals(current.text)) throw new ChangedException();
            }
        }
    }
    public static Plan prepare(File project, String query, boolean matchCase, boolean regex, boolean groups,
                               String replacement, Map<File, Draft> drafts) throws IOException {
        if (replacement.length() > IdeEditorBuffer.MAX_LENGTH) throw new IdeRegexReplacement.SizeLimitException();
        File root = project.getCanonicalFile();
        if (!project.getAbsoluteFile().equals(root)) throw new ChangedException();
        Map<File, String> texts = new LinkedHashMap<>();
        for (Map.Entry<File, Draft> entry : drafts.entrySet()) texts.put(entry.getKey(), entry.getValue().text);
        IdeProjectSearch.Result result = IdeProjectSearch.search(root, query, matchCase, regex, texts);
        if (result.limited) throw new LimitException(false);
        Map<File, List<IdeProjectSearch.Match>> files = new TreeMap<>();
        for (IdeProjectSearch.Match match : result.matches) files.computeIfAbsent(match.file, ignored -> new ArrayList<>()).add(match);
        List<Entry> entries = new ArrayList<>(); int documents = drafts.size();
        long characters = 0;
        for (Map.Entry<File, List<IdeProjectSearch.Match>> file : files.entrySet()) {
            checkCancelled(); Disk disk = read(root, file.getKey()); Draft draft = drafts.get(file.getKey());
            if (draft != null && !draft.saved.equals(disk.text)) throw new ChangedException();
            String before = draft == null ? disk.text : draft.text;
            if (!file.getValue().get(0).accepts(before)) throw new ChangedException();
            long[] ranges = new long[file.getValue().size()];
            for (int i = 0; i < ranges.length; i++) ranges[i] = IntPair.pack(file.getValue().get(i).start, file.getValue().get(i).end);
            String after;
            if (regex && groups) {
                IdeRegexReplacement operation = new IdeRegexReplacement(before, ranges, query, matchCase, replacement, -1, 0, 0);
                operation.run();
                if (operation.failure instanceof IOException) throw (IOException) operation.failure;
                if (operation.failure instanceof RuntimeException) throw (RuntimeException) operation.failure;
                after = operation.result.text;
            } else after = IdeTextReplacement.literal(before, ranges, replacement);
            if (before.equals(after)) continue;
            if (draft == null) documents++;
            characters += (long)before.length() + after.length();
            if (documents > IdeEditorSession.MAX_RETAINED_DOCUMENTS || characters > IdeEditorSession.MAX_REPLACEMENT_CHARS)
                throw new LimitException(true);
            entries.add(new Entry(root, file.getKey(), before, after, ranges.length, draft, disk));
        }
        checkCancelled(); return new Plan(root, entries, result.skipped);
    }
    /** Stage one compiler-produced edit through the same disk and draft preflight as search replacement. */
    public static Plan prepareSourceEdit(File project,File file,String expected,String after,Map<File,Draft> drafts)throws IOException {
        File root=project.getCanonicalFile();
        if(!project.getAbsoluteFile().equals(root)||!file.getName().endsWith(".java")
                ||expected.length()>IdeEditorBuffer.MAX_LENGTH||after.length()>IdeEditorBuffer.MAX_LENGTH)throw new ChangedException();
        Disk disk=read(root,file);Draft draft=drafts.get(file);
        if(draft!=null&&!draft.saved.equals(disk.text))throw new ChangedException();
        String before=draft==null?disk.text:draft.text;
        if(!before.equals(expected)||before.equals(after))throw new ChangedException();
        if(drafts.size()+(draft==null?1:0)>IdeEditorSession.MAX_RETAINED_DOCUMENTS)throw new LimitException(true);
        return new Plan(root,Collections.singletonList(new Entry(root,file,before,after,1,draft,disk)),0);
    }
    public static void requireUnchangedForSave(File project, File file, String saved) throws IOException {
        int bytes = saved.getBytes(StandardCharsets.UTF_8).length;
        if (!saved.equals(read(project, file, bytes).text)) throw new ChangedException();
    }
    private static Disk read(File root, File file) throws IOException {
        return read(root, file, IdeEditorBuffer.MAX_LENGTH);
    }
    private static Disk read(File root, File file, int maxBytes) throws IOException {
        try { return readChecked(root, file, maxBytes); }
        catch (InterruptedIOException cancelled) { throw cancelled; }
        catch (IOException changed) { throw new ChangedException(); }
    }
    private static Disk readChecked(File root, File file, int maxBytes) throws IOException {
        checkCancelled();
        if (!root.equals(root.getCanonicalFile()) || !file.equals(file.getCanonicalFile())
            || !file.getPath().startsWith(root.getPath() + File.separator)) throw new ChangedException();
        BasicFileAttributes before = Files.readAttributes(file.toPath(), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        if (!before.isRegularFile() || before.size() > maxBytes) throw new ChangedException();
        try (InputStream input = Files.newInputStream(file.toPath(), StandardOpenOption.READ, LinkOption.NOFOLLOW_LINKS);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192]; int count;
            while ((count = input.read(buffer)) != -1) {
                checkCancelled(); if (output.size() + count > maxBytes) throw new ChangedException();
                output.write(buffer, 0, count);
            }
            byte[] data = output.toByteArray();
            for (byte value : data) if (value == 0) throw new ChangedException();
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(data)).toString();
            BasicFileAttributes after = Files.readAttributes(file.toPath(), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!same(before, after) || !file.equals(file.getCanonicalFile())) throw new ChangedException();
            return new Disk(text, after);
        } catch (FileNotFoundException | NoSuchFileException missing) { throw new ChangedException(); }
    }
    private static boolean same(BasicFileAttributes a, BasicFileAttributes b) {
        return Objects.equals(a.fileKey(), b.fileKey()) && a.size() == b.size()
            && a.lastModifiedTime().equals(b.lastModifiedTime()) && a.isRegularFile() == b.isRegularFile();
    }
    private static void checkCancelled() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Replacement cancelled");
    }
    private static String snippet(String text, int position) {
        int start = Math.max(0, Math.min(position, text.length()) - 40), end = Math.min(text.length(), start + 120);
        if (start > 0 && start < text.length() && Character.isLowSurrogate(text.charAt(start))) start--;
        if (end > start && end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))) end--;
        return text.substring(start, end).replace("\r", "\\r").replace("\n", "\\n");
    }
    private IdeProjectReplacement() { }
}
