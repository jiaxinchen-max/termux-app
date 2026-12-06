package com.termux.ui.ide;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;

/** Real private process groups and Unix sockets, with a tiny fake display server. */
public class IdeLinuxRunScriptTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    File prefix,home,job,binary,socket;
    Process process;
    @Before public void setup()throws Exception {
        prefix=temporary.newFolder("usr");home=temporary.newFolder("home");job=temporary.newFolder("job");
        socket=new File(prefix,"tmp/.X11-unix/X85");socket.getParentFile().mkdirs();
        write(new File(job,"runner.sh"),IdeProcessIdentity.LINUX_RUNNER_SCRIPT);
        try(InputStream input=getClass().getClassLoader().getResourceAsStream("ide/linux-run.sh")){
            Files.copy(input,new File(job,"toolchain.sh").toPath());
        }
        binary=new File(job,"test program");executable(binary,"#!/bin/bash\necho program-started\nexit 7\n");
        executable(new File(prefix,"bin/termux-x11"),"#!/usr/bin/python3\nimport os,socket,time,signal,sys\n"
            +"s=socket.socket(socket.AF_UNIX);s.bind(os.environ['PREFIX']+'/tmp/.X11-unix/X85')\n"
            +"signal.signal(signal.SIGTERM,lambda *_:sys.exit(0))\ntime.sleep(60)\n");
        executable(new File(prefix,"bin/dbus-run-session"),"#!/bin/bash\nshift\nexec \"$@\"\n");
        executable(new File(job,"linux-window"),"#!/bin/bash\ntouch \"$1.ready\"\nexec sleep 60\n");
    }
    void write(File file,String value)throws Exception {file.getParentFile().mkdirs();Files.write(file.toPath(),value.getBytes(StandardCharsets.UTF_8));}
    void executable(File file,String value)throws Exception {write(file,value);assertTrue(file.setExecutable(true));}
    void start()throws Exception {
        ProcessBuilder builder=new ProcessBuilder("setsid","bash",new File(job,"runner.sh").getPath(),binary.getPath());
        Map<String,String> env=builder.environment();env.put("IDE_JOB_DIR",job.getPath());env.put("PREFIX",prefix.getPath());
        env.put("IDE_LINUX_DISPLAY",IdeLinuxWindow.DEFAULT_SIZE);
        env.put("HOME",home.getPath());env.put("PATH",new File(prefix,"bin").getPath()+":/usr/bin:/bin");
        builder.redirectErrorStream(true).redirectOutput(new File(job,"output"));process=builder.start();process.getOutputStream().close();
    }
    String output()throws Exception {return new String(Files.readAllBytes(new File(job,"output").toPath()),StandardCharsets.UTF_8);}
    @After public void cleanup() throws Exception {
        if (process!=null && process.isAlive()) {
            File receipt=new File(job,"pid");
            if(receipt.isFile()) {
                String pid=new String(Files.readAllBytes(receipt.toPath()),StandardCharsets.UTF_8);
                new ProcessBuilder("kill","-KILL","--","-"+pid).start().waitFor();
            }
            process.destroyForcibly();process.waitFor(5,TimeUnit.SECONDS);
        }
    }
    @Test public void fastChildFailureIsNeverReportedAsSuccess()throws Exception {
        write(new File(job,"toolchain.sh"),"exit 23\n");
        for(int attempt=0;attempt<10;attempt++) {start();assertTrue(process.waitFor(5,TimeUnit.SECONDS));assertEquals(output(),23,process.exitValue());}
    }
    @Test public void occupiedDisplayIsNeverReplacedOrRemoved()throws Exception {
        write(socket,"another server");start();assertTrue(process.waitFor(8,TimeUnit.SECONDS));
        assertEquals(output(),73,process.exitValue());assertTrue(socket.isFile());assertFalse(output().contains("program-started"));
    }
    @Test public void programExitIsPreservedAndOwnedSocketIsRemoved()throws Exception {
        start();assertTrue(process.waitFor(8,TimeUnit.SECONDS));
        assertEquals(output(),7,process.exitValue());assertTrue(output().contains("program-started"));assertFalse(socket.exists());
    }
    @Test public void failedWindowAdapterDoesNotLaunchTheProgramAndReleasesOnlyOwnedDisplay()throws Exception {
        executable(new File(job,"linux-window"),"#!/bin/bash\nexit 12\n");
        start();assertTrue(process.waitFor(8,TimeUnit.SECONDS));
        assertEquals(output(),70,process.exitValue());assertFalse(output().contains("program-started"));assertFalse(socket.exists());
    }
    @Test public void stoppingPrivateGroupCleansSocketWithoutTouchingAnUnrelatedProcess()throws Exception {
        executable(binary,"#!/bin/bash\necho program-started\nsleep 60\n");
        Process unrelated=new ProcessBuilder("sleep","60").start();
        try {
            start();long deadline=System.currentTimeMillis()+5000;
            while(System.currentTimeMillis()<deadline&&!output().contains("program-started"))Thread.sleep(25);
            assertTrue(output(),output().contains("program-started"));
            String pid=new String(Files.readAllBytes(new File(job,"pid").toPath()),StandardCharsets.UTF_8);
            assertEquals(0,new ProcessBuilder("kill","-TERM","--","-"+pid).start().waitFor());
            assertTrue(process.waitFor(8,TimeUnit.SECONDS));assertFalse(output(),socket.exists());assertTrue(unrelated.isAlive());
        }finally{unrelated.destroyForcibly();}
    }
}
