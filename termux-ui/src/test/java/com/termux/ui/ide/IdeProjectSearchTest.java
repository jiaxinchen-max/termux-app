package com.termux.ui.ide;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class IdeProjectSearchTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private File write(File root, String name, String text) throws Exception {
        File file = new File(root, name); file.getParentFile().mkdirs();
        Files.write(file.toPath(), text.getBytes(StandardCharsets.UTF_8)); return file;
    }
    @Test public void draftsOverrideDiskAndUtf16PositionsHandleCrLfCrAndEmoji() throws Exception {
        File project = temp.newFolder("project");
        File source = write(project, "src/A.txt", "disk only");
        String draft = "first\r\n😀 NeedLE\rneedle\nend";
        IdeProjectSearch.Result result = IdeProjectSearch.search(project, "needle", false, Collections.singletonMap(source, draft));
        assertEquals(2, result.matches.size());
        IdeProjectSearch.Match first = result.matches.get(0), second = result.matches.get(1);
        assertEquals(2, first.line); assertEquals(4, first.column); assertEquals(draft.indexOf("NeedLE"), first.start);
        assertEquals(3, second.line); assertEquals(1, second.column); assertEquals("src/A.txt", first.relative);
        assertTrue(first.accepts(draft)); assertFalse(first.accepts(draft + "changed"));
        assertEquals("disk only", new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8));
        assertEquals(1, IdeProjectSearch.search(project, "NeedLE", true, Collections.singletonMap(source, draft)).matches.size());
    }
    @Test public void skipsBinaryInvalidUtf8GeneratedFilesAndLinksAndNeverReadsOutsideProject() throws Exception {
        File project = temp.newFolder("project");
        write(project, "src/A.txt", "needle");
        for (String path : Arrays.asList(".git/config", ".gradle/cache", "build/generated.txt", "node_modules/a.js")) write(project, path, "needle");
        Files.write(new File(project, "binary.bin").toPath(), new byte[] {'n', 0, 'e'});
        Files.write(new File(project, "invalid.txt").toPath(), new byte[] {(byte) 0xff});
        File outside = write(temp.newFolder("outside"), "secret.txt", "needle");
        Files.createSymbolicLink(new File(project, "link.txt").toPath(), outside.toPath());
        Files.createSymbolicLink(new File(project, "loop").toPath(), project.toPath());
        for (boolean regex : new boolean[] {false, true}) {
            IdeProjectSearch.Result result = IdeProjectSearch.search(project, "needle", true, regex, Collections.singletonMap(outside, "needle"));
            assertEquals(1, result.matches.size()); assertEquals("src/A.txt", result.matches.get(0).relative);
            assertEquals(2, result.skipped); assertFalse(result.limited);
        }
    }
    @Test public void retainedDraftForDeletedFileIsSearchableWithoutReadingDisk() throws Exception {
        File project = temp.newFolder("project"); File removed = new File(project, "removed.txt");
        IdeProjectSearch.Result result = IdeProjectSearch.search(project, "draft", false, Collections.singletonMap(removed, "unsaved draft"));
        assertEquals(1, result.matches.size()); assertFalse(removed.exists());
    }
    @Test public void capsResultsAndReportsTruncation() throws Exception {
        File project = temp.newFolder("project");
        write(project, "a.txt", new String(new char[2000]).replace('\0', 'a'));
        for (boolean regex : new boolean[] {false, true}) {
            IdeProjectSearch.Result result = IdeProjectSearch.search(project, "a", true, regex, Collections.emptyMap());
            assertEquals(IdeProjectSearch.MAX_RESULTS, result.matches.size()); assertTrue(result.limited);
        }
    }
    @Test public void cancellationPropagatesWithoutClearingInterrupt() throws Exception {
        File project = temp.newFolder("project");
        for (boolean regex : new boolean[] {false, true}) {
            Thread.currentThread().interrupt();
            try { IdeProjectSearch.search(project, "a", true, regex, Collections.emptyMap()); fail(); }
            catch (InterruptedIOException expected) { assertTrue(Thread.currentThread().isInterrupted()); }
            finally { Thread.interrupted(); }
        }
    }
    @Test public void contextFingerprintDoesNotNormalizeMalformedSurrogates() throws Exception {
        File project = temp.newFolder("project"); File file = new File(project, "draft.txt");
        IdeProjectSearch.Result result = IdeProjectSearch.search(project, "x", true, Collections.singletonMap(file, "x\ud800"));
        assertTrue(result.matches.get(0).accepts("x\ud800"));
        assertFalse(result.matches.get(0).accepts("x\ud801"));
    }
    @Test public void regexSearchesDraftsWithMultilineCaseAndLookbehindAtUtf16Positions() throws Exception {
        File project = temp.newFolder("project"), source = write(project, "src/A.txt", "disk only");
        String draft = "first\r\n😀 NeedLE42\rneedle\nend";
        String query = "(?<=😀 )n.edle[0-9]+|^needle$";
        IdeProjectSearch.Result result = IdeProjectSearch.search(project, query, false, true, Collections.singletonMap(source, draft));
        assertEquals(2, result.matches.size());
        IdeProjectSearch.Match first = result.matches.get(0), second = result.matches.get(1);
        assertEquals(draft.indexOf("NeedLE42"), first.start); assertEquals(first.start + 8, first.end);
        assertEquals(2, first.line); assertEquals(4, first.column); assertEquals("😀 NeedLE42", first.preview);
        assertEquals(3, second.line); assertEquals(1, second.column);
        assertTrue(first.accepts(draft)); assertFalse(first.accepts(draft.replace("42", "43")));
        assertEquals(1, IdeProjectSearch.search(project, query, true, true, Collections.singletonMap(source, draft)).matches.size());
        assertEquals(0, IdeProjectSearch.search(project, query, false, Collections.singletonMap(source, draft)).matches.size());
        assertEquals("disk only", new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8));
    }
    @Test public void malformedAndZeroLengthRegexNeverProduceStaleOrEmptyMatches() throws Exception {
        File project = temp.newFolder("project"); write(project, "src/A.txt", "foo\nfoo");
        assertEquals(2, IdeProjectSearch.search(project, "f.o", true, true, Collections.emptyMap()).matches.size());
        try { IdeProjectSearch.search(project, "[", true, true, Collections.emptyMap()); fail(); }
        catch (java.util.regex.PatternSyntaxException expected) { }
        assertTrue(IdeProjectSearch.search(project, "^|$", true, true, Collections.emptyMap()).matches.isEmpty());
        assertTrue(IdeProjectSearch.search(project, "(?:)", true, true, Collections.emptyMap()).matches.isEmpty());
        assertEquals(2, IdeProjectSearch.search(project, "^foo$", true, true, Collections.emptyMap()).matches.size());
    }
    @Test public void multilineRegexRetainsFullMatchRangeAndDeletedDraftOverlay() throws Exception {
        File project = temp.newFolder("project"), removed = new File(project, "removed.txt");
        String draft = "first\r\n😀 needle\nlast";
        IdeProjectSearch.Result result = IdeProjectSearch.search(project, "first\\r\\n😀 n.edle", true, true, Collections.singletonMap(removed, draft));
        assertEquals(1, result.matches.size()); IdeProjectSearch.Match match = result.matches.get(0);
        assertEquals(0, match.start); assertEquals(draft.indexOf("\nlast"), match.end);
        assertEquals("first", match.preview); assertFalse(removed.exists()); assertTrue(match.accepts(draft));
    }
    @Test public void regexMatchingNewlineInsideCrLfUsesTheOriginalEditorLineAndColumn() throws Exception {
        File project = temp.newFolder("project"); String text = "foo\r\nbar\n";
        write(project, "text.txt", text);
        IdeProjectSearch.Result result = IdeProjectSearch.search(project, "\\n", true, true, Collections.emptyMap());
        io.github.rosemoe.sora.text.Content content = new io.github.rosemoe.sora.text.Content(text);
        assertEquals(2, result.matches.size());
        for (IdeProjectSearch.Match match : result.matches) {
            io.github.rosemoe.sora.text.CharPosition position = content.getIndexer().getCharPosition(match.start);
            assertEquals(position.line + 1, match.line); assertEquals(position.column + 1, match.column);
        }
        assertEquals("foo", result.matches.get(0).preview); assertEquals("bar", result.matches.get(1).preview);
    }
}
