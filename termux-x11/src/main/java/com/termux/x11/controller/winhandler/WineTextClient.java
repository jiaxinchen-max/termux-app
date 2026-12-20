package com.termux.x11.controller.winhandler;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.SecureRandom;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

/** One bounded, non-retrying text transaction. No text is logged or persisted. */
public final class WineTextClient implements AutoCloseable {
    public static final int OK=1, REJECTED=2, UNKNOWN=3;
    static final int HELLO=32, BEGIN=33, DATA=34, COMMIT=35, ACK=36, CANCEL=37;
    static final int MAX_UNITS=512, CHUNK=12;
    public interface Sender { void send(byte[] packet) throws IOException; }
    public interface Callback { void completed(int result); }
    private final Sender sender;
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->new Thread(r,"wine-text"));
    private final long client;
    private final long timeoutMillis;
    private int sequence;
    private boolean closed;
    private Pending pending;

    private static final class Pending {
        final Object owner;
        final String text;
        final int id;
        final BooleanSupplier current;
        final Callback callback;
        long epoch,window;
        int pid,result;
        boolean hello,committed,cancelled;
        Pending(Object owner,String text,int id,BooleanSupplier current,Callback callback) {
            this.owner=owner;this.text=text;this.id=id;this.current=current;this.callback=callback;
        }
    }

    public WineTextClient(Sender sender) { this(sender,new SecureRandom().nextLong(),1500); }
    WineTextClient(Sender sender,long client,long timeoutMillis) {
        this.sender=sender;this.client=client==0?1:client;this.timeoutMillis=timeoutMillis;
    }
    public synchronized boolean submit(Object owner,String text,BooleanSupplier current,Callback callback) {
        if (closed || pending!=null || sequence==Integer.MAX_VALUE || !valid(text) || !current.getAsBoolean()) return false;
        Pending request=new Pending(owner,text,++sequence,current,callback);
        pending=request;
        worker.execute(()->run(request));
        return true;
    }
    private static boolean valid(String text) {
        if (text==null || text.isEmpty() || text.length()>MAX_UNITS) return false;
        for(int i=0;i<text.length();++i) {
            char c=text.charAt(i);
            if(c==0) return false;
            if(Character.isHighSurrogate(c)) {
                if(++i>=text.length() || !Character.isLowSurrogate(text.charAt(i))) return false;
            } else if(Character.isLowSurrogate(c)) return false;
        }
        return true;
    }
    private byte[] packet(Pending request,int code,int offset,int count) {
        ByteBuffer b=ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte)code).put((byte)1).put((byte)0).put((byte)count);
        b.putLong(request.epoch).putLong(client).putInt(request.id);
        b.putShort((short)request.text.length()).putShort((short)offset);
        b.putLong(request.window).putInt(request.pid);
        for(int i=0;i<count;++i)b.putChar(request.text.charAt(offset+i));
        return b.array();
    }
    private synchronized boolean usable(Pending request) {
        return !closed && pending==request && !request.cancelled && request.result==0 && request.current.getAsBoolean();
    }
    private void run(Pending request) {
        int result=REJECTED;
        try {
            if(!usable(request)) return;
            sender.send(packet(request,HELLO,0,0));
            if(!await(request,true)) return;
            if(!usable(request)) return;
            sender.send(packet(request,BEGIN,0,0));
            for(int offset=0;offset<request.text.length();offset+=CHUNK) {
                if(!usable(request)) return;
                sender.send(packet(request,DATA,offset,Math.min(CHUNK,request.text.length()-offset)));
            }
            synchronized(this) {
                if(!usable(request)) return;
                // From this point a lost reply is ambiguous. Never automatically resend COMMIT.
                request.committed=true;
            }
            sender.send(packet(request,COMMIT,0,0));
            await(request,false);
        } catch(IOException | RuntimeException disconnected) {
            // The result below distinguishes definitely-unsent from possibly injected input.
        } finally {
            synchronized(this) {
                result=request.result!=0?request.result:request.committed?UNKNOWN:REJECTED;
                if(pending==request)pending=null;
            }
            if(!request.committed && request.epoch!=0) {
                try{sender.send(packet(request,CANCEL,0,0));}catch(IOException | RuntimeException ignored){ }
            }
            request.callback.completed(result);
        }
    }
    private synchronized boolean await(Pending request,boolean hello) {
        long deadline=System.nanoTime()+timeoutMillis*1_000_000;
        while(usable(request) && !(hello && request.hello)) {
            long remaining=deadline-System.nanoTime();
            if(remaining<=0)return false;
            try{wait(Math.min(50,Math.max(1,remaining/1_000_000)));}
            catch(InterruptedException interrupted){Thread.currentThread().interrupt();return false;}
        }
        return hello && request.hello && usable(request);
    }
    /** Caller has already verified loopback address and Wine source port. */
    public synchronized void receive(byte[] packet,int length) {
        Pending request=pending;
        if(request==null || length!=64 || packet[1]!=1)return;
        ByteBuffer b=ByteBuffer.wrap(packet,0,length).order(ByteOrder.LITTLE_ENDIAN);
        int code=b.get(0)&255,status=b.get(2)&255;
        if((code!=HELLO && code!=ACK) || b.getLong(12)!=client || b.getInt(20)!=request.id)return;
        if(code==HELLO) {
            if(request.hello || request.committed)return;
            if(status!=OK || b.getLong(4)==0 || b.getLong(28)==0 || b.getInt(36)==0)request.result=REJECTED;
            else {
                request.epoch=b.getLong(4);request.window=b.getLong(28);request.pid=b.getInt(36);request.hello=true;
            }
        } else if(request.hello && b.getLong(4)==request.epoch && status>=OK && status<=UNKNOWN) {
            // An OK ACK is meaningful only once a COMMIT may have left this client.
            if(status!=OK || request.committed)request.result=status;
        }
        notifyAll();
    }
    public synchronized void cancel(Object owner) {
        if(pending!=null && pending.owner==owner){pending.cancelled=true;notifyAll();}
    }
    @Override public synchronized void close() {
        closed=true;if(pending!=null)pending.cancelled=true;notifyAll();worker.shutdownNow();
    }
}
