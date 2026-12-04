package com.termux.ui.ide;

import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

public class IdeToolingLogTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    private static String read(File folder) throws IOException {
        return new String(Files.readAllBytes(new File(folder, "output.log").toPath()), StandardCharsets.UTF_8);
    }

    @Test public void outputPreservesPathsAndActualAndLiteralEscapeCharacters() throws Exception {
        File folder = temporary.newFolder();
        String text = "/data/data/com.termux/files/home/.gradle/lib.jar\n"
            + "中文\t\"quoted\" C:\\build\\out literal \\n and \\/";
        try (IdeToolingLog log = new IdeToolingLog(folder)) {
            log.notification("client/logOutput", new JSONArray().put(text));
        }
        assertEquals(text + "\n", read(folder));
    }

    @Test public void structuredMessagesKeepReadableMetadataAndOriginalBody() throws Exception {
        File folder = temporary.newFolder();
        String text = "/data/data/中文.jar\n\t\"quoted\" C:\\build\\out\r\n";
        JSONObject message = new JSONObject().put("level", "D").put("tag", "Gradle").put("message", text);
        try (IdeToolingLog log = new IdeToolingLog(folder)) {
            log.notification("client/logMessage", message);
            log.notification("client/logMessage", new JSONArray().put(message));
        }
        assertEquals("D/Gradle: " + text + "D/Gradle: " + text, read(folder));
    }

    @Test public void optionalMetadataDoesNotCoerceJsonValues() throws Exception {
        File folder = temporary.newFolder();
        try (IdeToolingLog log = new IdeToolingLog(folder)) {
            log.notification("client/logMessage", new JSONObject().put("message", "plain"));
            log.notification("client/logMessage", new JSONObject().put("message", "level").put("level", "W"));
            log.notification("client/logMessage", new JSONObject().put("message", "tag").put("tag", "Gradle"));
            log.notification("client/logMessage", new JSONObject().put("message", "empty").put("level", "").put("tag", ""));
            log.notification("client/logMessage", new JSONObject().put("message", "typed")
                .put("level", new JSONArray().put("D")).put("tag", 7));
        }
        assertEquals("plain\nW: level\nGradle: tag\nempty\ntyped\n", read(folder));
    }

    @Test public void lineEndingsArePreservedWithoutAddingBlankLines() throws Exception {
        File folder = temporary.newFolder();
        try (IdeToolingLog log = new IdeToolingLog(folder)) {
            for (String text : new String[] {"line\n", "windows\r\n", "carriage\r", "none", "", "blank\n\n"}) {
                log.notification("client/logOutput", text);
            }
        }
        assertEquals("line\nwindows\r\ncarriage\rnone\n\nblank\n\n", read(folder));
    }

    @Test public void malformedOrUnrelatedNotificationsAreIgnored() throws Exception {
        File folder = temporary.newFolder();
        try (IdeToolingLog log = new IdeToolingLog(folder)) {
            for (Object params : new Object[] {null, JSONObject.NULL, 42, true, new JSONArray(),
                new JSONArray().put("one").put("two"), new JSONArray().put(new JSONArray().put("nested"))}) {
                log.notification("client/logOutput", params);
                log.notification("client/logMessage", params);
            }
            log.notification("client/logOutput", new JSONObject().put("message", "wrong shape"));
            log.notification("client/logMessage", "wrong shape");
            log.notification("client/logMessage", new JSONObject());
            log.notification("client/logMessage", new JSONObject().put("message", JSONObject.NULL));
            log.notification("client/logMessage", new JSONObject().put("message", 7));
            log.notification("client/logMessage", new JSONObject().put("message", new JSONArray().put("bad")));
            log.notification("client/progress", new JSONArray().put("ignored"));
            log.notification(null, "ignored");
            assertEquals("", read(folder));
            log.notification("client/logOutput", new JSONArray().put("still works"));
        }
        assertEquals("still works\n", read(folder));
    }

    @Test public void rpcFramesPersistDecodedTextWithoutJsonWrappers() throws Exception {
        File folder = temporary.newFolder();
        // Wire escapes are intentional: Android's JSON serializer also escapes forward slashes.
        String[] messages = {
            "{\"jsonrpc\":\"2.0\",\"method\":\"client/logOutput\",\"params\":[\"\\/data\\/data\\/中文.jar\\n\\t\\\"quoted\\\" C:\\\\build\\\\out\\n\"]}",
            "{\"jsonrpc\":\"2.0\",\"method\":\"client/logMessage\",\"params\":{\"level\":\"D\",\"tag\":\"Gradle\",\"message\":\"\\/data\\/data\\/next.jar\\n\"}}"
        };
        ByteArrayOutputStream frames = new ByteArrayOutputStream();
        for (String message : messages) {
            byte[] bytes = message.getBytes(StandardCharsets.UTF_8);
            frames.write(("Content-Length: " + bytes.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            frames.write(bytes);
        }
        CountDownLatch received = new CountDownLatch(messages.length);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try (IdeToolingLog log = new IdeToolingLog(folder);
             IdeToolingRpc rpc = new IdeToolingRpc(new ByteArrayInputStream(frames.toByteArray()),
                 new ByteArrayOutputStream(), new IdeToolingRpc.Client() {
                     public Object request(String method, Object params) { throw new AssertionError(method); }
                     public void notification(String method, Object params) {
                         try { log.notification(method, params); }
                         catch (Throwable e) { failure.set(e); }
                         finally { received.countDown(); }
                     }
                 })) {
            assertTrue("Missing RPC notifications", received.await(5, TimeUnit.SECONDS));
            assertNull(failure.get());
            assertEquals("/data/data/中文.jar\n\t\"quoted\" C:\\build\\out\nD/Gradle: /data/data/next.jar\n", read(folder));
        }
    }

    @Test public void rawStderrBytesAreNotDecodedOrReformatted() throws Exception {
        File folder = temporary.newFolder();
        String text = "stderr /data/data \\/ \\n C:\\build\\out";
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        try (IdeToolingLog log = new IdeToolingLog(folder)) { log.write(bytes, bytes.length); }
        assertEquals(text, read(folder));
    }

    @Test public void decodedNotificationsStillUseBoundedRotation() throws Exception {
        File folder = temporary.newFolder();
        char[] huge = new char[3 * 1024 * 1024]; Arrays.fill(huge, 'x');
        try (IdeToolingLog log = new IdeToolingLog(folder)) {
            log.notification("client/logOutput", new JSONArray().put(new String(huge)));
            assertEquals(2 * 1024 * 1024, new File(folder, "output.log").length());
            log.notification("client/logOutput", new JSONArray().put("next"));
            assertEquals("next\n", read(folder));
            assertEquals(2 * 1024 * 1024, new File(folder, "output.previous.log").length());
        }
    }

    @Test public void oversizedNotificationAndFollowingOutputStayBounded() throws Exception {
        File folder = Files.createTempDirectory("ide-tooling-log-").toFile();
        try {
            try (IdeToolingLog log = new IdeToolingLog(folder)) {
                byte[] huge = new byte[3 * 1024 * 1024]; Arrays.fill(huge, (byte) 'x');
                log.write(huge, huge.length);
                assertEquals(2 * 1024 * 1024, new File(folder, "output.log").length());
                log.write(new byte[] {65}, 1);
                assertEquals(1, new File(folder, "output.log").length());
                assertEquals(2 * 1024 * 1024, new File(folder, "output.previous.log").length());
            }
        } finally { for (File file : folder.listFiles()) assertTrue(file.delete()); assertTrue(folder.delete()); }
    }
}
