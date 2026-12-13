package com.termux.ui.ide;

import java.io.IOException;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class IdeOrphanedTaskTest {
    private Map<Integer,IdeOrphanedTask.Entry> entries(IdeOrphanedTask.Entry... rows){Map<Integer,IdeOrphanedTask.Entry> result=new HashMap<>();for(IdeOrphanedTask.Entry entry:rows)result.put(entry.pid,entry);return result;}
    private IdeOrphanedTask.Entry process(int pid,int parent,long birth){return new IdeOrphanedTask.Entry(pid,parent,birth,false);}
    @Test public void restartWithOnlyNewAppTreeAllowsRecoveryWithoutKillingItsServices()throws Exception {
        IdeOrphanedTask.verify(42,100,80,entries(process(80,1,200),process(81,80,210),process(82,81,220)));
    }
    @Test public void liveOriginalOwnerAndUnrestartedAppRemainBlocked(){
        assertThrows(IOException.class,()->IdeOrphanedTask.verify(42,100,80,entries(process(42,1,100),process(80,1,200))));
        assertThrows(IOException.class,()->IdeOrphanedTask.verify(42,100,80,entries(process(80,1,90))));
    }
    @Test public void oldOrUnknownIndependentProcessesPreventRecoveryAndAreNotSignalled(){
        assertThrows(IOException.class,()->IdeOrphanedTask.verify(42,100,80,entries(process(80,1,200),process(43,1,110))));
        assertThrows(IOException.class,()->IdeOrphanedTask.verify(42,100,80,entries(process(80,1,200),process(90,1,210))));
        assertThrows(IOException.class,()->IdeOrphanedTask.verify(42,100,80,entries(process(80,1,200),process(43,80,110))));
    }
    @Test public void reusedPidIsIndependentOnlyWhenItBelongsToNewAppTree()throws Exception {
        IdeOrphanedTask.verify(42,100,80,entries(process(80,1,200),process(42,80,210)));
        assertThrows(IOException.class,()->IdeOrphanedTask.verify(42,100,80,entries(process(80,1,200),process(42,1,210))));
        IdeOrphanedTask.verify(42,100,80,entries(process(80,1,200),new IdeOrphanedTask.Entry(42,1,100,true)));
    }
    @Test public void invalidIdentityAndBrokenAncestryFailClosed(){
        assertThrows(IOException.class,()->IdeOrphanedTask.verify(0,100,80,entries(process(80,1,200))));
        assertThrows(IOException.class,()->IdeOrphanedTask.verify(42,0,80,entries(process(80,1,200))));
        assertThrows(IOException.class,()->IdeOrphanedTask.verify(42,100,80,entries(process(80,1,200),process(91,92,210),process(92,91,210))));
    }
}
