package com.termux.ui.ide;

import com.termux.ide.debug.DebugWire;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

@androidx.annotation.RequiresApi(26)
final class IdeJdiBackend implements IdeDebugBackend {
    private final IdeDebugPipe pipe;
    private final Listener listener;
    private final Map<String,CompletableFuture<List<String>>> pending=new ConcurrentHashMap<>();
    private final AtomicLong sequence=new AtomicLong();
    private final CompletableFuture<Void> hello=new CompletableFuture<>();
    private volatile boolean closed;
    IdeJdiBackend(File directory,BooleanSupplier ended,Listener listener)throws IOException {
        this.listener=listener;pipe=new IdeDebugPipe(directory,true,this::record,ended,this::failed);pipe.start();
    }
    private void record(byte[] bytes)throws Exception {
        List<String> row=DebugWire.read(new ByteArrayInputStream(bytes));
        if(row==null||row.size()<2)throw new IOException("Invalid JDI record");
        if(row.get(0).equals("0")) {
            if(row.get(1).equals("hello")) {
                if(row.size()!=3||!row.get(2).equals(Integer.toString(DebugWire.VERSION)))throw new IOException("Incompatible JDI helper");
                hello.complete(null);
            } else if(row.get(1).equals("event")&&row.size()>=3)listener.event(row.get(2),new ArrayList<>(row.subList(3,row.size())));
            return;
        }
        CompletableFuture<List<String>> future=pending.remove(row.get(0));if(future==null)return;
        if(row.get(1).equals("error"))future.completeExceptionally(new IOException(row.size()>2?row.get(2):"JDI error"));
        else if(row.get(1).equals("result"))future.complete(new ArrayList<>(row.subList(2,row.size())));
        else future.completeExceptionally(new IOException("Unknown JDI response"));
    }
    @Override public List<String> call(String method,String... args)throws Exception {
        if(closed)throw new IOException("Debug connection closed");hello.get(15,TimeUnit.SECONDS);
        if(pending.size()>=32)throw new IOException("Debug command queue full");
        String id=Long.toString(sequence.incrementAndGet());CompletableFuture<List<String>> future=new CompletableFuture<>();pending.put(id,future);
        try {
            List<String> message=new ArrayList<>(Arrays.asList(id,method));message.addAll(Arrays.asList(args));try{DebugWire.write(pipe.output,message);}catch(IOException error){failed(error);throw error;}
            try{return future.get(15,TimeUnit.SECONDS);}catch(ExecutionException error){Throwable cause=error.getCause();if(cause instanceof Exception)throw (Exception)cause;throw error;}
        } finally {pending.remove(id);}
    }
    private void failed(Exception error) {hello.completeExceptionally(error);for(CompletableFuture<?> p:pending.values())p.completeExceptionally(error);pending.clear();if(!closed)listener.event("failure",Collections.singletonList(error.toString()));}
    @Override public void close(){closed=true;pipe.close();failed(new IOException("Debug connection closed"));}
}
