package com.termux.ui.ide;

import com.termux.ide.debug.DebugWire;
import android.system.Os;
import android.system.OsConstants;
import android.system.ErrnoException;
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;

/** Private FIFO transport: polling avoids inherited writers preventing cancellation/EOF. */
final class IdeDebugPipe implements AutoCloseable {
    interface Receiver {void record(byte[] bytes)throws Exception;}
    private final RandomAccessFile readFile;
    private final FileDescriptor writeFd;
    private final FileInputStream input;
    final OutputStream output;
    private final boolean framed;
    private final byte[] delimiter;
    private final Receiver receiver;
    private final BooleanSupplier ended;
    private final java.util.function.Consumer<Exception> failure;
    private final AtomicBoolean closed=new AtomicBoolean();
    private final Thread reader;
    IdeDebugPipe(File directory,boolean framed,Receiver receiver,BooleanSupplier ended,java.util.function.Consumer<Exception> failure)throws IOException {
        this(directory, framed, "\n", receiver, ended, failure);
    }
    IdeDebugPipe(File directory,boolean framed,String delimiter,Receiver receiver,BooleanSupplier ended,java.util.function.Consumer<Exception> failure)throws IOException {
        this.framed=framed;this.receiver=receiver;this.ended=ended;this.failure=failure;
        this.delimiter=delimiter.getBytes(StandardCharsets.US_ASCII);
        readFile=new RandomAccessFile(new File(directory,"debug.events"),"rw");
        try {
            // Linux O_CLOEXEC has the same UAPI value on the supported ABIs. The
            // Android field was exposed only at API27; the kernel flag predates API21.
            writeFd=Os.open(new File(directory,"debug.commands").getPath(),OsConstants.O_RDWR|OsConstants.O_NONBLOCK|02000000,0);
        } catch(ErrnoException error){readFile.close();throw new IOException(error);}
        input=new FileInputStream(readFile.getFD());
        output=new OutputStream() {
            @Override public void write(int value)throws IOException {write(new byte[]{(byte)value});}
            @Override public synchronized void write(byte[] bytes,int offset,int length)throws IOException {
                long deadline=TimeUnit.NANOSECONDS.toMillis(System.nanoTime())+3000;
                while(length>0) {
                    if(TimeUnit.NANOSECONDS.toMillis(System.nanoTime())>deadline)throw new IOException("Debug command write timed out");
                    if(closed.get()||ended.getAsBoolean()||Thread.currentThread().isInterrupted())throw new IOException("Debug connection closed");
                    try {int count=Os.write(writeFd,bytes,offset,length);offset+=count;length-=count;}
                    catch(ErrnoException error) {
                        if(error.errno!=OsConstants.EAGAIN&&error.errno!=OsConstants.EINTR)throw new IOException(error);
                        if(TimeUnit.NANOSECONDS.toMillis(System.nanoTime())>deadline)throw new IOException("Debug command write timed out");
                        try{Thread.sleep(10);}catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw new IOException(interrupted);}
                    }
                }
            }
        };
        reader=new Thread(this::read,"ide-debug-events");reader.setDaemon(true);
    }
    void start(){reader.start();}
    private void read() {
        ByteArrayOutputStream pending=new ByteArrayOutputStream();int wanted=-1;
        try {
            while(!closed.get()) {
                int available=input.available();
                if(available==0) {if(ended.getAsBoolean())break;Thread.sleep(20);continue;}
                byte[] bytes=new byte[Math.min(available,8192)];int count=input.read(bytes);
                if(count<0)break;pending.write(bytes,0,count);
                if(pending.size()>DebugWire.LIMIT+8196)throw new IOException("Debug record exceeds limit");
                byte[] all=pending.toByteArray();int offset=0;
                while(offset<all.length) {
                    if(framed) {
                        if(all.length-offset<4)break;
                        wanted=ByteBuffer.wrap(all,offset,4).getInt();
                        if(wanted<1||wanted>DebugWire.LIMIT)throw new IOException("Invalid debug frame");
                        if(all.length-offset-4<wanted)break;
                        receiver.record(Arrays.copyOfRange(all,offset,offset+4+wanted));offset+=4+wanted;
                    } else {
                        int end=findDelimiter(all,offset);
                        if(end<0)break;
                        receiver.record(Arrays.copyOfRange(all,offset,end));offset=end+delimiter.length;
                    }
                }
                pending.reset();pending.write(all,offset,all.length-offset);
            }
            if(!closed.get())failure.accept(new EOFException("Debug process ended"));
        }catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
        catch(Exception error){if(!closed.get())failure.accept(error);}
    }
    private int findDelimiter(byte[] bytes,int start) {
        for(int i=start;i<=bytes.length-delimiter.length;i++) {
            if(delimiter.length>1&&i!=start&&bytes[i-1]!='\n')continue;
            int j=0;
            while(j<delimiter.length&&bytes[i+j]==delimiter[j])j++;
            if(j==delimiter.length)return i;
        }
        return -1;
    }
    void text(String line)throws IOException {
        synchronized(output){output.write((line+"\n").getBytes(StandardCharsets.UTF_8));output.flush();}
    }
    @Override public void close() {
        if(!closed.compareAndSet(false,true))return;
        reader.interrupt();if(Thread.currentThread()!=reader)try{reader.join(1500);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        try{readFile.close();}catch(IOException ignored){}try{Os.close(writeFd);}catch(ErrnoException ignored){}
    }
}
