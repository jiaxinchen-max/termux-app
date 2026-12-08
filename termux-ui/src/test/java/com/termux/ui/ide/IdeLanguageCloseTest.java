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
    @Test public void pauseCancelsWaitingRequestsAndRejectsLateRequestsUntilResume() throws Exception {
        Semaphore lane = ReflectionHelpers.getStaticField(IdeNativeLanguageClient.class, "REQUESTS");
        IdeNativeLanguageClient.LanguageSession session = new IdeNativeLanguageClient.LanguageSession();
        IdeNativeLanguageClient client = new IdeNativeLanguageClient(session);
        AtomicReference<Exception> failure = new AtomicReference<>();
        lane.acquire();
        Thread pending = new Thread(() -> {
            try { client.request(null, null, null, "", 0, 0, null, "complete"); }
            catch (Exception error) { failure.set(error); }
        });
        try {
            pending.start();
            long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (pending.getState() != Thread.State.TIMED_WAITING && System.nanoTime() < until) Thread.yield();
            session.setPaused(true); pending.join(2000);
            assertFalse(pending.isAlive()); assertTrue(client.isCancelled());
            assertTrue(String.valueOf(failure.get()), failure.get() instanceof InterruptedIOException);
            try {
                new IdeNativeLanguageClient(session).request(null, null, null, "", 0, 0, null, "complete");
                fail("Late request entered a paused session");
            } catch (InterruptedIOException expected) { }
            assertEquals(0, lane.availablePermits());
        } finally { session.close(); lane.release(); pending.join(2000); }
        session.awaitClosed(System.nanoTime() + TimeUnit.SECONDS.toNanos(2));
    }

    @Test public void supersedingAnActiveReceiptKeepsProcessWarmButPauseReapsIt() throws Exception {
        IdeNativeLanguageClient.LanguageSession session = new IdeNativeLanguageClient.LanguageSession();
        IdeNativeLanguageClient client = new IdeNativeLanguageClient(session);
        File receipt = Files.createTempDirectory("ide-language-supersede-").toFile();
        Process child = new ProcessBuilder("/bin/sh", "-c", "exec sleep 30").start();
        try {
            Class<?> type = Class.forName(IdeNativeLanguageClient.class.getName() + "$Worker");
            Constructor<?> constructor = type.getDeclaredConstructor(File.class, Process.class); constructor.setAccessible(true);
            Object worker = constructor.newInstance(receipt, child);
            Method track = session.getClass().getDeclaredMethod("track", type); track.setAccessible(true); track.invoke(session, worker);
            Method enter = session.getClass().getDeclaredMethod("enter", IdeNativeLanguageClient.class); enter.setAccessible(true); enter.invoke(session, client);
            ReflectionHelpers.setField(client, "active", worker);
            client.supersede(); assertTrue(child.isAlive()); assertFalse(client.isCancelled());
            session.setPaused(true); assertTrue(client.isCancelled());
            assertTrue("Pause must reap an active superseded process", child.waitFor(5, TimeUnit.SECONDS));
            Method leave = session.getClass().getDeclaredMethod("leave", IdeNativeLanguageClient.class); leave.setAccessible(true); leave.invoke(session, client);
            session.awaitClosed(System.nanoTime() + TimeUnit.SECONDS.toNanos(5));
            assertFalse(receipt.exists());
        } finally { child.destroyForcibly(); session.close(); }
    }

    private IdeCompletionSnapshot warmSnapshot() throws Exception {
        File project = new File(RuntimeEnvironment.getApplication().getFilesDir(), "not-synced");
        File file = new File(project, "Use.java");
        IdeEditorSession editor = new IdeEditorSession();
        editor.documents.put(file.getPath(), new IdeEditorSession.Document("class Use {}", "class Use {}"));
        return new IdeCompletionSnapshot(project, file, editor, 0, false);
    }
    @Test public void backgroundPrewarmNeverQueuesBehindForegroundTransport() throws Exception {
        Semaphore lane = ReflectionHelpers.getStaticField(IdeNativeLanguageClient.class, "REQUESTS");
        IdeNativeLanguageClient.LanguageSession session = new IdeNativeLanguageClient.LanguageSession();
        lane.acquire();
        try {
            session.prewarm(RuntimeEnvironment.getApplication(), warmSnapshot());
            Future<?> warmup = ReflectionHelpers.getField(session, "warmup");
            warmup.get(2, TimeUnit.SECONDS);
            assertEquals(0, lane.availablePermits());
            assertNull(ReflectionHelpers.getField(session, "warmingFile"));
        } finally { lane.release(); session.awaitClosed(System.nanoTime() + TimeUnit.SECONDS.toNanos(2)); }
    }
    @Test public void unsyncedProjectPrewarmDoesNotCreateComponentsOrLaunchTasks() throws Exception {
        IdeNativeLanguageClient.LanguageSession session = new IdeNativeLanguageClient.LanguageSession();
        File files = RuntimeEnvironment.getApplication().getFilesDir();
        try {
            session.prewarm(RuntimeEnvironment.getApplication(), warmSnapshot());
            Future<?> warmup = ReflectionHelpers.getField(session, "warmup"); warmup.get(4, TimeUnit.SECONDS);
            assertNull(ReflectionHelpers.getField(session, "warmingFile"));
            assertFalse(new File(files, "ide-language-tasks").exists());
            assertFalse(new File(files, "ide-components").exists());
        } finally { session.awaitClosed(System.nanoTime() + TimeUnit.SECONDS.toNanos(2)); }
    }

}
