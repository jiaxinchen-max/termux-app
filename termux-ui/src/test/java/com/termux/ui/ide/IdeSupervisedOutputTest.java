package com.termux.ui.ide;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.io.*;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=26)
public class IdeSupervisedOutputTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private Process exited(InputStream input) {
        return new Process() {
            public OutputStream getOutputStream(){return new ByteArrayOutputStream();}
            public InputStream getInputStream(){return input;}
            public InputStream getErrorStream(){return new ByteArrayInputStream(new byte[0]);}
            public int waitFor(){return 137;}
            public boolean waitFor(long timeout,TimeUnit unit){return true;}
            public int exitValue(){return 137;}
            public void destroy(){ }
        };
    }
    @Test(timeout=3000) public void exitedOwnerDoesNotWaitForDescendantToClosePipe() throws Exception {
        File directory=temp.newFolder();int[] checks={0};
        // The writer remains open, as with a descendant inheriting stdout after SIGKILL.
        try(PipedInputStream input=new PipedInputStream();PipedOutputStream descendant=new PipedOutputStream(input)) {
            descendant.write("last output".getBytes("UTF-8"));
            assertEquals(137,IdeBuildService.collectSupervisedOutput(exited(input),directory,()->checks[0]++));
        }
        assertEquals(1,checks[0]);assertEquals("last output",new String(Files.readAllBytes(new File(directory,"output.log").toPath()),"UTF-8"));
        assertFalse(new File(directory,"supervisor.result").exists()); // EOF never implies successful cleanup.
    }
    @Test public void queuedOutputIsDrainedAfterOwnerExit() throws Exception {
        File directory=temp.newFolder();byte[] expected=new byte[200000];java.util.Arrays.fill(expected,(byte)'x');
        assertEquals(137,IdeBuildService.collectSupervisedOutput(exited(new ByteArrayInputStream(expected)),directory,()->{}));
        assertArrayEquals(expected,Files.readAllBytes(new File(directory,"output.log").toPath()));
    }
}
