package com.termux.ui.ide;

import android.os.Handler;
import android.os.Looper;
import io.github.rosemoe.sora.event.ContentChangeEvent;
import java.io.*;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** View-local gutter, with ordered edits and debounced disk writes on the workspace I/O queue. */
@androidx.annotation.RequiresApi(26)
public final class IdeDebugEditorBinding implements AutoCloseable {
    private final IdeCodeEditor editor;
    private final File project,source;
    private static final java.util.concurrent.ExecutorService WRITES=new java.util.concurrent.ThreadPoolExecutor(0,1,1,java.util.concurrent.TimeUnit.SECONDS,new java.util.concurrent.LinkedBlockingQueue<>(),r->{Thread t=new Thread(r,"ide-breakpoints");t.setDaemon(true);return t;});
    private final Executor io=WRITES;
    private final Consumer<Exception> error;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final List<int[]> edits=new ArrayList<>();
    private final android.content.Context context;
    private volatile boolean closed;
    private long revision=-1;
    private IdeDebugSession previous;
    private final Runnable flush=this::flush;
    public IdeDebugEditorBinding(IdeCodeEditor editor,File project,File source,Consumer<Exception> error) {
        this.editor=editor;this.project=project;this.source=source;this.error=error;context=editor.getContext().getApplicationContext();
        editor.debugGutter(line->{flush();String text=editor.getText().toString();execute(()->new IdeBreakpointStore(context,project).toggle(source,line,text));});
        editor.subscribeEvent(ContentChangeEvent.class,(event,unsubscribe)->{
            if(closed)return;
            int start=event.getChangeStart().line+1,delta=event.getChangeEnd().line-event.getChangeStart().line;
            edits.add(new int[]{start,event.getAction()==ContentChangeEvent.ACTION_DELETE?delta:0,event.getAction()==ContentChangeEvent.ACTION_INSERT?delta:0});
            editor.debugLines(Collections.emptyMap(),-1);handler.removeCallbacks(flush);handler.postDelayed(flush,250);
        });
        refresh(true);
    }
    public void refresh(){refresh(false);}
    public void changed(){refresh(true);}
    public void flushNow(){flush();}
    public static void awaitPending()throws Exception {WRITES.submit(()->{}).get(5,java.util.concurrent.TimeUnit.SECONDS);}
    private void refresh(boolean force) {
        if(closed||!edits.isEmpty())return;
        IdeDebugSession session=IdeDebugSession.current();if(session!=null&&!session.belongsTo(project))session=null;
        IdeDebugSession.Snapshot state=session==null?null:session.snapshot();long next=state==null?0:state.revision;
        if(!force&&previous==session&&revision==next)return;previous=session;revision=next;
        String draft=editor.getText().toString();IdeDebugSession active=session;
        io.execute(()->{try {
            Map<Integer,String> lines=new HashMap<>();IdeBreakpointStore store=new IdeBreakpointStore(context,project);
            for(IdeBreakpointStore.Point p:store.read())if(store.relative(source).equals(p.path)) {
                String status=p.enabled?"pending":"disabled";
                if(active!=null&&state.active&&p.enabled) {
                    if(!active.sources.matchesHash(p.path,p.hash)||!active.sources.matches(source,draft))status="source changed";
                    else try{status=state.bindings.getOrDefault(active.sources.key(p.path,active.java)+":"+p.line,status);}catch(IOException unavailable){status="unavailable";}
                }
                lines.put(p.line,status);
            }
            int executing=-1;
            if(active!=null&&state.paused) {File resolved=active.sources.resolve(state.source);if(resolved!=null&&resolved.equals(source.getCanonicalFile())&&active.sources.matches(source,draft))executing=state.line;}
            final int selected=executing;handler.post(()->{if(!closed&&editor.getText().toString().equals(draft)){if(active!=null&&(IdeDebugSession.current()!=active||active.snapshot().revision!=state.revision))return;editor.debugLines(lines,selected);}});
        }catch(Exception e){handler.post(()->{if(!closed)error.accept(e);});}});
    }
    private void flush() {
        handler.removeCallbacks(flush);if(edits.isEmpty())return;
        List<int[]> batch=new ArrayList<>(edits);edits.clear();String draft=editor.getText().toString();
        execute(()->new IdeBreakpointStore(context,project).rebase(source,batch,draft));
    }
    private interface Work{void run()throws Exception;}
    private void execute(Work work){io.execute(()->{try{work.run();IdeDebugSession session=IdeDebugSession.current();if(session!=null&&session.belongsTo(project)&&session.isActive())session.refreshBreakpoints();handler.post(()->refresh(true));}catch(Exception e){handler.post(()->{if(!closed)error.accept(e);});}});}
    @Override public void close(){flush();closed=true;handler.removeCallbacksAndMessages(null);}
}
