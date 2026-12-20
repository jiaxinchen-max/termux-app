package com.termux.x11.controller.winhandler;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.*;
import static org.junit.Assert.*;

public class WineTextClientTest {
    private WineTextClient client;
    private final BlockingQueue<byte[]> sent=new LinkedBlockingQueue<>();
    private final Object owner=new Object();
    private final CountDownLatch done=new CountDownLatch(1);
    private final AtomicInteger result=new AtomicInteger();
    private final AtomicBoolean current=new AtomicBoolean(true);
    @Before public void setup(){client=new WineTextClient(sent::add,123456,200);}
    @After public void close(){client.close();}
    private void submit(String text){assertTrue(client.submit(owner,text,current::get,r->{result.set(r);done.countDown();}));}
    private byte[] take(int command) throws Exception {
        byte[] value=sent.poll(2,TimeUnit.SECONDS);assertNotNull("missing "+command,value);assertEquals(command,value[0]&255);return value;
    }
    private byte[] response(byte[] request,int code,int status) {
        byte[] value=request.clone();ByteBuffer b=ByteBuffer.wrap(value).order(ByteOrder.LITTLE_ENDIAN);
        b.put(0,(byte)code).put(2,(byte)status).putLong(4,9999).putLong(28,555).putInt(36,777);return value;
    }
    private void hello() throws Exception {byte[] value=take(32);client.receive(response(value,32,1),64);}
    private void finished(int expected) throws Exception {assertTrue(done.await(3,TimeUnit.SECONDS));assertEquals(expected,result.get());}
    private byte[] throughCommit(List<byte[]> fragments) throws Exception {
        hello();take(33);
        for(;;){byte[] value=sent.poll(2,TimeUnit.SECONDS);assertNotNull(value);if(value[0]==35)return value;assertEquals(34,value[0]);fragments.add(value);}
    }
    @Test public void fragmentedUnicodeWaitsForMatchingCommitAcknowledgement() throws Exception {
        String text="你好abcdefghij🙂再次输入";submit(text);List<byte[]> fragments=new ArrayList<>();
        byte[] commit=throughCommit(fragments);assertEquals(1,done.getCount());
        char[] rebuilt=new char[text.length()];
        for(byte[] value:fragments){ByteBuffer b=ByteBuffer.wrap(value).order(ByteOrder.LITTLE_ENDIAN);int at=b.getShort(26)&65535;for(int i=0;i<(value[3]&255);++i)rebuilt[at+i]=b.getChar(40+i*2);}
        assertEquals(text,new String(rebuilt));
        client.receive(response(commit,36,1),64);finished(WineTextClient.OK);
    }
    @Test public void absentOldBridgeIsRejectedBeforeCommitAndNeverFallsBackToKeysyms() throws Exception {
        submit("你好");take(32);finished(WineTextClient.REJECTED);assertTrue(sent.isEmpty());
    }
    @Test public void lostAcknowledgementIsUnknownWithoutAutomaticCommitRetry() throws Exception {
        submit("你好");throughCommit(new ArrayList<>());finished(WineTextClient.UNKNOWN);assertTrue(sent.isEmpty());
    }
    @Test public void rejectsMalformedUtf16AndAllowsOnlyOneTransaction() throws Exception {
        assertFalse(client.submit(owner,"\ud800",current::get,r->fail()));
        assertFalse(client.submit(owner,"a\u0000b",current::get,r->fail()));
        submit("你好");assertFalse(client.submit(owner,"第二条",current::get,r->fail()));client.cancel(owner);finished(WineTextClient.REJECTED);
    }
    @Test public void wrongIdVersionEpochAndOversizedResponsesAreIgnored() throws Exception {
        submit("你好");byte[] commit=throughCommit(new ArrayList<>());
        byte[] reply=response(commit,36,1);reply[20]^=1;client.receive(reply,64);
        reply=response(commit,36,1);reply[4]^=1;client.receive(reply,64);
        reply=response(commit,36,1);reply[1]=2;client.receive(reply,64);
        client.receive(response(commit,36,1),65);
        client.receive(response(commit,36,1),64);finished(WineTextClient.OK);
    }
    @Test public void cancelBeforeAndAfterCommitHasDifferentCertainty() throws Exception {
        submit("你好");throughCommit(new ArrayList<>());client.cancel(new Object());assertEquals(1,done.getCount());
        client.cancel(owner);finished(WineTextClient.UNKNOWN);
    }
    @Test public void changedTargetCannotAcceptLateAcknowledgement() throws Exception {
        submit("你好");take(32);current.set(false);finished(WineTextClient.REJECTED);assertTrue(sent.isEmpty());
    }
}
