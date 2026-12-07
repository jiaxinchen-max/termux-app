package com.termux.ui.ide;

import java.io.*;
import java.lang.reflect.*;
import java.nio.file.Files;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30)
public class IdeLanguageCloseTest {
    @Test public void closingSessionCancelsRequestWaitingForTransport() throws Exception {
        Semaphore lane = ReflectionHelpers.getStaticField(IdeNativeLanguageClient.class,"REQUESTS");
        IdeNativeLanguageClient.LanguageSession session = new IdeNativeLanguageClient.LanguageSession();
        IdeNativeLanguageClient client = new IdeNativeLanguageClient(session);
        AtomicReference<Exception> failure = new AtomicReference<>();
        lane.acquire();
        Thread pending = new Thread(() -> {
            try { client.request(RuntimeEnvironment.getApplication(),new File("a"),new File("a/A.java"),"",0,0,new JSONArray(),"complete"); }
            catch (Exception error) { failure.set(error); }
        });
        try {
            pending.start();
            long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
            while(pending.getState()!=Thread.State.TIMED_WAITING&&System.nanoTime()<until) Thread.yield();
            session.close(); session.awaitClosed(System.nanoTime()+TimeUnit.SECONDS.toNanos(2));
            pending.join(1000); assertFalse(pending.isAlive()); assertNotNull(failure.get()); assertTrue(client.isCancelled());
        } finally { lane.release(); pending.join(1000); }
    }
    @Test public void idleProcessIsActuallyReapedBeforeCloseCompletes() throws Exception {
        IdeNativeLanguageClient.LanguageSession session = new IdeNativeLanguageClient.LanguageSession();
        File receipt=Files.createTempDirectory("ide-language-close-").toFile();
        Process child=new ProcessBuilder("/bin/sh","-c","exec sleep 30").start();
        try {
            Class<?> type=Class.forName(IdeNativeLanguageClient.class.getName()+"$Worker");
            Constructor<?> constructor=type.getDeclaredConstructor(File.class,Process.class); constructor.setAccessible(true);
            Object worker=constructor.newInstance(receipt,child);
            Method track=session.getClass().getDeclaredMethod("track",type); track.setAccessible(true); track.invoke(session,worker);
            Method release=session.getClass().getDeclaredMethod("release",String.class,type); release.setAccessible(true); release.invoke(session,"a",worker);
            session.awaitClosed(System.nanoTime()+TimeUnit.SECONDS.toNanos(5));
            assertFalse(child.isAlive()); assertFalse(receipt.exists());
        } finally { child.destroyForcibly(); session.close(); }
    }
}
