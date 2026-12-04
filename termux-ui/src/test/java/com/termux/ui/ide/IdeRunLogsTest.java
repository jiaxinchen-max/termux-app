package com.termux.ui.ide;

import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=26)
public class IdeRunLogsTest {
    @After public void cleanup(){IdeRunLogs.stop();IdeRunLogs.clear();}
    @Test public void ringAndFiltersRemainBoundedWithOriginalPriorityAndUnicode(){
        for(int i=0;i<2500;i++)IdeRunLogs.append("11-29 12:00:00.000  123  456 I Tag: line "+i+" 😀");
        IdeRunLogs.Snapshot result=IdeRunLogs.snapshot("",0);assertEquals(500,result.dropped);assertFalse(result.text.contains("line 499 "));assertTrue(result.text.contains("line 500 "));assertTrue(result.text.length()<=IdeRunLogs.MAX_CHARS);
        IdeRunLogs.append("11-29 12:00:00.001  123  456 E Tag: error 😀");assertTrue(IdeRunLogs.snapshot("ERROR",4).text.contains("error 😀"));assertFalse(IdeRunLogs.snapshot("",4).text.contains(" I Tag:"));
        for(int i=0;i<100;i++)IdeRunLogs.append(new String(new char[8192]).replace('\0','x'));assertTrue(IdeRunLogs.snapshot("",0).text.length()<=IdeRunLogs.MAX_CHARS);
        IdeRunLogs.clear();assertEquals("",IdeRunLogs.snapshot("",0).text);assertEquals(0,IdeRunLogs.snapshot("",0).dropped);
    }
    @Test public void readerTruncatesUnterminatedLinesAndKeepsNextUnicodeLine()throws Exception {
        ByteArrayOutputStream input=new ByteArrayOutputStream();for(int i=0;i<100000;i++)input.write('a');input.write("\nnext 😀\nend".getBytes(StandardCharsets.UTF_8));List<String> lines=new ArrayList<>();
        IdeRunLogs.readLines(new ByteArrayInputStream(input.toByteArray()),lines::add);assertEquals(3,lines.size());assertTrue(lines.get(0).length()<8300);assertTrue(lines.get(0).endsWith("[truncated]"));assertEquals("next 😀",lines.get(1));assertEquals("end",lines.get(2));
    }
    @Test public void initScriptUsesDebuggableApplicationBuildTypesAndQuotedPrivateAar(){
        String script=IdeLogInjection.script("/data/user/0/com.termux/files/a'b\\c.aar");assertTrue(script.contains("plugins.withId('com.android.application')"));assertTrue(script.contains("if (bt.debuggable)"));assertTrue(script.contains("'RuntimeOnly'"));assertTrue(script.contains("a\\'b\\\\c.aar"));assertFalse(script.contains("implementation "));assertFalse(script.contains(".write"));
    }
    @Test public void closedSessionCannotAllocatePipeAndHostCannotCaptureItself()throws Exception {
        android.content.Context context=org.robolectric.RuntimeEnvironment.getApplication();
        try{IdeRunLogs.start(context,context.getPackageName());fail();}catch(IOException expected){}
        assertFalse(IdeRunLogs.snapshot("",0).active);
        Parcel request=Parcel.obtain(),reply=Parcel.obtain();try{
            request.writeInterfaceToken(IdeRunLogs.TOKEN);request.writeString(context.getPackageName());request.writeInt(android.os.Process.myPid());request.writeStrongBinder(new Binder());request.setDataPosition(0);
            try{IdeRunLogs.binder(context).transact(IBinder.FIRST_CALL_TRANSACTION,request,reply,0);reply.setDataPosition(0);reply.readException();fail();}catch(SecurityException expected){}
        }finally{request.recycle();reply.recycle();}
    }
}
