package com.termux.ui.ide.agent;

import org.junit.Test;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.Assert.*;

public class IdeAgentResourcesTest {
    @Test public void conflictingFileWaitsButOtherFilesAndProjectsProceed()throws Exception {
        Object a=new Object(),b=new Object();CountDownLatch waiting=new CountDownLatch(1),acquired=new CountDownLatch(1);AtomicReference<Throwable> failure=new AtomicReference<>();
        try{
            IdeAgentResources.acquire(a,"a","files:/p/a",()->false,()->{});
            Thread thread=new Thread(()->{try{IdeAgentResources.acquire(b,"b","files:/p/a",()->false,waiting::countDown);acquired.countDown();}catch(Throwable error){failure.set(error);}});thread.start();
            assertTrue(waiting.await(2,TimeUnit.SECONDS));assertEquals(1,acquired.getCount());
            IdeAgentResources.acquire(b,"other-file","files:/p/b",()->false,()->fail("Independent file blocked"));
            IdeAgentResources.acquire(b,"other-project","files:/q",()->false,()->fail("Independent project blocked"));
            IdeAgentResources.release(a,"a");assertTrue(acquired.await(2,TimeUnit.SECONDS));thread.join(2000);assertNull(failure.get());
        }finally{IdeAgentResources.releaseAll(a);IdeAgentResources.releaseAll(b);}
    }
    @Test public void wholeProjectLeaseExcludesFilesAndTransferSurvivesConversationFinish()throws Exception {
        Object a=new Object(),b=new Object();AtomicBoolean cancelled=new AtomicBoolean();CountDownLatch waiting=new CountDownLatch(1);AtomicReference<Throwable> stopped=new AtomicReference<>();Object build=null;
        try{
            IdeAgentResources.acquire(a,"build","files:/p",()->false,()->{});build=IdeAgentResources.transfer(a,"build");IdeAgentResources.releaseAll(a);assertTrue(IdeAgentResources.busy("files:/p/a"));
            Thread thread=new Thread(()->{try{IdeAgentResources.acquire(b,"write","files:/p/a",cancelled::get,waiting::countDown);}catch(Throwable error){stopped.set(error);}});thread.start();assertTrue(waiting.await(2,TimeUnit.SECONDS));cancelled.set(true);thread.join(2000);assertTrue(stopped.get() instanceof java.io.InterruptedIOException);
            IdeAgentResources.releaseAll(build);assertFalse(IdeAgentResources.busy("files:/p"));
        }finally{IdeAgentResources.releaseAll(a);IdeAgentResources.releaseAll(b);if(build!=null)IdeAgentResources.releaseAll(build);}
    }
    @Test public void stoppingOneGuiOwnerDoesNotReleaseAnotherOwnersFiles()throws Exception {
        Object a=new Object(),b=new Object();try{
            IdeAgentResources.acquire(a,"gui","gui:device",()->false,()->{});IdeAgentResources.acquire(b,"write","files:/p/b",()->false,()->{});
            IdeAgentResources.releaseAll(a);assertFalse(IdeAgentResources.busy("gui:device"));assertTrue(IdeAgentResources.busy("files:/p/b"));
        }finally{IdeAgentResources.releaseAll(a);IdeAgentResources.releaseAll(b);}
    }
}
