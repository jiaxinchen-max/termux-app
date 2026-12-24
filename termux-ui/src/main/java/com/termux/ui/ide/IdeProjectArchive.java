package com.termux.ui.ide;

import java.io.*;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.CRC32;
import org.apache.commons.compress.archivers.zip.*;

/** Bounded source-project exchange. No scripts, shell commands or external paths are executed. API 26+. */
public final class IdeProjectArchive {
    public enum Problem { CANCELLED, LIMIT, PATH, LINK, DUPLICATE, ARCHIVE, PROJECT, EXISTS, CHANGED }
    public static final class Failure extends IOException {
        public final Problem problem;
        public Failure(Problem problem, String detail) { super(detail); this.problem = problem; }
    }
    public static final class Limits {
        public final long bytes;
        public final int entries, depth;
        public Limits(long bytes, int entries, int depth) {
            if (bytes < 1 || entries < 1 || depth < 1) throw new IllegalArgumentException();
            this.bytes = bytes; this.entries = entries; this.depth = depth;
        }
    }
    public static final Limits DEFAULT_LIMITS = new Limits(2L * 1024 * 1024 * 1024, 50000, 40);
    public interface Monitor {
        void check() throws IOException;
        void update(String phase, long entries, long bytes);
    }
    /** A provider supplies only selected-tree children; null children or streams are errors. */
    public interface Source {
        String name() throws IOException;
        boolean directory() throws IOException;
        List<Source> children() throws IOException;
        InputStream open() throws IOException;
    }
    public static final Monitor NONE = new Monitor() {
        public void check() throws IOException { if (Thread.currentThread().isInterrupted()) throw new Failure(Problem.CANCELLED, "Cancelled"); }
        public void update(String phase, long entries, long bytes) { }
    };
    private final Limits limits;
    private final Monitor monitor;
    private static final Object PUBLICATION = new Object();
    public IdeProjectArchive(Monitor monitor) { this(DEFAULT_LIMITS, monitor); }
    public IdeProjectArchive(Limits limits, Monitor monitor) { this.limits = limits; this.monitor = monitor; }

