package com.termux.ui.service;

import java.io.File;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class TurnipExtractionToolTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    @Test public void noninteractiveToolInstallRecordsSuccessAndFailureWithQuotedPaths() throws Exception {
        File root = temp.newFolder("tools with spaces");
        File bin = new File(root, "bin"); assertTrue(bin.mkdir());
        File pkg = new File(bin, "pkg"), script = new File(root, "install.sh");
        File log = new File(root, "install.log"), event = new File(root, "result");
        ComponentTaskForegroundService.writeArchiveToolScript(script,event,log,bin);
        for (int code : new int[]{0,17}) {
            Files.write(pkg.toPath(), ("#!/bin/sh\n[ \"$DEBIAN_FRONTEND\" = noninteractive ] || exit 1\nprintf '%s\\n' \"$@\"\nexit "+code+"\n").getBytes(StandardCharsets.UTF_8));
            assertTrue(pkg.setExecutable(true));
            ProcessBuilder process = new ProcessBuilder("sh",script.getPath());
            process.environment().put("LD_PRELOAD","unused-driver.so");
            assertEquals(0,process.start().waitFor());
            assertEquals(code==0 ? "SUCCEEDED\n" : "FAILED\n",new String(Files.readAllBytes(event.toPath()),StandardCharsets.UTF_8));
        }
        String output = new String(Files.readAllBytes(log.toPath()),StandardCharsets.UTF_8);
        assertTrue(output.contains("--force-confdef"));assertTrue(output.contains("--force-confold"));
        assertTrue(output.contains("7zip"));
    }
}
