package com.termux.ui.ide;

import android.content.Context;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** A foreground-task-owned debugger. This class never retains an Activity or editor. */
@androidx.annotation.RequiresApi(26)
public final class IdeDebugSession {
    private static volatile IdeDebugSession latest;
    public final String request;
    public final File project;
    public final IdeDebugSources sources;
    public final boolean java;
    private final IdeBreakpointStore points;
    private final Object lock=new Object();
    private final ThreadPoolExecutor commands=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(32),r->{Thread t=new Thread(r,"ide-debug-command");t.setDaemon(true);return t;});
    private final Set<String> synced=new HashSet<>();
    private final Map<String,String> bindings=new HashMap<>();
    private volatile IdeDebugBackend backend;
    private volatile String phase="preparing",message="",failure;
    private volatile boolean active=true,stopRequested,targetExited,configured;
    private long revision,pause;
    private String thread="",source="",frame="0";
    private int line=-1;
    private List<String> threads=Collections.emptyList(),frames=Collections.emptyList(),variables=Collections.emptyList();
    private final CompletableFuture<Long> firstPause=new CompletableFuture<>();
    private final CompletableFuture<Void> stop=new CompletableFuture<>();
    public static final class Snapshot {
        public final String request,phase,message,thread,source,frame;
        public final boolean active,paused,stopping,ready,canPause;
        public final long revision,pause;
        public final int line;
        public final List<String> threads,frames,variables;
        public final Map<String,String> bindings;
        private Snapshot(IdeDebugSession s) {
            request=s.request;phase=s.phase;message=s.message;thread=s.thread;source=s.source;frame=s.frame;active=s.active;
            paused=phase.equals("paused");stopping=s.stopRequested;ready=s.configured;revision=s.revision;pause=s.pause;line=s.line;
            IdeDebugBackend connection=s.backend;canPause=connection==null||connection.canPause();
            threads=new ArrayList<>(s.threads);frames=new ArrayList<>(s.frames);variables=new ArrayList<>(s.variables);bindings=new HashMap<>(s.bindings);
        }
    }
    private IdeDebugSession(Context context,File project,String request,boolean java,IdeDebugSources sources)throws IOException {
        this.project=project.getCanonicalFile();this.request=request;this.java=java;this.sources=sources;points=new IdeBreakpointStore(context,this.project);
    }
    public static synchronized IdeDebugSession begin(Context c,File p,String request,boolean java,IdeDebugSources sources)throws IOException {
        if(latest!=null&&latest.active)throw new IOException("A debug session is already active");
        latest=new IdeDebugSession(c.getApplicationContext(),p,request,java,sources);return latest;
    }
    public static IdeDebugSession current(){return latest;}
    public boolean belongsTo(File p){try{return project.equals(p.getCanonicalFile());}catch(IOException ignored){return false;}}
    public boolean isActive(){return active;}
    public boolean isStopping(){return stopRequested;}
    public boolean hasExited(){return targetExited;}
    public String failure(){return failure;}
    public Snapshot snapshot(){synchronized(lock){return new Snapshot(this);}}
    public void phase(String value,String detail){synchronized(lock){phase=value;message=detail;revision++;}}
    void backend(IdeDebugBackend value){backend=value;}
    void ready(){synchronized(lock){configured=true;revision++;}}
    public long awaitEntry()throws Exception{return firstPause.get(15,TimeUnit.SECONDS);}
    void event(String name,List<String> a) {
        if(!active)return;
        try {
            synchronized(lock) {
                if(stopRequested&&!name.equals("exited")&&!name.equals("failure"))return;
                switch(name) {
                    case "stopped":
                        if(a.size()<5)throw new IOException("Malformed stopped event");
                        pause=Long.parseLong(a.get(0));thread=a.get(1);source=a.get(2);line=number(a.get(3));frame="0";
                        phase="paused";message=a.get(4);variables=frames=threads=Collections.emptyList();firstPause.complete(pause);revision++;
                        submit(this::reload);break;
                    case "running":
                        phase="running";message="";source="";line=-1;variables=frames=threads=Collections.emptyList();revision++;break;
                    case "breakpoint":
                        if(a.size()<3)throw new IOException("Malformed breakpoint event");
                        bindings.put(a.get(0)+":"+a.get(1),a.get(2)+(a.size()>3&&!a.get(3).isEmpty()?" · "+a.get(3):""));revision++;break;
                    case "exited":targetExited=true;phase="stopping";source="";line=-1;variables=frames=threads=Collections.emptyList();revision++;submit(()->{try{backend.call("close","detach");}catch(Exception ignored){}});break;
                    case "failure":
                        if(!stopRequested&&!targetExited) {failure=a.isEmpty()?"Debug connection failed":a.get(0);message=failure;firstPause.completeExceptionally(new IOException(failure));revision++;}break;
                    default:break;
                }
            }
        }catch(Exception error){failure=error.toString();firstPause.completeExceptionally(error);}
    }
    private static int number(String n){try{return Integer.parseInt(n);}catch(NumberFormatException invalid){return -1;}}
    synchronized void synchronizeBreakpoints()throws Exception {
        IdeDebugBackend connection=backend;if(connection==null)return;
        Map<String,List<String>> groups=new TreeMap<>();
        for(String key:synced)groups.put(key,new ArrayList<>());
        for(IdeBreakpointStore.Point point:points.read()) {
            String key;
            try{key=sources.key(point.path,java);}catch(IOException unmapped){continue;}
            List<String> lines=groups.computeIfAbsent(key,k->new ArrayList<>());
            if(point.enabled&&sources.matchesHash(point.path,point.hash)&&sources.matches(new File(project,point.path),null))lines.add(Integer.toString(point.line));
            else synchronized(lock){bindings.put(key+":"+point.line,point.enabled?"source changed":"disabled");revision++;}
        }
        for(Map.Entry<String,List<String>> entry:groups.entrySet()) {
            List<String> a=new ArrayList<>();a.add(entry.getKey());a.addAll(entry.getValue());connection.call("breakpoints",a.toArray(new String[0]));
        }
        synced.clear();synced.addAll(groups.keySet());
    }
    public void refreshBreakpoints(){submit(this::synchronizeBreakpoints);}
    public void control(String command) {
        if(!configured)return;
        Snapshot s=snapshot();
        submit(()->{
            if(backend==null||stopRequested||!configured)return;
            Snapshot now=snapshot();if(!now.active)return;
            switch(command) {
                case "pause":if(now.canPause)backend.call(command);break;
                case "continue":if(now.paused&&now.pause==s.pause)backend.call(command,Long.toString(s.pause));break;
                case "step-over":case "step-into":case "step-out":if(now.paused&&now.pause==s.pause)backend.call(command,s.thread,Long.toString(s.pause));break;
                default:throw new IOException("Unsupported debug action");
            }
        });
    }
    public void thread(String selected) {
        Snapshot s=snapshot();submit(()->{synchronized(lock){if(!phase.equals("paused")||pause!=s.pause)return;thread=selected;frame="0";variables=frames=Collections.emptyList();revision++;}reload();});
    }
    public void frame(String selected) {
        Snapshot s=snapshot();submit(()->{
            List<String> result=backend.call("locals",s.thread,selected,Long.toString(s.pause));
            synchronized(lock){if(!phase.equals("paused")||pause!=s.pause||!thread.equals(s.thread))return;
                frame=selected;variables=result;
                for(int i=0;i+3<frames.size();i+=4)if(frames.get(i).equals(selected)){source=frames.get(i+2);line=number(frames.get(i+3));break;}revision++;}
        });
    }
    public void children(String handle,int offset,java.util.function.Consumer<List<String>> result) {
        Snapshot s=snapshot();submit(()->{List<String> rows=backend.call("children",handle,Integer.toString(offset),"50",Long.toString(s.pause));
            synchronized(lock){if(!phase.equals("paused")||pause!=s.pause)return;}result.accept(rows);});
    }
    private void reload()throws Exception {
        Snapshot s=snapshot();if(!s.paused||backend==null)return;
        if(backend instanceof IdeWineDbgBackend)synchronizeBreakpoints();
        List<String> t=backend.call("threads"),f=backend.call("stack",s.thread,Long.toString(s.pause)),v;
        try{v=backend.call("locals",s.thread,s.frame,Long.toString(s.pause));}
        catch(Exception absent){v=Arrays.asList("<unavailable>",rootMessage(absent),"","");}
        synchronized(lock){if(!phase.equals("paused")||pause!=s.pause||!thread.equals(s.thread))return;
            threads=t;frames=f;variables=v;
            if(line<1&&f.size()>=4){source=f.get(2);line=number(f.get(3));}
            revision++;
        }
    }
    public CompletableFuture<Void> requestStop() {
        synchronized(lock){if(stopRequested)return stop;stopRequested=true;phase="stopping";source="";line=-1;variables=frames=threads=Collections.emptyList();revision++;}
        submit(()->{
            try{if(backend!=null)backend.call("close","terminate");stop.complete(null);}
            catch(Exception error){stop.completeExceptionally(error);}
        });
        return stop;
    }
    public void finish(Exception error) {
        synchronized(lock){active=false;phase=error==null?"finished":"failed";if(error!=null)message=rootMessage(error);source="";line=-1;variables=frames=threads=Collections.emptyList();revision++;}
        IdeDebugBackend connection=backend;if(connection!=null)connection.close();backend=null;commands.shutdownNow();
        try{commands.awaitTermination(2,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}
        firstPause.completeExceptionally(new IOException("Debug session ended"));stop.complete(null);
    }
    private interface Operation{void run()throws Exception;}
    private void submit(Operation operation) {
        if(!active)return;
        try{commands.execute(()->{try{operation.run();}catch(Exception error){synchronized(lock){message=rootMessage(error);revision++;}}});}
        catch(RejectedExecutionException full){synchronized(lock){message="Debug command queue is busy";revision++;}}
    }
    static String rootMessage(Throwable error){while(error.getCause()!=null)error=error.getCause();return error.getMessage()==null?error.getClass().getSimpleName():error.getMessage();}
}
