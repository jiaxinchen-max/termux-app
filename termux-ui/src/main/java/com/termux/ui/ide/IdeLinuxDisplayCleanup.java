package com.termux.ui.ide;

import android.system.Os;
import android.system.StructStat;
import java.io.*;
import java.util.Properties;

/** Fallback after the native owner has reaped every child, never before it. */
public final class IdeLinuxDisplayCleanup {
    private IdeLinuxDisplayCleanup() { }
    public static void finish(File task,File prefix) throws Exception {
        File receipt=new File(task,"linux-display.properties");
        if(!receipt.isFile())return;
        if(!IdeSupervisor.complete(task))throw new IOException("Display processes have not finished cleanup.");
        removeResources(task,prefix);
    }
    /** Used only when a newer Android app process proves that no previous app tree survives. */
    static void recoverAfterOwnerDeath(File task,File prefix)throws Exception {
        Properties owner=IdeOrphanedTask.verify(task);
        removeResources(task,prefix);
        IdeOrphanedTask.record(task,owner);
    }
    private static void removeResources(File task,File prefix)throws Exception {
        File receipt=new File(task,"linux-display.properties");if(!receipt.isFile())return;
        Properties resources=new Properties();
        try(Reader reader=new StringReader(IdeLinuxProject.read(receipt,4096))){resources.load(reader);}
        removeOwned(new File(prefix,"tmp/.X11-unix/X85"),resources.getProperty("socket",""));
        removeOwned(new File(prefix,"tmp/.X85-lock"),resources.getProperty("lock",""));
    }
    private static void removeOwned(File file,String expected) throws Exception {
        if(!expected.matches("[0-9]+:[0-9]+"))return;
        StructStat current;
        try {current=Os.lstat(file.getPath());}
        catch(android.system.ErrnoException gone){if(gone.errno==android.system.OsConstants.ENOENT)return;throw gone;}
        if(expected.equals(current.st_dev+":"+current.st_ino)&&!file.delete())throw new IOException("Cannot release owned Linux display resource.");
    }
}
