package com.termux.ui.ide;

import android.system.Os;
import android.system.StructStat;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.*;
import java.io.*;
import java.nio.file.Files;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=26,shadows=IdeLinuxDisplayCleanupTest.RealStat.class)
public class IdeLinuxDisplayCleanupTest {
    @Implements(Os.class) public static class RealStat {
        @Implementation protected static StructStat lstat(String file)throws android.system.ErrnoException {
            try {
                java.util.Map<String,Object> attributes=Files.readAttributes(java.nio.file.Paths.get(file),"unix:dev,ino",java.nio.file.LinkOption.NOFOLLOW_LINKS);
                return new StructStat((Long)attributes.get("dev"),(Long)attributes.get("ino"),0,1,0,0,0,0,0,0,0,0,0);
            }catch(IOException error){throw new android.system.ErrnoException("lstat",android.system.OsConstants.ENOENT);}
        }
    }
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private File job,prefix,socket,lock;
    @Before public void setup()throws Exception {
        job=temp.newFolder();prefix=temp.newFolder();socket=new File(prefix,"tmp/.X11-unix/X85");lock=new File(prefix,"tmp/.X85-lock");
        socket.getParentFile().mkdirs();Files.write(socket.toPath(),new byte[]{1});Files.write(lock.toPath(),new byte[]{1});
    }
    private String identity(File file)throws Exception {StructStat stat=Os.lstat(file.getPath());return stat.st_dev+":"+stat.st_ino;}
    private void record(boolean complete,String socketIdentity,String lockIdentity)throws Exception {
        Files.write(new File(job,"linux-display.properties").toPath(),("socket="+socketIdentity+"\nlock="+lockIdentity+"\n").getBytes());
        Files.write(new File(job,"supervisor.properties").toPath(),"pid=42\nbirth=10\n".getBytes());
        if(complete)Files.write(new File(job,"supervisor.result").toPath(),"pid=42\nbirth=10\ncleanup=complete\nexit=0\n".getBytes());
    }
    @Test public void fallbackWaitsForProcessReapAndOnlyDeletesOwnedIdentities()throws Exception {
        record(false,identity(socket),identity(lock));assertThrows(IOException.class,()->IdeLinuxDisplayCleanup.finish(job,prefix));assertTrue(socket.exists());
        record(true,identity(socket),identity(lock));IdeLinuxDisplayCleanup.finish(job,prefix);assertFalse(socket.exists());assertFalse(lock.exists());
        IdeLinuxDisplayCleanup.finish(job,prefix); // idempotent after successful cleanup
    }
    @Test public void replacementServerFilesRemainUntouched()throws Exception {
        record(true,"0:0","0:0");IdeLinuxDisplayCleanup.finish(job,prefix);assertTrue(socket.exists());assertTrue(lock.exists());
    }
}
