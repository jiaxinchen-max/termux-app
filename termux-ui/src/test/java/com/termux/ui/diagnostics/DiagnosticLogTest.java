package com.termux.ui.diagnostics;

import org.json.JSONObject;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, shadows = DiagnosticOs.class)
public class DiagnosticLogTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    @Before public void filesystem() { DiagnosticOs.configure(); }
    @Test public void journalSurvivesContainerDeletionAndKeepsStructuredFailure() throws Exception {
        File files = tmp.newFolder("files"), container = new File(files, "front/wine/game"); container.mkdirs();
        DiagnosticLog.event(files, "wine", "delete", "operation-1", "failed", "containerId=game", new IOException("private_asset_delete_failed"));
        container.delete(); DiagnosticLog.flush();
        File log = new File(files, "front/diagnostics/operations.jsonl");
        String text = new String(Files.readAllBytes(log.toPath()), StandardCharsets.UTF_8);
        JSONObject row = new JSONObject(text);
        assertEquals("operation-1", row.getString("operationId")); assertEquals("failed", row.getString("phase"));
        assertTrue(row.getString("error").contains("private_asset_delete_failed"));
    }
    @Test public void writeFailureCannotAffectOperation() throws Exception {
        File files = tmp.newFolder("files"); Files.write(new File(files, "front").toPath(), new byte[]{1});
        DiagnosticLog.event(files, "install", "install", "id", "failed", "error", new IOException("failure"));
        DiagnosticLog.flush(); assertTrue(new File(files, "front").isFile());
    }
    @Test public void rotationsAndConcurrentWritersAreBoundedAndReadable() throws Exception {
        File files = tmp.newFolder("files"), directory = new File(files, "front/diagnostics"); directory.mkdirs();
        File current = new File(directory, "operations.jsonl");
        try (RandomAccessFile output = new RandomAccessFile(current, "rw")) { output.setLength(DiagnosticLog.SEGMENT_BYTES); }
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < 12; i++) { final int id = i; Thread thread = new Thread(() -> DiagnosticLog.event(files, "tasks", "start", "task-" + id, "started", "", null)); threads.add(thread); thread.start(); }
        for (Thread thread : threads) thread.join(); DiagnosticLog.flush();
        assertEquals(DiagnosticLog.SEGMENT_BYTES, new File(directory, "operations.1.jsonl").length());
        for (String line : Files.readAllLines(current.toPath(), StandardCharsets.UTF_8)) new JSONObject(line);
        long bytes = 0; for (File f : directory.listFiles()) if (f.getName().endsWith(".jsonl")) bytes += f.length();
        assertTrue(bytes <= 4L * DiagnosticLog.SEGMENT_BYTES);
    }
    @Test public void settingsAndCredentialFieldsAreNotDumped() {
        Properties properties = new Properties(); properties.setProperty("taskId", "id"); properties.setProperty("password", "CREDENTIAL_VALUE");
        properties.setProperty("environment.0.value", "ENV_VALUE"); properties.setProperty("errorMessage", "failed password=PASS_VALUE");
        String safe = DiagnosticLog.summary(properties);
        assertTrue(safe.contains("id")); assertFalse(safe.contains("CREDENTIAL_VALUE")); assertFalse(safe.contains("ENV_VALUE")); assertFalse(safe.contains("PASS_VALUE"));
    }
    @Test public void linuxTargetDiagnosticsAreExportableWithoutProjectSourceOrCredentials() {
        Properties p=new Properties();p.setProperty("linuxAction","run");p.setProperty("linuxTarget","app");
        p.setProperty("linuxTargetCount","2");p.setProperty("linuxTargetNames","app, test_app");
        p.setProperty("linuxConfigureResult","succeeded");p.setProperty("linuxTargetsTruncated","false");
        p.setProperty("sourceUri","content://private-project");p.setProperty("source","PRIVATE_SOURCE");p.setProperty("password","PRIVATE_PASSWORD");
        String safe=DiagnosticLog.summary(p);
        for(String field:new String[]{"linuxAction=run","linuxTarget=app","linuxTargetCount=2","linuxTargetNames=app, test_app","linuxConfigureResult=succeeded"})assertTrue(safe,safe.contains(field));
        assertFalse(safe.contains("private-project"));assertFalse(safe.contains("PRIVATE_SOURCE"));assertFalse(safe.contains("PRIVATE_PASSWORD"));
    }
    @Test public void danglingJournalLinkCannotCreateExternalFile() throws Exception {
        File files = tmp.newFolder("files"), directory = new File(files, "front/diagnostics"); directory.mkdirs();
        File outside = new File(tmp.getRoot(), "must-not-create");
        Files.createSymbolicLink(new File(directory, "operations.jsonl").toPath(), outside.toPath());
        DiagnosticLog.event(files, "install", "test", "id", "failed", "", null); DiagnosticLog.flush();
        assertFalse(outside.exists());
    }
    @Test public void filesystemFailureIncludesLeafParentModesAndUnderlyingErrno() throws Exception {
        File files = tmp.newFolder("files"), leaf = new File(files, "usr/glibc/component/locked"); leaf.mkdirs();
        DiagnosticLog.pathFailure(files, leaf, "delete-entry", new IOException("component_directory_unreadable",
            new android.system.ErrnoException("opendir", 13)));
        DiagnosticLog.flush();
        JSONObject row = new JSONObject(new String(Files.readAllBytes(new File(files, "front/diagnostics/operations.jsonl").toPath()), StandardCharsets.UTF_8));
        String detail = row.getString("detail");
        assertTrue(detail.contains("path=" + leaf.getPath())); assertTrue(detail.contains("parent{"));
        for (String field : new String[]{"mode=", "uid=", "gid=", "inode=", "errno=13"}) assertTrue(detail, detail.contains(field));
        assertTrue(row.getString("error").contains("component_directory_unreadable"));
    }

}
