package com.termux.ui.ide;

import com.itsaky.androidide.utils.ClassTrie;
import com.itsaky.androidide.projects.classpath.ClassInfo;
import com.itsaky.androidide.projects.classpath.ZipFileClasspathReader;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;

/** Immutable per-module source/type inventory, using the pinned AndroidIDE classpath reader and trie.
 * This is an input to a language service; it does not perform semantic completion or resolution.
 */
public final class IdeProjectIndex {
    public static final class Source {
        public final File file;
        public final String qualifiedName;
        Source(File file, String qualifiedName) { this.file = file; this.qualifiedName = qualifiedName; }
    }
    public static final class Module {
        public final String path;
        public final List<Source> sources;
        public final Set<String> classpathTypes, platformTypes;
        private final ClassTrie types;
        private Module(String path, List<Source> sources, Set<String> classpaths, Set<String> platform) {
            this.path = path;
            this.sources = Collections.unmodifiableList(new ArrayList<>(sources));
            classpathTypes = Collections.unmodifiableSet(new TreeSet<>(classpaths));
            platformTypes = Collections.unmodifiableSet(new TreeSet<>(platform));
            types = new ClassTrie();
            for (Source source : sources) types.append(source.qualifiedName);
            for (String name : classpaths) types.append(name);
            for (String name : platform) types.append(name);
        }
        public Set<String> allTypes() { return Collections.unmodifiableSet(types.allClassNames()); }
    }
    public final List<Module> modules;
    /** Issues (e.g. a corrupt dependency) are visible, never silently presented as a complete index. */
    public final List<String> issues;
    public final String identity;
    private IdeProjectIndex(List<Module> modules, List<String> issues, String identity) {
        this.modules = Collections.unmodifiableList(modules);
        this.issues = Collections.unmodifiableList(issues); this.identity = identity;
    }
    public static IdeProjectIndex build(IdeModuleContexts contexts) throws Exception {
        ArrayList<Module> result = new ArrayList<>();
        ArrayList<String> issues = new ArrayList<>();
        Map<File, Set<String>> jars = new HashMap<>();
        Map<File, Source> sources = new HashMap<>();
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (IdeModuleContexts.Module module : contexts.modules) {
            IdeModelFingerprint.checkCancelled();
            IdeModelFingerprint.frame(digest, module.toJson().toString());
            TreeMap<String, Source> files = new TreeMap<>();
            for (File root : module.sources) scanSources(root, sources, files, digest, issues);
            Set<String> dependencies = readClasses(module.classpaths, jars, digest, issues);
            Set<String> platform = readClasses(module.bootClasspaths, jars, digest, issues);
            result.add(new Module(module.path, new ArrayList<>(files.values()), dependencies, platform));
        }
        return new IdeProjectIndex(result, issues, IdeModelFingerprint.hex(digest.digest()));
    }

    /** The layout completion worker receives only the children of the package being typed. */
    static final class LayoutTags {
        private static final int MAX_CACHED_CLASSES = 75000;
        private final Map<File, Archive> archives = new HashMap<>();
        private String scope;

