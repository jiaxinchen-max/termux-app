package com.termux.ide.java;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

/** One javac snapshot per stdio session, adapted from AndroidIDE JavaCompilerService. */
final class JavaCompilationCache implements AutoCloseable {
    private final Map<File, String> cachedSources = new HashMap<>();
    private JavaAnalysis cachedAnalysis;
    private String cachedScope;
    private List<Object> cachedClasspath;
    private JavaStaticMemberIndex staticMembers;
    private String indexScope;
    private List<Object> indexClasspath;
    private List<File> indexClasses = List.of(), indexPlatform = List.of();
    private boolean indexAndroid;

    Lease borrow(String scope, List<JavaAnalysis.Input> sources, List<File> classpath,
                 List<File> bootClasspath, String sourceVersion, boolean android) throws Exception {
        List<Object> state = scope == null ? null : classpathState(classpath, bootClasspath);
        if (state == null) {
            close();
            return new Lease(new JavaAnalysis(sources, classpath, bootClasspath, sourceVersion, android), false, false);
        }
        if (cachedAnalysis != null && !cachedAnalysis.isMethodSnapshot() && scope.equals(cachedScope) && state.equals(cachedClasspath)
                && !needsCompilation(sources)) {
            return new Lease(cachedAnalysis, true, true);
        }
        // Compiler fallback clears cachedScope; library identity survives source-only changes.
        if (!scope.equals(indexScope) || !state.equals(indexClasspath)) {
            closeIndex();
            indexScope = scope;
            indexClasspath = state;
            indexClasses = List.copyOf(classpath);
            indexPlatform = List.copyOf(bootClasspath);
            indexAndroid = android;
        }
        closeAnalysis();
        cachedAnalysis = new JavaAnalysis(sources, classpath, bootClasspath, sourceVersion, android);
        cachedScope = scope;
        cachedClasspath = state;
        for (JavaAnalysis.Input source : sources) cachedSources.put(source.file, source.text);
        return new Lease(cachedAnalysis, true, false);
    }

    List<JavaAnalysis.Problem> whitespaceDiagnostics(String scope, List<JavaAnalysis.Input> sources,
            List<File> classpath, List<File> bootClasspath, File file, boolean unusedThrows, boolean declarations) throws Exception {
        if (cachedAnalysis == null || !scope.equals(cachedScope) || cachedSources.size() != sources.size()) return null;
        Map<String, JavaTriviaEdit> changes = new HashMap<>();
        for (JavaAnalysis.Input input : sources) {
            String old = cachedSources.get(input.file);
            if (old == null) return null;
            if (old.equals(input.text)) continue;
            if (changes.size() >= 8) return null;
            JavaTriviaEdit edit;
            try { edit = JavaTriviaEdit.between(old, input.text); }
            catch (RuntimeException unsupported) { return null; }
            if (edit == null) return null;
            changes.put(input.file.getPath(), edit);
        }
        if (changes.isEmpty() || !cachedClasspath.equals(classpathState(classpath, bootClasspath))) return null;
        List<JavaAnalysis.Problem> result = new ArrayList<>();
        for (JavaAnalysis.Problem problem : cachedAnalysis.diagnostics(file, unusedThrows, declarations)) {
            JavaTriviaEdit edit = changes.get(problem.file);
            JavaAnalysis.Problem mapped = edit == null ? problem : problem.relocate(edit);
            if (mapped == null) return null;
            result.add(mapped);
        }
        if (!cachedClasspath.equals(classpathState(classpath, bootClasspath))) {
            close();
            throw new IOException("Java classpath changed during analysis");
        }
        return result;
    }

    List<JavaAnalysis.Problem> methodDiagnostics(String scope, List<JavaAnalysis.Input> sources,
            List<File> classpath, List<File> bootClasspath, File file, boolean unusedThrows, boolean declarations) throws Exception {
        MethodSnapshot snapshot = methodSnapshot(scope, sources, classpath, bootClasspath, file, true);
        if (snapshot == null) return null;
        JavaAnalysis compiler = snapshot.compiler;
        boolean completed = false;
        try {
            List<JavaAnalysis.Problem> problems = snapshot.syntaxProblems != null
                ? snapshot.syntaxProblems : compiler.diagnostics(file, unusedThrows, declarations);
            verify(new Lease(compiler, true, true), classpath, bootClasspath);
            completed = true;
            return problems;
        } catch (RuntimeException | AssertionError unsupported) {
            return null;
        } finally {
            if (!completed) closeAnalysis();
        }
    }

    Lease borrowForQuery(String scope, List<JavaAnalysis.Input> sources, List<File> classpath,
            List<File> bootClasspath, String sourceVersion, boolean android, File file, int offset) throws Exception {
        MethodSnapshot snapshot = methodSnapshot(scope, sources, classpath, bootClasspath, file, false);
        if (snapshot != null && snapshot.compiler.canQueryMethod(file, offset))
            return new Lease(snapshot.compiler, true, true);
        return borrow(scope, sources, classpath, bootClasspath, sourceVersion, android);
    }

