package com.termux.ui.ide;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import com.termux.shared.termux.terminal.TermuxTerminalSessionClientBase;
import com.termux.terminal.TerminalSession;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Project shells owned independently of views, including during asynchronous cleanup. */
public final class IdeTerminalSessions {
    public static final int LIMIT = 4;
    /** FutureTask works on API 21; CompletableFuture is unavailable there. */
    public static final class Cleanup extends FutureTask<Void> {
        private final List<java.util.function.BiConsumer<Void,Throwable>> listeners=new ArrayList<>();
        public Cleanup(){super(()->null);}
        public static Cleanup completed(){Cleanup value=new Cleanup();value.complete(null);return value;}
        public void complete(Void ignored){set(null);}
        public void completeExceptionally(Throwable error){setException(error);}
        public void whenComplete(java.util.function.BiConsumer<Void,Throwable> listener) {
            synchronized(listeners){if(!isDone()){listeners.add(listener);return;}}
            notifyListener(listener);
        }
        private void notifyListener(java.util.function.BiConsumer<Void,Throwable> listener) {
            Throwable failure=null;try{get();}catch(Exception error){failure=error instanceof ExecutionException?error.getCause():error;}
            listener.accept(null,failure);
        }
        @Override protected void done(){
            List<java.util.function.BiConsumer<Void,Throwable>> callbacks;
            synchronized(listeners){callbacks=new ArrayList<>(listeners);listeners.clear();}
            for(java.util.function.BiConsumer<Void,Throwable> callback:callbacks)notifyListener(callback);
        }
    }
    private static final TermuxTerminalSessionClientBase DETACHED = new TermuxTerminalSessionClientBase();
    private static final Set<Tab> CLOSING = new HashSet<>();
    public static final class Tab {
        public final int number;
        public TerminalSession shell;
        public String output="";
        public int exit;
        private final File receipt;
        private final Cleanup finished=new Cleanup();
        private TermuxTerminalSessionClientBase client=DETACHED;
        private boolean closing;
        private Cleanup closeResult;
        private final TermuxTerminalSessionClientBase owner=new TermuxTerminalSessionClientBase() {
            @Override public void onTextChanged(TerminalSession changed){client.onTextChanged(changed);}
            @Override public void onColorsChanged(TerminalSession changed){client.onColorsChanged(changed);}
            @Override public void onCopyTextToClipboard(TerminalSession changed,String text){client.onCopyTextToClipboard(changed,text);}
            @Override public void onPasteTextFromClipboard(TerminalSession changed){client.onPasteTextFromClipboard(changed);}
            @Override public void onSessionFinished(TerminalSession changed){
                String text=changed.getEmulator().getScreen().getTranscriptText();int start=Math.max(0,text.length()-256*1024);
                if(start>0&&Character.isLowSurrogate(text.charAt(start)))start++;
                output=text.substring(start);exit=changed.getExitStatus();
                shell=null;changed.updateTerminalSessionClient(DETACHED);
                TermuxTerminalSessionClientBase attached=client;client=DETACHED;
                try {
                    if(!IdeSupervisor.complete(receipt))throw new IOException("Terminal process cleanup is not confirmed.");
                    finished.complete(null);
                }catch(Exception error){finished.completeExceptionally(error);}
                try {attached.onSessionFinished(changed);}
                finally {synchronized(CLOSING){CLOSING.remove(Tab.this);}}
            }
        };
        private Tab(int number,File receipt){this.number=number;this.receipt=receipt;}
        public void attach(TermuxTerminalSessionClientBase view){client=view;}
    }
    private final List<Tab> tabs = new ArrayList<>();
    private int nextNumber = 1;
    private Tab selected;
    public List<Tab> tabs(){return Collections.unmodifiableList(tabs);}
    public Tab selected(){return selected;}
    public boolean hasOpened(){return nextNumber>1;}
    public boolean isFull(){return tabs.size()>=LIMIT;}
    @androidx.annotation.RequiresApi(26)
    public void open(Context context,String shellPath,String directory,String[] args,String[] environment) throws Exception {
        if(isFull())return;
        File receipt=new File(context.getFilesDir(),"ide-terminals/"+UUID.randomUUID());
        List<String> program=new ArrayList<>();program.add(shellPath);
        // TerminalSession argv[0] names the shell; execvp receives the real path.
        program.addAll(Arrays.asList(args).subList(1,args.length));
        List<String> command=IdeSupervisor.command(context,receipt,program);
        Tab tab=new Tab(nextNumber++,receipt);
        tab.shell=new TerminalSession(command.get(0),directory,command.toArray(new String[0]),environment,2000,tab.owner);
        tab.shell.updateSize(80,24); // Never leave a lazy, unowned process start behind a closing view.
        selected=tab;tabs.add(tab);
    }
    public void select(Tab tab){selected=tab;}
    public Cleanup close(Tab tab) {
        if(tab.closing)return tab.closeResult;
        tab.closing=true;tab.closeResult=new Cleanup();
        Cleanup result=tab.closeResult;
        // A failed cleanup receipt may become complete later; a retry must verify it again.
        if (tab.shell == null && failed(tab.finished)) {
            new Thread(() -> {
                Exception failure = null;
                try {
                    if (!IdeSupervisor.awaitCleanup(tab.receipt, 10000))
                        throw new IOException("Terminal process cleanup is not confirmed.");
                } catch (Exception error) { failure = error; }
                final Exception error = failure;
                new Handler(Looper.getMainLooper()).post(() -> {
                    if (error == null) { removeClosed(tab); result.complete(null); }
                    else { tab.closing = false; result.completeExceptionally(error); }
                });
            }, "ide-terminal-retry").start();
            return result;
        }
        if(tab.shell!=null) {
            synchronized(CLOSING){CLOSING.add(tab);}
            new Thread(()->{
                try {
                    IdeSupervisor.stop(tab.receipt);
                    tab.finished.get(12,TimeUnit.SECONDS);
                }catch(Exception error){
                    new Handler(Looper.getMainLooper()).post(()->{tab.closing=false;result.completeExceptionally(error);});
                }
            },"ide-terminal-close").start();
        }
        tab.finished.whenComplete((done,error)->new Handler(Looper.getMainLooper()).post(()->{
            if(error!=null){tab.closing=false;result.completeExceptionally(error);return;}
            removeClosed(tab);result.complete(null);
        }));
        return result;
    }
    private static boolean failed(Cleanup result) {
        if (!result.isDone()) return false;
        try { result.get(); return false; } catch (Exception error) { return true; }
    }
    private void removeClosed(Tab tab) {
        int index=tabs.indexOf(tab);tabs.remove(tab);
        if(selected==tab)selected=tabs.isEmpty()?null:tabs.get(Math.max(0,Math.min(index,tabs.size()-1)));
        if(tab.receipt.isDirectory())for(File file:Optional.ofNullable(tab.receipt.listFiles()).orElse(new File[0]))file.delete();
        tab.receipt.delete();
    }
    public void detachViews(){for(Tab tab:tabs)tab.client=DETACHED;}
    public Cleanup clear() {
        detachViews();
        List<Cleanup> jobs=new ArrayList<>();
        for(Tab tab:new ArrayList<>(tabs))jobs.add(close(tab));
        Cleanup all=new Cleanup();
        if(jobs.isEmpty()){nextNumber=1;all.complete(null);return all;}
        java.util.concurrent.atomic.AtomicInteger remaining=new java.util.concurrent.atomic.AtomicInteger(jobs.size());
        for(Cleanup job:jobs)job.whenComplete((done,error)->{
            if(error!=null)all.completeExceptionally(error);
            else if(remaining.decrementAndGet()==0){if(tabs.isEmpty())nextNumber=1;all.complete(null);}
        });
        return all;
    }
}