        JSONObject candidates(String identity, IdeModuleContexts.Module module, String prefix, JSONArray documents) throws Exception {
            if (!identity.equals(scope)) {
                archives.clear();
                scope = identity;
            }
            archives.keySet().retainAll(module.classpaths);
            TreeMap<String, Source> files = new TreeMap<>();
            Map<File, Source> seen = new HashMap<>();
            List<String> issues = new ArrayList<>();
            for (File root : module.sources) scanSources(root, seen, files, null, issues);
            for (int i = 0; i < documents.length(); i++) {
                JSONObject document = documents.getJSONObject(i);
                File file = new File(document.getString("file")).getAbsoluteFile();
                if (!file.getName().endsWith(".java") || !file.equals(file.getCanonicalFile())
                        || module.sources.stream().noneMatch(root -> file.toPath().startsWith(root.toPath()))) continue;
                files.remove(file.getPath());
                Source source = sourceName(file, document.getString("text"));
                if (source != null) files.put(file.getPath(), source);
            }

            ClassTrie trie = new ClassTrie();
            for (Source source : files.values()) trie.append(source.qualifiedName);
            int cachedClasses = archives.values().stream().mapToInt(archive -> archive.types.size()).sum();
            for (File path : module.classpaths) {
                IdeModelFingerprint.checkCancelled();
                if (!path.exists()) {
                    Archive removed = archives.remove(path);
                    if (removed != null) cachedClasses -= removed.types.size();
                    continue;
                }
                Set<String> types;
                if (path.isDirectory()) {
                    types = new TreeSet<>();
                    scanClasses(path, path, types, new int[]{0});
                } else {
                    BasicFileAttributes attributes = Files.readAttributes(path.toPath(), BasicFileAttributes.class);
                    Archive old = archives.get(path);
                    if (old != null && old.matches(attributes)) types = old.types;
                    else {
                        if (old != null) cachedClasses -= archives.remove(path).types.size();
                        types = new TreeSet<>();
                        int priorIssues = issues.size();
                        readClassArchive(path, types, issues);
                        if (issues.size() == priorIssues && cachedClasses + types.size() <= MAX_CACHED_CLASSES) {
                            archives.put(path, new Archive(attributes, types));
                            cachedClasses += types.size();
                        }
                    }
                }
                for (String name : types) trie.append(name);
            }

            ClassTrie.Node node = trie.getRoot();
            if (prefix.contains(".")) {
                int dot = prefix.lastIndexOf('.');
                String name = prefix.endsWith(".") ? prefix.substring(0, dot) : prefix;
                node = trie.findNode(name);
                if (node == null) node = trie.findNode(prefix.substring(0, dot));
            }
            JSONArray choices = new JSONArray();
            boolean incomplete = !issues.isEmpty();
            if (node != null) {
                String normalized = prefix.toLowerCase(Locale.ROOT);
                List<ClassTrie.Node> children = new ArrayList<>(node.getChildren().values());
                children.sort(Comparator.comparing((ClassTrie.Node child) -> !child.getQualifiedName()
                    .toLowerCase(Locale.ROOT).startsWith(normalized)).thenComparing(ClassTrie.Node::getQualifiedName));
                for (ClassTrie.Node child : children) {
                    String name = child.getQualifiedName();
                    if (name.length() > 512 || !name.matches("[\\p{L}_][\\p{L}\\p{N}_.]*")) continue;
                    if (choices.length() == 1400) { incomplete = true; break; }
                    choices.put(new JSONObject().put("name", name).put("package", !child.isClass()));
                }
            }
            return new JSONObject().put("items", choices).put("incomplete", incomplete);
        }

