package com.termux.ui.ide;

import android.os.Process;
import android.system.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Cold-start recovery only: a lost native receipt is never treated as successful execution. */
final class IdeOrphanedTask {
    static final class Entry {
        final int pid,parent;final long birth;final boolean dead;
        Entry(int pid,int parent,long birth,boolean dead){this.pid=pid;this.parent=parent;this.birth=birth;this.dead=dead;}
        static Entry parse(String stat)throws IOException {
            try{
                int end=stat.lastIndexOf(')');String[] fields=stat.substring(end+2).trim().split(" +");
                return new Entry(Integer.parseInt(stat.substring(0,stat.indexOf(' '))),Integer.parseInt(fields[1]),Long.parseLong(fields[19]),"Z".equals(fields[0])||"X".equals(fields[0]));
            }catch(RuntimeException invalid){throw new IOException("Cannot verify process identity",invalid);}
        }
    }
    static void verify(int owner,long ownerBirth,int host,Map<Integer,Entry> processes)throws IOException {
        if(owner<=1||ownerBirth<=0)throw new IOException("Missing native task identity; preserve resources");
        Entry current=processes.get(host),previous=processes.get(owner);
        if(previous!=null&&previous.birth==ownerBirth&&!previous.dead)throw new IOException("Previous native task owner is still alive ("+owner+")");
        if(current==null||current.dead||current.birth<=ownerBirth)throw new IOException("Recovery requires a newer app process; preserve native task resources");
        for(Entry candidate:processes.values()){
            if(candidate.dead)continue;
            if(candidate.birth<current.birth)throw new IOException("Cannot confirm previous task cleanup: older app process "+candidate.pid+" is still alive");
            Entry at=candidate;Set<Integer> seen=new HashSet<>();
            while(at!=null&&at.pid!=host&&seen.add(at.pid))at=processes.get(at.parent);
            // Older/orphaned same-UID processes might still own task resources. Do not kill or
            // classify them by name: only the new app's verified process tree is independent.
            if(at==null||at.pid!=host)throw new IOException("Cannot confirm previous task cleanup: independent app process "+candidate.pid+" is still alive");
        }
    }
    private static Map<Integer,Entry> snapshot()throws IOException {
        File[] paths=new File("/proc").listFiles();if(paths==null)throw new IOException("Cannot inspect native task processes");
        Map<Integer,Entry> result=new HashMap<>();
        for(File path:paths){
            if(!path.getName().matches("[0-9]+"))continue;
            try{
                if(Os.stat(path.getPath()).st_uid!=Process.myUid())continue;
                Entry entry=Entry.parse(IdeLinuxProject.read(new File(path,"stat"),16384));result.put(entry.pid,entry);
            }catch(ErrnoException gone){if(gone.errno!=OsConstants.ENOENT&&gone.errno!=OsConstants.ESRCH)throw new IOException("Cannot verify process "+path.getName(),gone);}
            catch(FileNotFoundException gone){if(path.exists())throw new IOException("Cannot inspect app process "+path.getName(),gone);}
        }
        return result;
    }
    static Properties verify(File task)throws IOException {
        Properties owner=new Properties();try(InputStream in=new FileInputStream(new File(task,"supervisor.properties"))){owner.load(in);}
        try{verify(Integer.parseInt(owner.getProperty("pid","0")),Long.parseLong(owner.getProperty("birth","0")),Process.myPid(),snapshot());}
        catch(NumberFormatException invalid){throw new IOException("Invalid native task identity",invalid);}
        return owner;
    }
    static void record(File task,Properties owner)throws IOException {
        Properties audit=new Properties();audit.putAll(owner);audit.setProperty("state","interrupted");audit.setProperty("verification","previous-owner-absent; only-new-app-process-tree-alive");
        audit.setProperty("recoveredBy",Integer.toString(Process.myPid()));audit.setProperty("recoveredAt",Long.toString(System.currentTimeMillis()));
        File temporary=new File(task,"supervisor.recovery.tmp");
        try(OutputStream out=new FileOutputStream(temporary)){audit.store(out,null);}
        Files.move(temporary.toPath(),new File(task,"supervisor.recovery.properties").toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
    }
    private IdeOrphanedTask(){}
}
