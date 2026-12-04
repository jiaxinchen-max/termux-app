package com.termux.ide.java;

import java.io.*;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.*;

public class ProtocolTest {
    @Test public void cleanEofAndExplicitShutdownReturnWithoutWaitingForAnotherFrame() throws Exception {
        assertNull(Main.readFrame(new ByteArrayInputStream(new byte[0])));
        ByteArrayOutputStream requests = new ByteArrayOutputStream(), responses = new ByteArrayOutputStream();
        Main.writeFrame(requests, "{\"jsonrpc\":\"2.0\",\"id\":\"1\",\"method\":\"language/metadata\"}".getBytes(StandardCharsets.UTF_8));
        Main.writeFrame(requests, "{\"jsonrpc\":\"2.0\",\"id\":\"2\",\"method\":\"language/shutdown\"}".getBytes(StandardCharsets.UTF_8));
        Main.serve(new ByteArrayInputStream(requests.toByteArray()), responses);
        ByteArrayInputStream input = new ByteArrayInputStream(responses.toByteArray());
        assertTrue(new String(Main.readFrame(input), StandardCharsets.UTF_8).contains("\"protocol\":1"));
        assertTrue(new String(Main.readFrame(input), StandardCharsets.UTF_8).contains("\"id\":\"2\""));
        assertNull(Main.readFrame(input));
    }
    @Test public void malformedTruncatedAndOversizedFramesAreRejectedBeforeAllocation() throws Exception {
        for (String frame : new String[] {"Content-Length: 16777217\r\n\r\n", "Content-Length: -1\r\n\r\n",
                "Content-Length: 2\r\nContent-Length: 2\r\n\r\n{}", "Content-Length: 4\r\n\r\n{}", "Content-Length: 2\r\n"}) {
            try { Main.readFrame(new ByteArrayInputStream(frame.getBytes(StandardCharsets.US_ASCII))); fail(frame); }
            catch (IOException expected) { }
        }
    }
}
