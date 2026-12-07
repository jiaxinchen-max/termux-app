package com.termux.ui.ide;

import android.os.*;
import java.lang.reflect.Constructor;
import java.util.*;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30)
public class IdeRunLogsCloseTest {
    @After public void cleanup() { IdeRunLogs.stop(); }
    @Test public void closeWaitsForQueuedReaderAndOldReceiptCannotStopNewSession() throws Exception {
        ReflectionHelpers.setStaticField(IdeRunLogs.class,"session","old");
        ReflectionHelpers.setStaticField(IdeRunLogs.class,"active",true);
        ParcelFileDescriptor[] pipe=ParcelFileDescriptor.createPipe();
        Class<?> type=Class.forName(IdeRunLogs.class.getName()+"$Reader");
        Constructor<?> constructor=type.getDeclaredConstructor(int.class,String.class,ParcelFileDescriptor.class,IBinder.class);
        constructor.setAccessible(true);Object reader=constructor.newInstance(1234,"old",pipe[0],new Binder());
        Map<Integer,Object> readers=ReflectionHelpers.getStaticField(IdeRunLogs.class,"READERS");readers.put(1234,reader);
        Set<Object> all=ReflectionHelpers.getStaticField(IdeRunLogs.class,"ALL_READERS");all.add(reader);
        try {
            IdeRunLogs.closeSession("other").run(System.nanoTime()+TimeUnit.SECONDS.toNanos(1));
            assertTrue(IdeRunLogs.snapshot("",0).active);assertEquals(1,readers.size());
            IdeProjectClose.Cleanup cleanup=IdeRunLogs.closeSession("old");
            assertFalse(IdeRunLogs.snapshot("",0).active);assertTrue(readers.isEmpty());
            FutureTask<Void> waiting=new FutureTask<>(()->{cleanup.run(System.nanoTime()+TimeUnit.SECONDS.toNanos(2));return null;});
            new Thread(waiting).start();
            try {waiting.get(100,TimeUnit.MILLISECONDS);fail("reader has not executed its finally block");}
            catch(TimeoutException expected) { }
            ReflectionHelpers.setStaticField(IdeRunLogs.class,"session","new");
            ReflectionHelpers.setStaticField(IdeRunLogs.class,"active",true);
            Thread thread=new Thread((Runnable)reader);thread.start();waiting.get(2,TimeUnit.SECONDS);thread.join(1000);
            assertFalse(thread.isAlive());assertTrue(all.isEmpty());assertTrue(IdeRunLogs.snapshot("",0).active);
            assertEquals("new",IdeRunLogs.sessionId());
        } finally { pipe[0].close();pipe[1].close(); }
    }
}
