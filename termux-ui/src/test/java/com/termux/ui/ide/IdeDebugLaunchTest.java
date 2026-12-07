package com.termux.ui.ide;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;

/** Executes the shipped shell entry point across a fake GDB executable boundary. */
public class IdeDebugLaunchTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    @Test public void nativeLaunchSeparatesMiAndErrorsAndSuppressesStartupDecorationsSafely()throws Exception {
        File job=temporary.newFolder("job with spaces"),prefix=temporary.newFolder("prefix with spaces");
        File gdb=new File(prefix,"bin/gdb");assertTrue(gdb.getParentFile().mkdirs());
        String fake="#!/bin/bash\nprintf '%s\\n' \"$@\" > \"$IDE_JOB_DIR/gdb.args\"\n"
            +"test -z \"${JAVA_TOOL_OPTIONS+x}${JDK_JAVA_OPTIONS+x}${_JAVA_OPTIONS+x}\" || exit 91\n"
            +"printf '1^done\\n'\nprintf 'diagnostic\\n' >&2\n";
        Files.write(gdb.toPath(),fake.getBytes(StandardCharsets.UTF_8));assertTrue(gdb.setExecutable(true));
        File script=new File(job,"debug-program.sh");
        try(InputStream in=getClass().getClassLoader().getResourceAsStream("ide/debug-program.sh")) {
            assertNotNull(in);Files.copy(in,script.toPath());
        }
        Files.write(new File(job,"debug.commands").toPath(),new byte[0]);
        ProcessBuilder builder=new ProcessBuilder("bash",script.getPath());
        Map<String,String> env=builder.environment();env.put("IDE_JOB_DIR",job.getPath());env.put("PREFIX",prefix.getPath());
        env.put("IDE_DEBUG_KIND","native");env.put("IDE_DEBUG_INFERIOR_TTY","/dev/pts/42");
        env.put("JAVA_TOOL_OPTIONS","inherited");env.put("JDK_JAVA_OPTIONS","inherited");env.put("_JAVA_OPTIONS","inherited");
        builder.redirectErrorStream(true).redirectOutput(new File(job,"console"));
        Process process=builder.start();
        try {assertTrue(process.waitFor(5,TimeUnit.SECONDS));assertEquals(0,process.exitValue());}
        finally {process.destroyForcibly();process.waitFor(5,TimeUnit.SECONDS);}
        List<String> args=Files.readAllLines(new File(job,"gdb.args").toPath(),StandardCharsets.UTF_8);
        assertTrue(args.containsAll(Arrays.asList("--interpreter=mi2","--quiet","--nx","--nh")));
        for(String command:Arrays.asList("set auto-load off","set style enabled off")) {
            int at=args.indexOf(command);assertTrue(command,at>0);assertEquals("-iex",args.get(at-1));
        }
        assertEquals("1^done\n",read(job,"debug.events"));
        assertEquals("diagnostic\n",read(job,"debug-agent.log"));assertEquals("",read(job,"console"));
        assertEquals("/dev/pts/42\n",read(job,"debug.tty"));
    }
    private String read(File root,String name)throws IOException {
        return new String(Files.readAllBytes(new File(root,name).toPath()),StandardCharsets.UTF_8);
    }
}
