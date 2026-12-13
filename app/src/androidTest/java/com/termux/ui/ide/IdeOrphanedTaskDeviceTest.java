package com.termux.ui.ide;

import android.content.Context;
import android.os.Process;
import android.system.Os;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import java.nio.file.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeOrphanedTaskDeviceTest {
    @Test public void missingReceiptRecoversOnlyDeadOwnerAndPreservesReplacementResources()throws Exception {
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();File root=Files.createTempDirectory(app.getCacheDir().toPath(),"orphan-recovery-").toFile(),job=new File(root,"job"),prefix=new File(root,"prefix");assertTrue(job.mkdir());
        File socket=new File(prefix,"tmp/.X11-unix/X85"),lock=new File(prefix,"tmp/.X85-lock");assertTrue(socket.getParentFile().mkdirs());Files.write(socket.toPath(),new byte[]{1});Files.write(lock.toPath(),new byte[]{1});
        try{
            String socketId=Os.lstat(socket.getPath()).st_dev+":"+Os.lstat(socket.getPath()).st_ino;
            Files.write(new File(job,"linux-display.properties").toPath(),("socket="+socketId+"\nlock=0:0\n").getBytes());
            File owner=new File(job,"supervisor.properties");Files.write(owner.toPath(),("pid="+Process.myPid()+"\nbirth="+IdeSupervisor.birth(Process.myPid())+"\n").getBytes());
            assertThrows(IOException.class,()->IdeLinuxDisplayCleanup.recoverAfterOwnerDeath(job,prefix));assertTrue(socket.isFile());
            assertFalse(new File("/proc/2147483000").exists());Files.write(owner.toPath(),"pid=2147483000\nbirth=1\n".getBytes());
            IdeLinuxDisplayCleanup.recoverAfterOwnerDeath(job,prefix);
            assertFalse(socket.exists());assertTrue(lock.isFile());assertFalse(IdeSupervisor.complete(job));assertFalse(new File(job,"supervisor.result").exists());
            assertTrue(new File(job,"supervisor.recovery.properties").isFile());
        }finally{try(java.util.stream.Stream<Path> paths=Files.walk(root.toPath())){paths.sorted(java.util.Comparator.reverseOrder()).forEach(path->{try{Files.delete(path);}catch(IOException e){throw new java.io.UncheckedIOException(e);}});}}
    }
}