        private static final class Archive {
            final BasicFileAttributes attributes;
            final Set<String> types;
            Archive(BasicFileAttributes attributes, Set<String> types) {
                this.attributes = attributes;
                this.types = types;
            }
            boolean matches(BasicFileAttributes other) {
                return attributes.size() == other.size() && attributes.lastModifiedTime().equals(other.lastModifiedTime())
                    && Objects.equals(attributes.fileKey(), other.fileKey());
            }
        }
    }
    private static void scanSources(File root, Map<File, Source> cache, Map<String, Source> sources,
                                    MessageDigest digest, List<String> issues) throws Exception {
        if (digest != null) IdeModelFingerprint.frame(digest, root.getPath());
        if (!root.exists()) return; // Generated source directories may not have been created yet.
        ArrayDeque<File> pending = new ArrayDeque<>(); pending.add(root);
        int visited = 0;
        while (!pending.isEmpty()) {
            IdeModelFingerprint.checkCancelled();
            File entry = pending.removeFirst();
            if (++visited > 100000) throw new IOException("Source index exceeds file limit: " + root);
            if (!entry.getAbsoluteFile().equals(entry.getCanonicalFile())) continue;
            if (entry.isDirectory()) {
                File[] children = entry.listFiles();
                if (children == null) throw new IOException("Cannot read source directory: " + entry);
                Arrays.sort(children); Collections.addAll(pending, children);
            } else if (entry.getName().endsWith(".java")) {
                Source source;
                if (cache.containsKey(entry)) source = cache.get(entry);
                else {
                    if (entry.length() > 2 * 1024 * 1024) { issues.add("Source too large: " + entry); continue; }
                    byte[] content = read(entry, 2 * 1024 * 1024);
                    if (digest != null) {
                        IdeModelFingerprint.frame(digest, entry.getPath());
                        digest.update(MessageDigest.getInstance("SHA-256").digest(content));
                    }
                    source = sourceName(entry, new String(content, StandardCharsets.UTF_8));
                    if (source == null) issues.add("Unsupported or incomplete source name: " + entry);
                    cache.put(entry, source);
                }
                if (source != null) sources.put(entry.getPath(), source);
            }
        }
    }
    private static Source sourceName(File file, String content) throws IOException {
        String filename = file.getName();
        String name = filename.substring(0, filename.length() - 5);
        String pkg = packageName(content);
        return validName(name) && pkg != null ? new Source(file, pkg.isEmpty() ? name : pkg + "." + name) : null;
    }
    private static Set<String> readClasses(Set<File> paths, Map<File, Set<String>> cache,
                                            MessageDigest digest, List<String> issues) throws Exception {
        TreeSet<String> result = new TreeSet<>();
        for (File path : paths) {
            IdeModelFingerprint.checkCancelled();
            IdeModelFingerprint.frame(digest, path.getPath());
            IdeModelFingerprint.frame(digest, path.length() + ":" + path.lastModified() + ":" + path.exists());
            if (!path.exists()) continue;
            Set<String> types = cache.get(path);
            if (types == null) {
                types = new TreeSet<>();
                if (path.isDirectory()) scanClasses(path, path, types, new int[] {0});
                else readClassArchive(path, types, issues);
                cache.put(path, types);
            }
            result.addAll(types);
        }
        return result;
    }
    private static void readClassArchive(File path, Set<String> types, List<String> issues) throws IOException {
        try {
            for (ClassInfo info : new ZipFileClasspathReader().listClasses(Collections.singleton(path))) {
                IdeModelFingerprint.checkCancelled();
                if (info.isTopLevel() && validName(info.getName())) types.add(info.getName());
            }
        } catch (InterruptedIOException cancelled) {
            throw cancelled;
        } catch (IOException invalid) {
            issues.add("Unreadable classpath archive: " + path);
        }
    }
    private static void scanClasses(File root, File directory, Set<String> types, int[] count) throws IOException {
        IdeModelFingerprint.checkCancelled();
        File[] files = directory.listFiles();
        if (files == null) throw new IOException("Cannot read classpath directory: " + directory);
        for (File file : files) {
            if (++count[0] > 100000) throw new IOException("Classpath index exceeds file limit");
            if (!file.getAbsoluteFile().equals(file.getCanonicalFile())) continue;
            if (file.isDirectory()) scanClasses(root, file, types, count);
            else if (file.getName().endsWith(".class")) {
                String relative = root.toPath().relativize(file.toPath()).toString().replace(File.separatorChar, '.');
                String name = relative.substring(0, relative.length() - 6);
                if (!name.contains("$") && validName(name)) types.add(name);
            }
        }
    }
    private static byte[] read(File file, int limit) throws IOException {
        try (InputStream stream = new FileInputStream(file); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192]; int count;
            while ((count = stream.read(buffer)) != -1) {
                IdeModelFingerprint.checkCancelled();
                if (output.size() + count > limit) throw new IOException("Source exceeds size limit: " + file);
                output.write(buffer, 0, count);
            }
            return output.toByteArray();
        }
    }
    private static boolean validName(String name) {
        for (String part : name.split("\\.", -1)) {
            if (part.isEmpty() || !Character.isJavaIdentifierStart(part.codePointAt(0))) return false;
            for (int i = Character.charCount(part.codePointAt(0)); i < part.length();) {
                int ch = part.codePointAt(i); if (!Character.isJavaIdentifierPart(ch)) return false;
                i += Character.charCount(ch);
            }
        }
        return true;
    }
    /** Package declaration only; filenames are indexed as in upstream SourceClassTrie.
     * No claim is made about declared secondary/nested types or resolving Java symbols.
     */
    static String packageName(String source) throws IOException {
        // Unicode escapes can alter Java token boundaries; defer those files to the Java parser.
        if (source.contains("\\u")) return null;
        java.io.StreamTokenizer tokens = new java.io.StreamTokenizer(new StringReader(source));
        tokens.resetSyntax(); tokens.wordChars('a', 'z'); tokens.wordChars('A', 'Z');
        tokens.wordChars('_', '_'); tokens.wordChars('$', '$'); tokens.wordChars(128, 65535);
        tokens.wordChars('0', '9');
        tokens.whitespaceChars(0, 32); tokens.slashSlashComments(true); tokens.slashStarComments(true);
        tokens.quoteChar('"'); tokens.quoteChar('\'');
        boolean declaration = false, identifier = true;
        StringBuilder name = new StringBuilder();
        int type;
        while ((type = tokens.nextToken()) != java.io.StreamTokenizer.TT_EOF) {
            IdeModelFingerprint.checkCancelled();
            if (!declaration) {
                if (type == java.io.StreamTokenizer.TT_WORD && tokens.sval.equals("package")) declaration = true;
                else if (type == java.io.StreamTokenizer.TT_WORD && (tokens.sval.equals("class")
                        || tokens.sval.equals("interface") || tokens.sval.equals("enum")
                        || tokens.sval.equals("record") || tokens.sval.equals("import"))) return "";
            } else if (identifier && type == java.io.StreamTokenizer.TT_WORD && validName(tokens.sval)) {
                name.append(tokens.sval); identifier = false;
            } else if (!identifier && type == '.') { name.append('.'); identifier = true; }
            else if (!identifier && type == ';') return name.toString();
            else return null;
        }
        return declaration ? null : "";
    }
}
