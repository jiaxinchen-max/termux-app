package com.termux.ui.ide;

import android.content.Context;
import android.os.Looper;
import com.termux.terminal.*;
import com.termux.shared.termux.terminal.TermuxTerminalSessionClientBase;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.util.ReflectionHelpers;
import java.io.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=26,shadows={IdeLinuxConsoleTest.NativeSession.class,IdeTerminalSessionsTest.Supervisor.class})
public class IdeTerminalSessionsTest {
    @Implements(IdeSupervisor.class) public static class Supervisor {
        static boolean ready=true;
        @Implementation protected static List<String> command(Context context,File receipt,List<String> program)throws Exception {
            receipt.mkdirs();return Arrays.asList("/bin/sh","-i");
        }
        @Implementation protected static boolean complete(File receipt){return ready;}
        @Implementation protected static boolean awaitCleanup(File receipt,long timeout){return ready;}
    }
    @Before public void resetSupervisor(){Supervisor.ready=true;}
    @Test public void completedTabsReleaseLiveTerminalAndViewsWhileKeepingBoundedOutput()throws Exception {
        IdeTerminalSessions sessions=new IdeTerminalSessions();sessions.open(RuntimeEnvironment.getApplication(),"/bin/bash","/tmp",new String[]{"bash","-i"},new String[]{"TERM=xterm"});
        IdeTerminalSessions.Tab tab=sessions.selected();TerminalSession terminal=tab.shell;int[] events={0};
        tab.attach(new TermuxTerminalSessionClientBase(){@Override public void onSessionFinished(TerminalSession changed){events[0]++;}});
        byte[] bytes="result\r\n".getBytes();terminal.getEmulator().append(bytes,bytes.length);
        ReflectionHelpers.setField(terminal,"mShellExitStatus",7);
        TerminalSessionClient client=ReflectionHelpers.getField(terminal,"mClient");client.onSessionFinished(terminal);
        assertNull(tab.shell);assertEquals(7,tab.exit);assertTrue(tab.output.contains("result"));assertEquals(1,events[0]);
        IdeTerminalSessions.Cleanup closing=sessions.clear();Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(closing.isDone());closing.get();assertTrue(sessions.tabs().isEmpty());assertNull(sessions.selected());
    }
    @Test public void detachingViewKeepsProcessButDropsActivityCallbacks()throws Exception {
        IdeTerminalSessions sessions=new IdeTerminalSessions();sessions.open(RuntimeEnvironment.getApplication(),"/bin/bash","/tmp",new String[]{"bash","-i"},new String[0]);
        IdeTerminalSessions.Tab tab=sessions.selected();TerminalSession terminal=tab.shell;int[] events={0};
        tab.attach(new TermuxTerminalSessionClientBase(){@Override public void onTextChanged(TerminalSession changed){events[0]++;}});
        sessions.detachViews();TerminalSessionClient owner=ReflectionHelpers.getField(terminal,"mClient");owner.onTextChanged(terminal);
        assertEquals(0,events[0]);assertSame(terminal,tab.shell);
        owner.onSessionFinished(terminal);assertNull(tab.shell);
    }
    @Test public void failedCleanupRetainsTabAndRetryChecksReceiptAgain()throws Exception {
        IdeTerminalSessions sessions=new IdeTerminalSessions();
        sessions.open(RuntimeEnvironment.getApplication(),"/bin/bash","/tmp",new String[]{"bash","-i"},new String[0]);
        IdeTerminalSessions.Tab tab=sessions.selected();TerminalSession terminal=tab.shell;
        Supervisor.ready=false;
        TerminalSessionClient owner=ReflectionHelpers.getField(terminal,"mClient");owner.onSessionFinished(terminal);
        IdeTerminalSessions.Cleanup first=sessions.clear();await(first);
        try{first.get();fail("receipt is incomplete");}catch(java.util.concurrent.ExecutionException expected){}
        assertEquals(1,sessions.tabs().size());assertSame(tab,sessions.selected());
        Supervisor.ready=true;IdeTerminalSessions.Cleanup retry=sessions.clear();await(retry);retry.get();
        assertTrue(sessions.tabs().isEmpty());assertNull(sessions.selected());
    }
    private void await(IdeTerminalSessions.Cleanup cleanup)throws Exception {
        long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(3);
        while(!cleanup.isDone()&&System.nanoTime()<deadline){Shadows.shadowOf(Looper.getMainLooper()).idle();Thread.sleep(5);}
        assertTrue(cleanup.isDone());
    }
}
