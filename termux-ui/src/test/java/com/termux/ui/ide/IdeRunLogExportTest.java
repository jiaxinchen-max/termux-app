package com.termux.ui.ide;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=26)
public class IdeRunLogExportTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private IdeRunLogs.Snapshot snapshot(String text) {
        return new IdeRunLogs.Snapshot("test.application", text, true, 1, 12, UUID.randomUUID().toString(), "error 😀", 4, 1234567);
    }
    @Test public void immutableSessionSnapshotPreservesUnicodeFilterAndExactText() throws Exception {
        IdeRunLogExport exports = new IdeRunLogExport(temporary.getRoot().getCanonicalFile());
        IdeRunLogs.Snapshot snapshot = snapshot("11-29 E tag: error 😀\r\nnext\n");
        File file = exports.create(snapshot);
        IdeRunLogs.clear(); IdeRunLogs.append("unrelated new content");
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        assertTrue(text.contains("session: " + snapshot.sessionId + "\n"));
        assertTrue(text.contains("application: test.application\n"));
        assertTrue(text.contains("minimum: E\nfilter: error 😀\n\n"));
        assertTrue(text.endsWith(snapshot.text)); assertFalse(text.contains("unrelated new content"));
        assertEquals(file, exports.checked(file.getPath())); exports.remove(file.getPath()); assertFalse(file.exists());
        IdeRunLogs.clear();
    }
    @Test public void quotaAndExpirationOnlyRemoveOwnedSnapshots() throws Exception {
        File cache = temporary.getRoot().getCanonicalFile(); IdeRunLogExport exports = new IdeRunLogExport(cache);
        List<File> files = new ArrayList<>(); for (int i=0;i<8;i++) files.add(exports.create(snapshot("text")));
        try { exports.create(snapshot("blocked")); fail(); } catch (IOException expected) { }
        File unrelated = new File(files.get(0).getParentFile(), "unrelated.txt"); Files.write(unrelated.toPath(), new byte[]{1});
        assertTrue(files.get(0).setLastModified(1)); File next = exports.create(snapshot("next"));
        assertFalse(files.get(0).exists()); assertTrue(unrelated.exists()); assertTrue(next.exists());
    }
    @Test public void validatesBoundariesAndRejectsRedirectedPaths() throws Exception {
        File cache = temporary.newFolder().getCanonicalFile(); IdeRunLogExport exports = new IdeRunLogExport(cache);
        String text = new String(new char[IdeRunLogs.MAX_CHARS]).replace('\0','界');
        File file = exports.create(snapshot(text)); assertTrue(file.length() <= IdeRunLogExport.LIMIT);
        try { exports.create(snapshot(text + "x")); fail(); } catch (IOException expected) { }
        File outside = temporary.newFile("outside.txt").getCanonicalFile(), link = new File(file.getParentFile(), UUID.randomUUID()+".txt");
        Files.createSymbolicLink(link.toPath(), outside.toPath());
        try { exports.checked(link.getPath()); fail(); } catch (IOException expected) { }
        exports.remove(link.getPath()); assertTrue(outside.exists()); assertTrue(Files.isSymbolicLink(link.toPath()));
        try { exports.checked(outside.getPath()); fail(); } catch (IOException expected) { }
        File redirectedCache = temporary.newFolder().getCanonicalFile(), real = temporary.newFolder().getCanonicalFile();
        Files.createSymbolicLink(new File(redirectedCache,"ide-run-log-exports").toPath(),real.toPath());
        try { new IdeRunLogExport(redirectedCache).create(snapshot("x")); fail(); } catch (IOException expected) { }
    }
    @Test public void cancelledPreparationCleansBothRaceOrdersAndDeliveredFileRemainsOwned() throws Exception {
        IdeRunLogExport exports = new IdeRunLogExport(temporary.getRoot().getCanonicalFile());
        IdeRunLogExport.Pending before = new IdeRunLogExport.Pending(exports); before.cancel();
        File late = exports.create(snapshot("late")); before.complete(late); assertFalse(late.exists()); assertNull(before.take());
        IdeRunLogExport.Pending after = new IdeRunLogExport.Pending(exports); File early = exports.create(snapshot("early"));
        after.complete(early); after.cancel(); assertFalse(early.exists());
        IdeRunLogExport.Pending success = new IdeRunLogExport.Pending(exports); File file = exports.create(snapshot("ok"));
        success.complete(file); assertEquals(file,success.take()); success.cancel(); assertTrue(file.exists()); exports.remove(file.getPath());
    }
}
