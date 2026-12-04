package com.termux.ui.ide;

import java.io.*;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import org.json.*;
import org.junit.Test;
import org.junit.Rule;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class IdeXmlLanguageRpcTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    @Test(timeout = 30000) public void originalXmlFormatterFormatsDraftWithoutWritingAndKeepsTransportAliveAfterError() throws Exception {
        File jar = new File(System.getProperty("ide.xml.jar")), root = temporary.newFolder(), source = new File(root, "strings.xml");
        String onDisk = "<resources/>"; Files.write(source.toPath(), onDisk.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String classpath = jar.getPath() + File.pathSeparator + System.getProperty("ide.xml.tooling.jar");
        Process child = new ProcessBuilder(new File(System.getProperty("java.home"), "bin/java").getPath(),
            "-cp", classpath, "com.termux.ide.xml.Main").redirectError(new File(root, "stderr.log")).start();
        try {
            IdeToolingRpc rpc = new IdeToolingRpc(child.getInputStream(), child.getOutputStream(), new IdeToolingRpc.Client() {
                public Object request(String method, Object params) throws IOException { throw new IOException(method); }
                public void notification(String method, Object params) { }
            });
            try {
                JSONObject metadata = (JSONObject) rpc.call("xml/metadata", null, 10);
                assertEquals(1, metadata.getInt("protocol"));
                assertEquals("sha256-projection-v1", metadata.getString("sdkCache"));
                JSONObject params = new JSONObject().put("file", source.getCanonicalPath()).put("version", 9)
                    .put("projectIdentity", "xml-draft").put("text", "<resources><string name=\"hello\"> Hello <b>😀</b>  &amp; </string></resources>");
                JSONObject result = (JSONObject) rpc.call("xml/format", params, 10);
                String formatted = result.getString("formatted");
                assertEquals(9, result.getInt("version")); assertEquals("xml-draft", result.getString("projectIdentity"));
                assertEquals(source.getCanonicalPath(), result.getString("file"));
                assertTrue(formatted, formatted.contains("\n    <string"));
                assertTrue(formatted, formatted.contains("> Hello <b>😀</b>  &amp; </string>"));
                params.put("text", "<resources>");
                try { rpc.call("xml/format", params, 10); fail("Invalid XML accepted"); } catch (IOException expected) { }
                assertEquals(1, ((JSONObject) rpc.call("xml/metadata", null, 10)).getInt("protocol"));
                rpc.call("xml/shutdown", null, 10);
                assertTrue(child.waitFor(5, TimeUnit.SECONDS)); assertEquals(0, child.exitValue());
            } finally { child.destroyForcibly(); rpc.close(); }
        } finally { child.destroyForcibly(); }
        assertEquals(onDisk, new String(Files.readAllBytes(source.toPath()), java.nio.charset.StandardCharsets.UTF_8));
    }
}