    private final class Budget {
        long entries, bytes;
        final String phase;
        Budget(String phase) { this.phase = phase; }
        void entry(String path) throws IOException {
            monitor.check();
            if (++entries > limits.entries || path.split("/", -1).length > limits.depth)
                throw new Failure(Problem.LIMIT, path);
            monitor.update(phase, entries, bytes);
        }
        void bytes(int count) throws IOException {
            monitor.check();
            if (bytes > limits.bytes - count) throw new Failure(Problem.LIMIT, "Project exceeds byte limit");
            bytes += count; monitor.update(phase, entries, bytes);
        }
    }
    public static String path(String input, boolean directory) throws IOException {
        if (input == null || input.length() > 4096) throw new Failure(Problem.PATH, "Invalid project path");
        String value = directory && input.endsWith("/") ? input.substring(0, input.length() - 1) : input;
        if (value.isEmpty() || value.indexOf('\\') >= 0 || value.indexOf('\0') >= 0 || value.indexOf(':') >= 0)
            throw new Failure(Problem.PATH, input);
        for (String part : value.split("/", -1))
            if (part.isEmpty() || part.equals(".") || part.equals("..")) throw new Failure(Problem.PATH, input);
        return value;
    }
    private static File inside(File root, String relative) throws IOException {
        File target = new File(root, relative);
        if (!target.getCanonicalPath().startsWith(root.getCanonicalPath() + File.separator))
            throw new Failure(Problem.PATH, relative);
        return target;
    }
    private static boolean buildRoot(Collection<String> names) {
        return names.contains("build.gradle") || names.contains("build.gradle.kts") || names.contains("CMakeLists.txt");
    }
    private static boolean excluded(String name, boolean directory, boolean root, boolean build) {
        return name.equals(".git") || directory && (Arrays.asList(".gradle", ".cxx", ".externalNativeBuild").contains(name)
                || name.equals("build") && build)
            || root && (name.equals("local.properties") || name.equals(".termux-ide.properties"));
    }
    private static void mkdir(File directory) throws IOException {
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot create " + directory.getName());
    }
    public static void delete(File file) throws IOException {
        if (!Files.exists(file.toPath(), LinkOption.NOFOLLOW_LINKS)) return;
        if (Files.isDirectory(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            File[] children = file.listFiles();
            if (children == null) throw new IOException("Cannot list " + file.getName());
            for (File child : children) delete(child);
        }
        Files.delete(file.toPath());
    }

    /** Import into an operation-owned, empty directory. Publication is a separate last step. */
    public File readDirectory(Source source, File staging) throws IOException {
        if (!source.directory()) throw new Failure(Problem.PROJECT, "Choose a project folder");
        if (!staging.mkdir()) throw new IOException("Cannot create import staging");
        readTree(source, staging, "", false, new Budget("import"));
        validate(staging);
        return staging;
    }
    private void readTree(Source source, File base, String prefix, boolean skip, Budget budget) throws IOException {
        monitor.check();
        List<Source> children = source.children();
        if (children == null || children.size() > limits.entries) throw new Failure(Problem.LIMIT, prefix);
        Map<String, Source> sources = new LinkedHashMap<>();
        for (Source child : children) {
            String name = path(child.name(), false);
            if (name.indexOf('/') >= 0 || sources.put(name, child) != null) throw new Failure(Problem.DUPLICATE, name);
        }
        boolean build = buildRoot(sources.keySet());
        for (Map.Entry<String, Source> item : sources.entrySet()) {
            Source child = item.getValue();
            String name = item.getKey(), relative = prefix + name;
            budget.entry(relative);
            boolean directory = child.directory();
            boolean ignore = skip || excluded(name, directory, prefix.isEmpty(), build);
            File target = inside(base, relative);
            if (directory) {
                if (!ignore) mkdir(target);
                readTree(child, base, relative + "/", ignore, budget);
            } else {
                try (InputStream input = child.open(); OutputStream output = ignore ? sink() : new FileOutputStream(target)) {
                    if (input == null) throw new IOException("Cannot read " + relative);
                    transfer(input, output, budget, null);
                }
            }
        }
    }
    public void copyZipInput(InputStream input, File destination) throws IOException {
        try (OutputStream output = new FileOutputStream(destination)) { transfer(input, output, new Budget("read"), null); }
    }
    public File readZip(File archive, File staging) throws IOException {
        if (archive.length() > limits.bytes) throw new Failure(Problem.LIMIT, "ZIP exceeds byte limit");
        if (!staging.mkdir()) throw new IOException("Cannot create import staging");
        walkZip(archive, staging);
        File root = projectRoot(staging);
        prune(root, true);
        validate(root);
        return root;
    }
    private File projectRoot(File staging) throws IOException {
        try { validate(staging); return staging; }
        catch (Failure notRoot) {
            File[] children = staging.listFiles();
            if (children == null || children.length != 1 || !children[0].isDirectory()) throw notRoot;
            validate(children[0]); return children[0];
        }
    }
    private static void validate(File root) throws IOException {
        try { IdeLinuxProject.validateRoot(root); }
        catch (Exception error) { throw new Failure(Problem.PROJECT, error.getMessage()); }
    }
    private void prune(File directory, boolean root) throws IOException {
        monitor.check();
        File[] children = directory.listFiles();
        if (children == null) throw new IOException("Cannot read project directory");
        Set<String> names = new HashSet<>();
        for (File child : children) names.add(child.getName());
        for (File child : children) {
            if (excluded(child.getName(), child.isDirectory(), root, buildRoot(names))) delete(child);
            else if (child.isDirectory()) prune(child, false);
        }
    }
    private void walkZip(File archive, File staging) throws IOException {
        preflight(archive);
        Budget budget = new Budget(staging == null ? "verify" : "import");
        NavigableSet<String> seen = new TreeSet<>();
        Set<String> files = new HashSet<>();
        try (ZipFile zip = new ZipFile(archive)) {
            Enumeration<ZipArchiveEntry> entries = zip.getEntries();
            while (entries.hasMoreElements()) {
                ZipArchiveEntry entry = entries.nextElement();
                String relative = path(entry.getName(), entry.isDirectory());
                budget.entry(relative);
                int type = entry.getUnixMode() & 0170000;
                if (entry.isUnixSymlink() || type != 0 && type != 0100000 && type != 0040000)
                    throw new Failure(Problem.LINK, relative);
                String descendant = seen.ceiling(relative + "/");
                if (type == 0040000 && !entry.isDirectory() || type == 0100000 && entry.isDirectory()
                        || !seen.add(relative) || !entry.isDirectory() && descendant != null && descendant.startsWith(relative + "/"))
                    throw new Failure(Problem.DUPLICATE, relative);
                String parent = relative;
                while (parent.lastIndexOf('/') >= 0) {
                    parent = parent.substring(0, parent.lastIndexOf('/'));
                    if (files.contains(parent)) throw new Failure(Problem.DUPLICATE, relative);
                }
                if (!entry.isDirectory()) files.add(relative);
                if (!zip.canReadEntryData(entry) || entry.getGeneralPurposeBit().usesEncryption())
                    throw new Failure(Problem.ARCHIVE, relative);
                File target = staging == null ? null : inside(staging, relative);
                if (target != null) mkdir(entry.isDirectory() ? target : target.getParentFile());
                CRC32 crc = new CRC32();
                long before = budget.bytes;
                try (InputStream input = zip.getInputStream(entry);
                     OutputStream output = target == null || entry.isDirectory() ? sink() : new FileOutputStream(target)) {
                    transfer(input, output, budget, crc);
                }
                if (crc.getValue() != entry.getCrc() || budget.bytes - before != entry.getSize()
                        || entry.isDirectory() && budget.bytes != before)
                    throw new Failure(Problem.ARCHIVE, "Corrupt ZIP entry: " + relative);
            }
        } catch (Failure error) { throw error; }
        catch (IOException error) { throw new IOException("Cannot read ZIP: " + error.getMessage(), error); }
    }
    /** Bound central-directory allocations before Commons Compress constructs its entry maps. */
    private void preflight(File archive) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(archive, "r")) {
            if (file.length() > limits.bytes) throw new Failure(Problem.LIMIT, "ZIP exceeds byte limit");
            long end = -1;
            for (long cursor = file.length() - 22, first = Math.max(0, file.length() - 65557); cursor >= first; cursor--) {
                file.seek(cursor);
                if (u32(file) == 0x06054b50L) {
                    file.seek(cursor + 20);
                    if (cursor + 22 + u16(file) == file.length()) { end = cursor; break; }
                }
            }
            if (end < 0) throw new Failure(Problem.ARCHIVE, "ZIP end record is missing");
            file.seek(end + 4);
            if (u16(file) != 0 || u16(file) != 0) throw new Failure(Problem.ARCHIVE, "Split ZIP is unsupported");
            long diskCount = u16(file), count = u16(file), size = u32(file), offset = u32(file);
            if (count == 65535 || size == 0xffffffffL || offset == 0xffffffffL) {
                if (end < 20) throw new Failure(Problem.ARCHIVE, "Invalid ZIP64 locator");
                file.seek(end - 20);
                if (u32(file) != 0x07064b50L || u32(file) != 0) throw new Failure(Problem.ARCHIVE, "Invalid ZIP64 locator");
                long zip64 = u64(file);
                if (u32(file) != 1 || zip64 > end - 56) throw new Failure(Problem.ARCHIVE, "Split ZIP64 is unsupported");
                file.seek(zip64);
                if (u32(file) != 0x06064b50L || u64(file) < 44) throw new Failure(Problem.ARCHIVE, "Invalid ZIP64 record");
                file.skipBytes(4);
                if (u32(file) != 0 || u32(file) != 0) throw new Failure(Problem.ARCHIVE, "Split ZIP64 is unsupported");
                diskCount = u64(file); count = u64(file); size = u64(file); offset = u64(file);
            }
            if (count > limits.entries) throw new Failure(Problem.LIMIT, "Too many ZIP entries");
            if (size > 16L * 1024 * 1024) throw new Failure(Problem.LIMIT, "ZIP metadata exceeds 16 MiB");
            if (count != diskCount || offset > end || size > end - offset) throw new Failure(Problem.ARCHIVE, "Invalid ZIP directory");
            long cursor = offset;
            for (long index = 0; index < count; index++) {
                monitor.check();
                if (cursor > offset + size - 46) throw new Failure(Problem.ARCHIVE, "Truncated ZIP directory");
                file.seek(cursor);
                if (u32(file) != 0x02014b50L) throw new Failure(Problem.ARCHIVE, "Invalid ZIP directory entry");
                file.seek(cursor + 28);
                int nameLength = u16(file);
                long length = (long)nameLength + u16(file) + u16(file);
                if (nameLength > 4096 || cursor + 46 + length > offset + size)
                    throw new Failure(Problem.PATH, "ZIP path exceeds its boundary");
                file.seek(cursor + 46);
                byte[] raw = new byte[nameLength]; file.readFully(raw);
                String rawName = new String(raw, StandardCharsets.UTF_8);
                // Some ZIP libraries normalize DOS backslashes; validate the original name first.
                path(rawName, rawName.endsWith("/"));
                cursor += 46 + length;
            }
            if (cursor != offset + size) throw new Failure(Problem.ARCHIVE, "Invalid ZIP directory length");
        }
    }
    private static int u16(RandomAccessFile file) throws IOException { return file.readUnsignedByte() | file.readUnsignedByte() << 8; }
    private static long u32(RandomAccessFile file) throws IOException { return u16(file) | (long)u16(file) << 16; }
    private static long u64(RandomAccessFile file) throws IOException {
        long low = u32(file), high = u32(file);
        if ((high & 0x80000000L) != 0) throw new Failure(Problem.ARCHIVE, "Invalid ZIP64 value");
        return low | high << 32;
    }
    public File publish(IdeWorkspace workspace, File root, String name) throws IOException {
        validate(root); monitor.check();
        File gradle = new File(root, "gradlew");
        if (gradle.isFile() && !gradle.setExecutable(true, true)) throw new IOException("Cannot make gradlew executable");
        synchronized (PUBLICATION) {
            File target = workspace.project(name);
            if (Files.exists(target.toPath(), LinkOption.NOFOLLOW_LINKS)) throw new Failure(Problem.EXISTS, name);
            workspace.markCreated(root); monitor.check();
            Files.move(root.toPath(), target.toPath());
            return target;
        }
    }

    private static final class Item {
        final File file;
        final String path;
        final BasicFileAttributes attributes;
        final boolean skip;
        Item(File file, String path, boolean skip) throws IOException {
            this.file = file; this.path = path; this.skip = skip;
            if (!file.getAbsoluteFile().equals(file.getCanonicalFile())) throw new Failure(Problem.LINK, path);
            attributes = Files.readAttributes(file.toPath(), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (attributes.isSymbolicLink() || !attributes.isDirectory() && !attributes.isRegularFile())
                throw new Failure(Problem.LINK, path);
        }
        boolean same(Item other) {
            return path.equals(other.path) && attributes.isDirectory() == other.attributes.isDirectory()
                && attributes.size() == other.attributes.size()
                && attributes.lastModifiedTime().equals(other.attributes.lastModifiedTime())
                && Objects.equals(attributes.fileKey(), other.attributes.fileKey());
        }
    }
    private List<Item> scan(File project) throws IOException {
        Item root = new Item(project, project.getName(), false);
        if (!root.attributes.isDirectory()) throw new Failure(Problem.PROJECT, project.getName());
        List<Item> items = new ArrayList<>(); items.add(root);
        Budget budget = new Budget("scan"); budget.entry(root.path);
        scanTree(root, items, budget, true);
        return items;
    }
    private void scanTree(Item parent, List<Item> result, Budget budget, boolean root) throws IOException {
        monitor.check();
        File[] children = parent.file.listFiles();
        if (children == null || children.length > limits.entries) throw new IOException("Cannot list project directory");
        Arrays.sort(children, Comparator.comparing(File::getName));
        Set<String> names = new HashSet<>(); for (File child : children) names.add(child.getName());
        for (File child : children) {
            String relative = parent.path + "/" + path(child.getName(), false);
            budget.entry(relative);
            Item item = new Item(child, relative, parent.skip || excluded(child.getName(),
                Files.isDirectory(child.toPath(), LinkOption.NOFOLLOW_LINKS), root, buildRoot(names)));
            result.add(item);
            if (item.attributes.isDirectory()) scanTree(item, result, budget, false);
            else {
                long size = item.attributes.size();
                if (size < 0 || budget.bytes > limits.bytes - size) throw new Failure(Problem.LIMIT, relative);
                budget.bytes += size;
            }
        }
    }
    public void writeZip(File project, File destination) throws IOException {
        validate(project);
        List<Item> before = scan(project);
        Budget budget = new Budget("export");
        try (ZipArchiveOutputStream zip = new ZipArchiveOutputStream(bounded(new FileOutputStream(destination)))) {
            zip.setEncoding("UTF-8");
            for (Item item : before) {
                budget.entry(item.path);
                if (item.skip) continue;
                Item current = new Item(item.file, item.path, false);
                if (!item.same(current)) throw new Failure(Problem.CHANGED, item.path);
                ZipArchiveEntry entry = new ZipArchiveEntry(item.path + (item.attributes.isDirectory() ? "/" : ""));
                entry.setTime(item.attributes.lastModifiedTime().toMillis());
                entry.setUnixMode(item.attributes.isDirectory() ? 040755 : 0100644);
                zip.putArchiveEntry(entry);
                if (item.attributes.isRegularFile()) {
                    try (InputStream input = Files.newInputStream(item.file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                        transfer(input, zip, budget, null);
                    }
                    if (!item.same(new Item(item.file, item.path, false))) throw new Failure(Problem.CHANGED, item.path);
                }
                zip.closeArchiveEntry();
            }
            zip.finish();
        }
        List<Item> after = scan(project);
        if (before.size() != after.size()) throw new Failure(Problem.CHANGED, project.getName());
        for (int i = 0; i < before.size(); i++) if (!before.get(i).same(after.get(i)))
            throw new Failure(Problem.CHANGED, before.get(i).path);
        walkZip(destination, null);
    }
    private OutputStream bounded(OutputStream output) {
        return new FilterOutputStream(output) {
            long bytes;
            public void write(int value) throws IOException { reserve(1); out.write(value); }
            public void write(byte[] data, int offset, int count) throws IOException { reserve(count); out.write(data, offset, count); }
            void reserve(int count) throws IOException {
                monitor.check();
                if (bytes > limits.bytes - count) throw new Failure(Problem.LIMIT, "ZIP exceeds byte limit");
                bytes += count;
            }
        };
    }
    public void writeDestination(File archive, OutputStream destination) throws IOException {
        try (InputStream input = new FileInputStream(archive)) { transfer(input, destination, new Budget("write"), null); }
    }
    private void transfer(InputStream input, OutputStream output, Budget budget, CRC32 crc) throws IOException {
        byte[] buffer = new byte[32768]; int count;
        while ((count = input.read(buffer)) != -1) {
            budget.bytes(count);
            if (crc != null) crc.update(buffer, 0, count);
            output.write(buffer, 0, count);
        }
        monitor.check();
    }
    private static OutputStream sink() { return new OutputStream() {
        public void write(int value) { }
        public void write(byte[] data, int offset, int count) { }
    }; }
    /** Local source adapter is also used to exercise directory-provider semantics without Android. */
    public static Source source(File file) { return new Source() {
        private BasicFileAttributes attributes() throws IOException {
            BasicFileAttributes value = Files.readAttributes(file.toPath(), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (value.isSymbolicLink() || !value.isDirectory() && !value.isRegularFile()) throw new Failure(Problem.LINK, file.getName());
            return value;
        }
        public String name() { return file.getName(); }
        public boolean directory() throws IOException { return attributes().isDirectory(); }
        public List<Source> children() throws IOException {
            attributes(); File[] files = file.listFiles(); if (files == null) throw new IOException("Cannot list project");
            List<Source> result = new ArrayList<>(); for (File child : files) result.add(source(child)); return result;
        }
        public InputStream open() throws IOException { attributes(); return Files.newInputStream(file.toPath(), LinkOption.NOFOLLOW_LINKS); }
    }; }
}
