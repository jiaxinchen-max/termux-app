package com.termux.ui.ide;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;

/** MI is confined to private FIFOs; the inferior owns a separate bridged PTY. */
@androidx.annotation.RequiresApi(26)
final class IdeGdbBackend implements IdeDebugBackend {
    private final IdeDebugPipe pipe;
    private final Listener listener;
    private final Map<String,CompletableFuture<IdeMi>> pending=new ConcurrentHashMap<>();
    private final Map<String,List<String>> breakpoints=new HashMap<>();
    private final Set<String> variables=new HashSet<>();
    private final Map<String,String[]> locations=new ConcurrentHashMap<>();
    private final AtomicLong sequence=new AtomicLong();
    private final CompletableFuture<Void> ready=new CompletableFuture<>();
    private volatile boolean closed,paused;
    private volatile long epoch;
    IdeGdbBackend(File directory,BooleanSupplier ended,Listener listener)throws IOException {
        this.listener=listener;pipe=new IdeDebugPipe(directory,false,this::record,ended,this::failed);pipe.start();
    }
    private void emit(String event,String... args){listener.event(event,Arrays.asList(args));}
    private void record(byte[] bytes)throws Exception {
        String text=new String(bytes,StandardCharsets.UTF_8).trim();
        if(text.equals("(gdb)")){ready.complete(null);return;}
        IdeMi record=IdeMi.parse(text);if(record==null)return;
        if(record.type=='^') {
            CompletableFuture<IdeMi> future=pending.remove(record.token);if(future==null)return;
            if(record.kind.equals("error"))future.completeExceptionally(new IOException(IdeMi.text(record.values,"msg")));
            else future.complete(record);
        } else if(record.type=='*'&&record.kind.equals("running")) {paused=false;emit("running");}
        else if(record.type=='*'&&record.kind.equals("stopped")) {
            String reason=IdeMi.text(record.values,"reason");
            if(reason.startsWith("exited")) {paused=false;emit("exited",reason,IdeMi.text(record.values,"exit-code"));return;}
            paused=true;long generation=++epoch;Map<String,Object> frame=IdeMi.object(record.values.get("frame"));
            String file=IdeMi.text(frame,"fullname");if(file.isEmpty())file=IdeMi.text(frame,"file");
            emit("stopped",Long.toString(generation),IdeMi.text(record.values,"thread-id"),file,IdeMi.text(frame,"line"),reason);
        } else if(record.type=='='&&record.kind.equals("breakpoint-modified")) {
            Map<String,Object> point=IdeMi.object(record.values.get("bkpt"));String[] wanted=locations.get(IdeMi.text(point,"number"));
            if(wanted!=null)binding(wanted[0],wanted[1],point);
        } else if(record.type=='&')emit("log",record.text);
    }
    private IdeMi mi(String command)throws Exception {
        if(closed)throw new IOException("Debug connection closed");ready.get(15,TimeUnit.SECONDS);
        if(pending.size()>=32)throw new IOException("Debug command queue full");
        String id=Long.toString(sequence.incrementAndGet());CompletableFuture<IdeMi> future=new CompletableFuture<>();pending.put(id,future);
        try{try{pipe.text(id+command);}catch(IOException error){failed(error);throw error;}return future.get(15,TimeUnit.SECONDS);}catch(ExecutionException error){throw new IOException(error.getCause()==null?error.toString():error.getCause().getMessage(),error);}finally{pending.remove(id);}
    }
    @Override public synchronized List<String> call(String method,String... a)throws Exception {
        switch(method) {
            case "attach":
                mi("-gdb-set pagination off");mi("-gdb-set confirm off");mi("-gdb-set mi-async on");
                mi("-gdb-set print elements 100");mi("-gdb-set print repeats 10");
                mi("-inferior-tty-set "+IdeMi.quote(a[1]));mi("-file-exec-and-symbols "+IdeMi.quote(a[0]));
                if(IdeMi.list(mi("-file-list-exec-source-files").values.get("files")).isEmpty())throw new IOException("The executable has no source debug information. Enable source and variable symbols in the Debug build.");break;
            case "start":mi("-break-insert -t main");mi("-exec-run");break;
            case "breakpoints": {
                String source=a[0];List<String> previous=breakpoints.remove(source);
                if(previous!=null)for(String id:previous){locations.remove(id);try{mi("-break-delete "+id);}catch(IOException ignored){}}
                List<String> ids=new ArrayList<>();breakpoints.put(source,ids);
                for(int i=1;i<a.length;i++) {
                    int line=Integer.parseInt(a[i]);if(line<1)throw new IOException("Invalid breakpoint line");
                    try {
                        Map<String,Object> point=IdeMi.object(mi("-break-insert -f "+IdeMi.quote(source+":"+line)).values.get("bkpt"));
                        String id=IdeMi.text(point,"number");if(!id.matches("[0-9.]+"))throw new IOException("Invalid GDB breakpoint id");ids.add(id);
                        locations.put(id,new String[]{source,a[i]});binding(source,a[i],point);
                    }catch(Exception error){emit("breakpoint",source,a[i],"failed",error.getMessage()==null?"":error.getMessage());}
                }
                break;
            }
            case "pause":if(!paused)mi("-exec-interrupt --all");break;
            case "continue":requirePaused(a[0]);clearVariables();mi("-exec-continue --all");break;
            case "step-over":case "step-into":case "step-out":
                requirePaused(a[1]);threadId(a[0]);clearVariables();
                mi((method.equals("step-over")?"-exec-next":method.equals("step-into")?"-exec-step":"-exec-finish")+" --thread "+a[0]);break;
            case "threads": {
                List<String> rows=new ArrayList<>();
                for(Object item:IdeMi.list(mi("-thread-info").values.get("threads"))) {
                    Map<String,Object> thread=IdeMi.object(item);String id=IdeMi.text(thread,"id");
                    rows.add(id);String name=IdeMi.text(thread,"name");rows.add(name.isEmpty()?IdeMi.text(thread,"target-id"):name);rows.add(IdeMi.text(thread,"state"));
                    if(rows.size()>=1536)break;
                }
                return rows;
            }
            case "stack": {
                requirePaused(a[1]);threadId(a[0]);List<String> rows=new ArrayList<>();
                for(Object item:IdeMi.list(mi("-stack-list-frames --thread "+a[0]+" 0 127").values.get("stack"))) {
                    Map<String,Object> frame=IdeMi.object(IdeMi.object(item).get("frame"));
                    rows.add(IdeMi.text(frame,"level"));rows.add(IdeMi.text(frame,"func"));
                    String source=IdeMi.text(frame,"fullname");rows.add(source.isEmpty()?IdeMi.text(frame,"file"):source);rows.add(IdeMi.text(frame,"line"));
                }
                return rows;
            }
            case "locals": {
                requirePaused(a[2]);threadId(a[0]);int frame=Integer.parseInt(a[1]);if(frame<0||frame>127)throw new IOException("Invalid stack frame");
                clearVariables();mi("-thread-select "+a[0]);mi("-stack-select-frame "+frame);
                List<String> rows=new ArrayList<>();
                for(Object item:IdeMi.list(mi("-stack-list-variables --simple-values").values.get("variables"))) {
                    Map<String,Object> value=IdeMi.object(item);String name=IdeMi.text(value,"name"),handle="";
                    if(name.matches("[A-Za-z_$][A-Za-z0-9_$]*")&&variables.size()<128)try {
                        Map<String,Object> object=mi("-var-create - * "+IdeMi.quote(name)).values;
                        if(!IdeMi.text(object,"numchild").equals("0")) {
                            String id=IdeMi.text(object,"name");if(id.matches("[A-Za-z0-9_.]+")){variables.add(id);handle=epoch+":"+id;}
                        } else {String id=IdeMi.text(object,"name");if(id.matches("[A-Za-z0-9_.]+"))mi("-var-delete "+id);}
                    }catch(Exception unavailable){/* Optimized/unavailable values remain visible. */}
                    rows.add(name);String display=IdeMi.text(value,"value");rows.add(display.isEmpty()?(handle.isEmpty()?"<unavailable>":"{…}"):display);rows.add(IdeMi.text(value,"type"));rows.add(handle);
                    if(rows.size()>=512)break;
                }
                return rows;
            }
            case "children": {
                requirePaused(a[3]);String prefix=epoch+":";
                if(!a[0].startsWith(prefix)||!variables.contains(a[0].substring(prefix.length())))throw new IOException("Expired variable handle");
                int from=Integer.parseInt(a[1]),count=Integer.parseInt(a[2]);if(from<0||count<1||count>100||from>100000)throw new IOException("Invalid variable page");
                List<String> rows=new ArrayList<>();
                for(Object item:IdeMi.list(mi("-var-list-children --all-values "+IdeMi.quote(a[0].substring(prefix.length()))+" "+from+" "+(from+count)).values.get("children"))) {
                    Map<String,Object> value=IdeMi.object(IdeMi.object(item).get("child"));String id=IdeMi.text(value,"name"),handle="";
                    if(!IdeMi.text(value,"numchild").equals("0")&&id.matches("[A-Za-z0-9_.]+")&&variables.size()<2048){variables.add(id);handle=epoch+":"+id;}
                    rows.add(IdeMi.text(value,"exp"));rows.add(IdeMi.text(value,"value"));rows.add(IdeMi.text(value,"type"));rows.add(handle);
                }
                return rows;
            }
            case "close":mi("-gdb-exit");break;
            default:throw new IOException("Unsupported debug method");
        }
        return Collections.emptyList();
    }
    private void binding(String source,String requested,Map<String,Object> point) {
        String line=IdeMi.text(point,"line"),address=IdeMi.text(point,"addr");
        emit("breakpoint",source,requested,address.equals("<PENDING>")?"pending":line.isEmpty()?"unavailable":line.equals(requested)?"verified":"relocated",line);
    }
    private void requirePaused(String expected)throws IOException {if(!paused||Long.parseLong(expected)!=epoch)throw new IOException("Expired pause");}
    private static void threadId(String id)throws IOException{if(!id.matches("[1-9][0-9]{0,9}"))throw new IOException("Invalid thread id");}
    private void clearVariables()throws Exception {for(String id:new ArrayList<>(variables))try{mi("-var-delete "+id);}catch(IOException ignored){}variables.clear();}
    private void failed(Exception error){ready.completeExceptionally(error);for(CompletableFuture<?> p:pending.values())p.completeExceptionally(error);pending.clear();if(!closed)emit("failure",error.toString());}
    @Override public void close(){closed=true;pipe.close();failed(new IOException("Debug connection closed"));}
}
