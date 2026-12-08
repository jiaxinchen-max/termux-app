package com.termux.ui.ide;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30)
public class IdeInstallProgressTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    @Test public void fragmentedUtf8AndCarriageReturnMetersDoNotFillTheLogOrEatDiagnostics() throws Exception {
        File job=temp.newFolder();
        StringBuilder output=new StringBuilder("开始 SDK\r\n");
        for(int i=0;i<=100;i++)output.append("[====      ] ").append(i).append("% Downloading…\r").append("(Reading database ... ").append(i).append("%\r");
        output.append("\nWarning: 50% of disk remains\n错误：下载失败");
        byte[] bytes=output.toString().getBytes(StandardCharsets.UTF_8);
        InputStream input=new ByteArrayInputStream(bytes) {
            @Override public synchronized int read(byte[] b,int start,int count) { return super.read(b,start,Math.min(count,1)); }
        };
        IdeInstallProgress progress=new IdeInstallProgress(job);
        try(IdeToolingLog log=new IdeToolingLog(job)) { IdeInstallProgress.collect(input,log,progress); }
        String logged=new String(Files.readAllBytes(new File(job,"output.log").toPath()),StandardCharsets.UTF_8);
        assertEquals("开始 SDK\nWarning: 50% of disk remains\n错误：下载失败\n",logged);
        assertTrue(IdeInstallProgress.read(job).contains("%"));
        progress.clear(); assertEquals("",IdeInstallProgress.read(job));
    }
    @Test public void progressIsBoundedAndIsolatedFromOtherJobsAndLogFiles() throws Exception {
        File first=temp.newFolder(),second=temp.newFolder();
        IdeInstallProgress progress=new IdeInstallProgress(first);
        progress.update(new String(new char[10000]).replace('\0','字'));
        assertEquals(512,IdeInstallProgress.read(first).length());
        assertEquals("",IdeInstallProgress.read(second));
        assertFalse(new File(first,"output.log").exists());
        try(IdeToolingLog log=new IdeToolingLog(first)) {
            IdeInstallProgress.collect(new ByteArrayInputStream(new byte[0]),log,progress);
            IdeInstallProgress.collect(new ByteArrayInputStream((new String(new char[20000]).replace('\0','X')+"\nfinal").getBytes(StandardCharsets.UTF_8)),log,progress);
        }
        assertTrue(new File(first,"output.log").length()>=20000);
        progress.clear(); progress.clear();
    }
}
