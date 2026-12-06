package com.termux.ui.ide;

import com.termux.terminal.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.util.ReflectionHelpers;
import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.*;

/** Replace the JNI process boundary, retaining the real owner, emulator and completion callbacks. */
@RunWith(RobolectricTestRunner.class) @Config(sdk=26,shadows=IdeLinuxConsoleTest.NativeSession.class)
public class IdeLinuxConsoleTest {
    @Implements(TerminalSession.class) public static class NativeSession {
        @RealObject TerminalSession real;
        public static int starts;
        public static String input="";
        @Implementation protected void updateSize(int columns,int rows) {
            if(real.getEmulator()==null) {
                starts++;
                TerminalSessionClient client=ReflectionHelpers.getField(real,"mClient");
                ReflectionHelpers.setField(real,"mEmulator",new TerminalEmulator(real,columns,rows,2000,client));
            }
        }
        @Implementation protected void write(byte[] value,int offset,int count){input+=new String(value,offset,count,StandardCharsets.UTF_8);}
    }
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    @Before public void reset(){ReflectionHelpers.setStaticField(IdeLinuxConsole.class,"latest",null);NativeSession.starts=0;NativeSession.input="";}
    public static void finish(IdeLinuxConsole.Session session,int exit,String text) {
        byte[] bytes=text.getBytes(StandardCharsets.UTF_8);session.terminal.getEmulator().append(bytes,bytes.length);
        ReflectionHelpers.setField(session.terminal,"mShellExitStatus",exit);
        ReflectionHelpers.setField(session.terminal,"mShellPid",-1);
        TerminalSessionClient client=ReflectionHelpers.getField(session.terminal,"mClient");client.onSessionFinished(session.terminal);
    }
    public static IdeLinuxConsole.Session start(String request)throws Exception {
        return IdeLinuxConsole.start(RuntimeEnvironment.getApplication(),request,new File("/bin/bash"),new File("/tmp"),new String[]{"bash","runner.sh","program with spaces"},Collections.singletonMap("TERM","xterm-256color"));
    }
    @Test public void hiddenAndReattachedViewKeepsOneLivePtyAndAcceptsInput()throws Exception {
        String request=UUID.randomUUID().toString();IdeLinuxConsole.Session session=start(request);
        int[] first={0},second={0};Runnable old=()->first[0]++,next=()->second[0]++;
        session.attach(old);session.detach(old);assertSame(session,IdeLinuxConsole.find(request));
        session.terminal.writeCodePoint(false,'a');assertEquals("a",NativeSession.input);
        session.attach(next);session.detach(old);finish(session,7,"\u001b[31mhello\u001b[0m\r\n");
        assertEquals(1,NativeSession.starts);assertEquals(1,first[0]);assertEquals(2,second[0]);
        assertEquals(7,session.completion.get().exit);assertTrue(session.completion.get().output.contains("hello"));
        assertFalse(session.completion.get().output.contains("[31m"));assertNull(IdeLinuxConsole.find(request));assertNull(session.terminal);
    }
    @Test public void cannotReplaceALiveProcessButNextExplicitRunCanReplaceFinishedOutput()throws Exception {
        IdeLinuxConsole.Session first=start(UUID.randomUUID().toString());
        assertThrows(IOException.class,()->start(UUID.randomUUID().toString()));assertEquals(1,NativeSession.starts);
        finish(first,0,"done");IdeLinuxConsole.Session next=start(UUID.randomUUID().toString());
        assertNull(IdeLinuxConsole.find(first.request));assertSame(next,IdeLinuxConsole.find(next.request));assertEquals(2,NativeSession.starts);
    }
    @Test public void finalSnapshotIsBoundedAndReadableAfterMemorySessionIsLost()throws Exception {
        File job=temp.newFolder();String prefix=String.join("",Collections.nCopies(IdeLinuxConsole.SNAPSHOT_LIMIT,"x"));
        IdeLinuxConsole.save(job,prefix+"\nlast line");ReflectionHelpers.setStaticField(IdeLinuxConsole.class,"latest",null);
        String saved=IdeLinuxConsole.read(job);assertEquals(IdeLinuxConsole.SNAPSHOT_LIMIT,saved.length());assertTrue(saved.endsWith("last line"));
    }
}
