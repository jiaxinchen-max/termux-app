package com.termux.ide.java;

import java.io.File;
import java.util.*;
import java.util.concurrent.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class JavaBackgroundIndexTest {
    @Test public void pendingIndexNeverBlocksForegroundAndCloseReapsScanner() throws Exception {
        CountDownLatch started = new CountDownLatch(1), hold = new CountDownLatch(1), released = new CountDownLatch(1);
        JavaStaticMemberIndex index = new JavaStaticMemberIndex(() -> {
            started.countDown();
            try { hold.await(); return new TreeMap<>(); }
            finally { released.countDown(); }
        });
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            assertTrue(index.pending());
            // Worker is deterministically blocked; this call must return without releasing it.
            assertTrue(index.candidates(null, List.of(), "require").isEmpty());
            assertEquals(1, hold.getCount());
        } finally { index.close(); }
        assertTrue(released.await(5, TimeUnit.SECONDS));
        assertTrue(index.stopped());
    }

    @Test public void completedIndexProvidesCandidatesWithoutHoldingCompilerState() throws Exception {
        try (JavaStaticMemberIndex index = new JavaStaticMemberIndex(() -> {
            NavigableMap<String, Set<String>> names = new TreeMap<>();
            names.put("requireNonNull", Set.of("java.util.Objects")); return names;
        })) {
            index.awaitReady(5, TimeUnit.SECONDS);
            assertFalse(index.pending());
            assertEquals(Set.of("java.util.Objects"), index.candidates(null, List.of(), "require").get("requireNonNull"));
        }
    }

    @Test public void failedMethodQueryFallbackKeepsTheLibraryIndex() throws Exception {
        File file = new File("/test/Use.java");
        try (JavaCompilationCache cache = new JavaCompilationCache()) {
            JavaStaticMemberIndex first;
            String source = "class Use { void test() { System.out.pr } }";
            try (JavaCompilationCache.Lease lease = cache.borrowForQuery("module", List.of(new JavaAnalysis.Input(file, source)),
                    List.of(), List.of(), "17", false, file, source.indexOf("pr") + 2)) {
                first = cache.staticMembers(lease);
            }
            String edited = source.replace(".pr", ".pri");
            try (JavaCompilationCache.Lease lease = cache.borrowForQuery("module", List.of(new JavaAnalysis.Input(file, edited)),
                    List.of(), List.of(), "17", false, file, edited.indexOf("pri") + 3)) {
                assertSame(first, cache.staticMembers(lease));
            }
        }
    }
    @Test public void libraryContentChangesReplaceIndexWhileDraftChangesKeepIt() throws Exception {
        java.nio.file.Path classes = java.nio.file.Files.createTempDirectory("completion-library-");
        java.nio.file.Path marker = classes.resolve("marker");
        File file = new File("/test/Use.java");
        List<JavaAnalysis.Input> source = List.of(new JavaAnalysis.Input(file, "class Use { int n; }"));
        try (JavaCompilationCache cache = new JavaCompilationCache()) {
            java.nio.file.Files.writeString(marker, "one");
            JavaStaticMemberIndex first;
            try (JavaCompilationCache.Lease lease = cache.borrow("module", source, List.of(classes.toFile()), List.of(), "17", false)) {
                first = cache.staticMembers(lease);
            }
            java.nio.file.Files.writeString(marker, "changed-size");
            try (JavaCompilationCache.Lease lease = cache.borrow("module", source, List.of(classes.toFile()), List.of(), "17", false)) {
                assertNotSame(first, cache.staticMembers(lease));
                assertTrue(first.stopped());
            }
        } finally { java.nio.file.Files.deleteIfExists(marker); java.nio.file.Files.deleteIfExists(classes); }
    }

}