    private MethodSnapshot methodSnapshot(String scope, List<JavaAnalysis.Input> sources,
            List<File> classpath, List<File> bootClasspath, File file, boolean diagnosticsOnly) throws Exception {
        if (cachedAnalysis == null || !scope.equals(cachedScope) || cachedSources.size() != sources.size()) return null;
        JavaAnalysis.Input edited = null;
        for (JavaAnalysis.Input source : sources) {
            String old = cachedSources.get(source.file);
            if (old == null) return null;
            if (old.equals(source.text)) continue;
            if (edited != null || !source.file.equals(file)) return null;
            edited = source;
        }
        if ((edited == null && !cachedAnalysis.isMethodSnapshot())
            || !cachedClasspath.equals(classpathState(classpath, bootClasspath))) return null;
        boolean completed = false;
        try {
            JavaMethodDiagnostics.Update update = null;
            if (edited != null) {
                update = cachedAnalysis.updateMethod(file, cachedSources.get(file), edited.text, diagnosticsOnly);
                if (update == null) return null;
            }
            if (!cachedClasspath.equals(classpathState(classpath, bootClasspath)))
                throw new IOException("Java classpath changed during analysis");
            if (update != null && update.applied) cachedSources.put(file, edited.text);
            completed = true;
            return new MethodSnapshot(cachedAnalysis, update != null && !update.applied ? update.problems : null);
        } catch (RuntimeException | AssertionError unsupported) {
            return null;
        } finally {
            // Attribution and flow mutate javac state. Failed snapshots must not serve later requests.
            if (!completed) closeAnalysis();
        }
    }

    private static final class MethodSnapshot {
        final JavaAnalysis compiler;
        final List<JavaAnalysis.Problem> syntaxProblems;

        MethodSnapshot(JavaAnalysis compiler, List<JavaAnalysis.Problem> syntaxProblems) {
            this.compiler = compiler;
            this.syntaxProblems = syntaxProblems;
        }
    }

    void verify(Lease lease, List<File> classpath, List<File> bootClasspath) throws IOException {
        if (lease.cached && !cachedClasspath.equals(classpathState(classpath, bootClasspath))) {
            close();
            throw new IOException("Java classpath changed during analysis");
        }
    }

    // AndroidIDE compares input identity and last-modified. Termux compares the exact editor text.
  private boolean needsCompilation(Collection<JavaAnalysis.Input> sources) {
    if (cachedSources.size() != sources.size()) {
      return true;
    }
    for (JavaAnalysis.Input f : sources) {
      if (!cachedSources.containsKey(f.file)) {
        return true;
      }

      final String content = cachedSources.get(f.file);
      if (content != null && !content.equals(f.text)) {
        return true;
      }
    }
    return false;
  }

    private static List<Object> classpathState(List<File> classpath, List<File> bootClasspath) {
        List<Object> entries = new ArrayList<>();
        int count = 0;
        try {
            for (List<File> group : Arrays.asList(classpath, bootClasspath)) {
                entries.add(group.size());
                for (File file : group) {
                    Path root = file.getCanonicalFile().toPath();
                    entries.add(root);
                    if (Files.notExists(root, LinkOption.NOFOLLOW_LINKS)) continue;
                    try (Stream<Path> tree = Files.walk(root)) {
                        Iterator<Path> paths = tree.iterator();
                        Map<Path, Map<String, Object>> state = new TreeMap<>();
                        while (paths.hasNext()) {
                            if (Thread.currentThread().isInterrupted() || ++count > 12000)
                                return null;
                            Path path = paths.next();
                            if (Files.isSymbolicLink(path)) return null;
                            state.put(path, Files.readAttributes(path, "unix:ctime,lastModifiedTime,size,fileKey",
                                    LinkOption.NOFOLLOW_LINKS));
                        }
                        entries.add(state);
                    }
                }
                if (entries.size() > 2048) return null;
            }
            return entries;
        } catch (IOException | UnsupportedOperationException | UncheckedIOException unavailable) {
            return null;
        }
    }

    JavaStaticMemberIndex staticMembers(Lease lease) {
        if (!lease.cached) return null;
        if (staticMembers == null) staticMembers = new JavaStaticMemberIndex(indexClasses, indexPlatform, indexAndroid);
        return staticMembers;
    }

    @Override public void close() throws IOException {
        IOException failure = null;
        try { closeIndex(); } catch (IOException error) { failure = error; }
        try { closeAnalysis(); } catch (IOException error) {
            if (failure == null) failure = error; else failure.addSuppressed(error);
        }
        if (failure != null) throw failure;
    }

    private void closeIndex() throws IOException {
        if (staticMembers != null) staticMembers.close();
        staticMembers = null;
        indexScope = null;
        indexClasspath = null;
        indexClasses = List.of();
        indexPlatform = List.of();
    }

    private void closeAnalysis() throws IOException {
        JavaAnalysis old = cachedAnalysis;
        cachedAnalysis = null;
        cachedScope = null;
        cachedClasspath = null;
        cachedSources.clear();
        if (old != null) old.close();
    }

    static final class Lease implements AutoCloseable {
        final JavaAnalysis compiler;
        final boolean cached;
        final boolean hit;

        Lease(JavaAnalysis compiler, boolean cached, boolean hit) {
            this.compiler = compiler;
            this.cached = cached;
            this.hit = hit;
        }

        @Override public void close() throws IOException {
            if (!cached) compiler.close();
        }
    }
}
