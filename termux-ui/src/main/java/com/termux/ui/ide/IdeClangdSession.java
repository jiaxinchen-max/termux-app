package com.termux.ui.ide;

import android.content.Context;
import com.termux.shared.termux.TermuxConstants;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BooleanSupplier;
import org.json.*;

/** One bounded native LSP worker per IDE session. Owns no Activity, View or editor callback. */
final class IdeClangdSession implements AutoCloseable {
    private static final File CLANGD = new File(TermuxConstants.TERMUX_PREFIX_DIR_PATH, "bin/clangd");
    private static final ThreadPoolExecutor WARMUP = new ThreadPoolExecutor(1,1,30,TimeUnit.SECONDS,
        new LinkedBlockingQueue<>(), task -> {Thread t=new Thread(task,"ide-clangd-warmup");t.setDaemon(true);return t;});
    private static final ScheduledThreadPoolExecutor CLEANUP = new ScheduledThreadPoolExecutor(2,
        task -> {Thread t=new Thread(task,"ide-clangd-cleanup");t.setDaemon(true);return t;});
    static { WARMUP.allowCoreThreadTimeOut(true); CLEANUP.setRemoveOnCancelPolicy(true); }
    private final ReentrantLock lane = new ReentrantLock();
    private final Set<Worker> workers = new HashSet<>();
    private Worker current;
    private boolean closed, paused;
    private Future<?> warming;
    private String warmingFile;
    private ScheduledFuture<?> expiry;
    private long epoch, idleSerial;
    // Monotonic diagnostics, also used by the device lifecycle/performance checks.
    volatile long starts, changes, sessionId, queries, lastQueryMillis;

    synchronized void prewarm(Context context, IdeCompletionSnapshot snapshot) {
        if (closed || paused || !CLANGD.canExecute() || snapshot.sources.file.getPath().equals(warmingFile)) return;
        if (warming != null) {
            warming.cancel(false);
            if (warming instanceof Runnable) WARMUP.remove((Runnable)warming);
        }
        warmingFile=snapshot.sources.file.getPath();
        Context application=context.getApplicationContext(); long generation=++epoch;
        warming=WARMUP.submit(() -> {
            try {request(application,snapshot.sources,snapshot.sources.file,snapshot.sources.text,
                Collections.emptyList(),IdeClangdNavigation.Query.COMPLETION,false,() -> obsolete(generation));}
            catch (Exception unavailable) {synchronized(this){if(generation==epoch)warmingFile=null;}}
        });
    }
    private synchronized boolean obsolete(long generation) {return closed || paused || generation!=epoch;}
    private void check(BooleanSupplier cancelled) throws InterruptedIOException {
        synchronized(this) {if(closed || paused)throw new InterruptedIOException("Native language session closed or paused");}
        if(cancelled.getAsBoolean() || Thread.currentThread().isInterrupted())throw new InterruptedIOException("Native request superseded");
    }

    Map<Integer,Object> request(Context context,IdeDiagnosticsSnapshot receipt,File source,String text,
            List<Integer> offsets,IdeClangdNavigation.Query query,boolean useIndex,BooleanSupplier cancelled) throws Exception {
        while(!lane.tryLock(50,TimeUnit.MILLISECONDS))check(cancelled);
        Worker worker=null;
        long started=System.nanoTime();
        boolean healthy=false;
        try {
            check(cancelled);
            File root=receipt.project.getCanonicalFile(), active=source.getCanonicalFile();
            if(!IdeClangdNavigation.inside(root,active) || !IdeClangdNavigation.supports(active))throw new IOException("Invalid native source");
            if(!CLANGD.canExecute())throw new IOException(context.getString(com.termux.ui.R.string.ide_native_missing_clangd));
            IdeToolchain tools=new IdeToolchain(context);
            File database=IdeNativeCompilationDatabase.find(context,tools,root,active);
            File copied=database==null?null:IdeClangdNavigation.copyDatabase(context,database);
            JSONArray fallback=IdeAlgorithmLanguage.nativeFallbackFlags(root,active);
            String databaseKey=copied==null?"":IdeModelFingerprint.hex(MessageDigest.getInstance("SHA-256")
                .digest(Files.readAllBytes(new File(copied,"compile_commands.json").toPath())));
            String key=root.getPath()+"\n"+tools.identity()+"\n"+CLANGD.lastModified()+":"+CLANGD.length()
                +"\n"+databaseKey+"\n"+fallback;
            Worker previous;
            synchronized(this) {
                check(cancelled); cancelExpiry(); previous=current;
                if(previous!=null && (!key.equals(previous.key) || !previous.child.isAlive()))current=null;
                else previous=null;
                worker=current;
            }
            if(previous!=null)previous.close();
            if(worker==null) {
                check(cancelled);
                worker=new Worker(context,tools,root,copied,fallback,key);
                synchronized(this) {
                    workers.removeIf(w -> w.reaped.getCount()==0);
                    workers.add(worker); starts++;sessionId=starts;
                    if(closed || paused) {worker.abort();throw new InterruptedIOException("Native session closed during startup");}
                    current=worker;
                }
                worker.initialize(root,fallback);
            }
            Map<File,String> drafts=IdeClangdNavigation.drafts(root,receipt.documents());
            drafts.remove(active);drafts.put(active,text);
            changes+=worker.update(receipt,active,drafts);
            Map<Integer,Object> responses=new LinkedHashMap<>();
            healthy=true;
            if(useIndex)for(File file:drafts.keySet())if(!file.equals(active)&&receipt.hasDraft(file)) {
                worker.rpc.call("textDocument/documentSymbol",new JSONObject().put("textDocument",new JSONObject().put("uri",IdeClangdNavigation.uri(file))),15,
                    () -> cancelled.getAsBoolean() || unavailable());
            }
            for(int offset:offsets) {
                check(cancelled);
                JSONObject params=new JSONObject().put("textDocument",new JSONObject().put("uri",IdeClangdNavigation.uri(active)))
                    .put("position",IdeClangdNavigation.position(text,offset));
                responses.put(offset,worker.rpc.call(query.method,params,query==IdeClangdNavigation.Query.COMPLETION?30:15,
                    () -> cancelled.getAsBoolean() || unavailable()));
            }
            if(useIndex && copied!=null) {
                worker.indexed.await(2500,TimeUnit.MILLISECONDS);
                for(int offset:offsets) {
                    check(cancelled);
                    JSONObject params=new JSONObject().put("textDocument",new JSONObject().put("uri",IdeClangdNavigation.uri(active)))
                        .put("position",IdeClangdNavigation.position(text,offset));
                    Object indexed=worker.rpc.call(query.method,params,8,() -> cancelled.getAsBoolean() || unavailable());
                    if(indexed instanceof JSONObject || indexed instanceof JSONArray&&((JSONArray)indexed).length()>0)responses.put(offset,indexed);
                }
            }
            check(cancelled);
            if(!offsets.isEmpty()){queries++;lastQueryMillis=TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-started);}
            return responses;
        } catch (InterruptedIOException cancelledRequest) {
            // LSP cancellation only affects the stale response. Preserve the in-flight preamble.
            throw cancelledRequest;
        } catch (Exception failure) {
            healthy=false;
            if(worker!=null)throw worker.explain(failure);
            throw failure;
        } finally {
            if(worker!=null) {
                synchronized(this) {
                    if(!healthy || closed || paused || !worker.child.isAlive()) {
                        if(current==worker)current=null;
                        worker.abort();
                    } else if(current==worker) {
                        Worker idle=worker; long idleToken=++idleSerial;
                        expiry=CLEANUP.schedule(() -> expire(idle,idleToken),120,TimeUnit.SECONDS);
                    }
                }
            }
            lane.unlock();
        }
    }
    private synchronized boolean unavailable(){return closed || paused;}
    private synchronized void cancelExpiry(){idleSerial++;if(expiry!=null)expiry.cancel(false);expiry=null;}
    private synchronized void expire(Worker worker,long idleToken) {
        if(current!=worker || idleToken!=idleSerial)return;
        current=null;warmingFile=null;worker.abort();
    }
    synchronized void setPaused(boolean value) {
        paused=value;
        if(value)drop();
    }
    private void drop() {
        epoch++;warmingFile=null;cancelExpiry();
        if(warming!=null){warming.cancel(false);if(warming instanceof Runnable)WARMUP.remove((Runnable)warming);warming=null;}
        if(current!=null){current.abort();current=null;}
    }
    @Override public synchronized void close(){closed=true;drop();for(Worker worker:workers)worker.abort();}
    void awaitClosed(long deadline) throws Exception {
        close(); Worker[] pending;
        // A worker may still be registering after its process was started. Drain the lane first.
        while(lane.isLocked())TimeUnit.MILLISECONDS.sleep(Math.min(20,TimeUnit.NANOSECONDS.toMillis(IdeProjectClose.remaining(deadline))+1));
        synchronized(this){pending=workers.toArray(new Worker[0]);}
        for(Worker worker:pending) {
            if(!worker.reaped.await(IdeProjectClose.remaining(deadline),TimeUnit.NANOSECONDS) || worker.child.isAlive())
                throw new IOException("Native language process cleanup is pending");
        }
    }

    /** UTF-16 incremental edit with boundaries kept outside surrogate pairs and CRLF. */
    static JSONObject change(String before,String after) throws Exception {
        int start=0,end=before.length(),replacementEnd=after.length();
        while(start<end && start<replacementEnd && before.charAt(start)==after.charAt(start))start++;
        if(split(before,start) || split(after,start))start--;
        while(end>start && replacementEnd>start && before.charAt(end-1)==after.charAt(replacementEnd-1)){end--;replacementEnd--;}
        if(split(before,end) || split(after,replacementEnd)){end++;replacementEnd++;}
        return new JSONObject().put("range",new JSONObject().put("start",IdeClangdNavigation.position(before,start))
            .put("end",IdeClangdNavigation.position(before,end))).put("text",after.substring(start,replacementEnd));
    }
    private static boolean split(String text,int offset) {
        return offset>0 && offset<text.length() && (Character.isHighSurrogate(text.charAt(offset-1))&&Character.isLowSurrogate(text.charAt(offset))
            || text.charAt(offset-1)=='\r'&&text.charAt(offset)=='\n');
    }

    private static final class Document {
        String text; int version=1;
        Document(String value){text=value;}
    }
    private static final class Worker implements AutoCloseable {
        final String key;
        final Process child;
        final IdeToolingRpc rpc;
        final File errorLog;
        final CountDownLatch indexed=new CountDownLatch(1), reaped=new CountDownLatch(1);
        final AtomicBoolean closing=new AtomicBoolean();
        final LinkedHashMap<File,Document> documents=new LinkedHashMap<>();
        Worker(Context context,IdeToolchain tools,File root,File database,JSONArray fallback,String key) throws Exception {
            this.key=key;
            List<String> command=new ArrayList<>(Arrays.asList(CLANGD.getPath(),"--log=error","--enable-config=false",
                "--offset-encoding=utf-16","-j=2","--limit-results=24","--header-insertion=never","--completion-parse=always",
                "--completion-style=detailed","--function-arg-placeholders=true","--pch-storage=memory",
                database==null?"--background-index=false":"--background-index"));
            if(database!=null)command.add("--compile-commands-dir="+database.getPath());
            errorLog=File.createTempFile("ide-clangd-session-",".log",context.getCacheDir());
            ProcessBuilder builder=new ProcessBuilder(command).directory(root).redirectError(errorLog);
            builder.environment().clear();builder.environment().putAll(tools.environment(context));
            try{child=builder.start();}catch(IOException failure){errorLog.delete();throw failure;}
            rpc=new IdeToolingRpc(child.getInputStream(),child.getOutputStream(),new IdeToolingRpc.Client(){
                public Object request(String method,Object params) throws Exception {
                    if(method.equals("window/workDoneProgress/create"))return null;throw new IOException("Unexpected native callback: "+method);
                }
                public void notification(String method,Object params) {
                    if(method.equals("$/progress") && params instanceof JSONObject) {
                        JSONObject progress=(JSONObject)params,value=progress.optJSONObject("value");
                        if(value!=null && progress.optString("token").equals("backgroundIndexProgress") && value.optString("kind").equals("end"))indexed.countDown();
                    }
                }
            });
        }
        void initialize(File root,JSONArray fallback) throws Exception {
            JSONObject capabilities=new JSONObject().put("general",new JSONObject().put("positionEncodings",new JSONArray().put("utf-16")))
                .put("window",new JSONObject().put("workDoneProgress",true))
                .put("textDocument",new JSONObject().put("completion",new JSONObject().put("completionItem",new JSONObject().put("snippetSupport",true))));
            JSONObject params=new JSONObject().put("processId",android.os.Process.myPid()).put("rootUri",IdeClangdNavigation.uri(root)).put("capabilities",capabilities);
            if(fallback!=null)params.put("initializationOptions",new JSONObject().put("fallbackFlags",fallback));
            // Initialization must finish even if typing supersedes the first completion request.
            rpc.call("initialize",params,8);
            rpc.notifyServer("initialized",new JSONObject());
        }
        int update(IdeDiagnosticsSnapshot receipt,File active,Map<File,String> drafts) throws Exception {
            LinkedHashMap<File,String> wanted=new LinkedHashMap<>();int clean=0;
            for(Map.Entry<File,String> entry:drafts.entrySet())if(!entry.getKey().equals(active)&&receipt.hasDraft(entry.getKey()))wanted.put(entry.getKey(),entry.getValue());
            if(wanted.size()>64)throw new IOException("Too many unsaved native source overlays");
            List<File> recent=new ArrayList<>(documents.keySet());Collections.reverse(recent);
            for(File file:recent)if(!file.equals(active)&&drafts.containsKey(file)&&!wanted.containsKey(file)&&clean++<4)wanted.put(file,drafts.get(file));
            wanted.put(active,drafts.get(active));
            for(File previous:new ArrayList<>(documents.keySet()))if(!wanted.containsKey(previous)) {
                rpc.notifyServer("textDocument/didClose",new JSONObject().put("textDocument",new JSONObject().put("uri",IdeClangdNavigation.uri(previous))));documents.remove(previous);
            }
            int changes=0;boolean headersChanged=false;
            for(Map.Entry<File,String> entry:wanted.entrySet()) {
                File file=entry.getKey();String text=entry.getValue();Document previous=documents.get(file);
                JSONObject identity=new JSONObject().put("uri",IdeClangdNavigation.uri(file));
                if(previous==null) {
                    rpc.notifyServer("textDocument/didOpen",new JSONObject().put("textDocument",identity.put("languageId",IdeSymbolOutline.nativeLanguage(file)).put("version",1).put("text",text)));
                    documents.put(file,new Document(text));
                    if(!file.equals(active))headersChanged=true;
                } else if(!previous.text.equals(text)||file.equals(active)&&headersChanged) {
                    rpc.notifyServer("textDocument/didChange",new JSONObject().put("textDocument",identity.put("version",++previous.version))
                        .put("contentChanges",new JSONArray().put(change(previous.text,text))));
                    previous.text=text;changes++;if(!file.equals(active))headersChanged=true;
                }
            }
            return changes;
        }
        Exception explain(Exception failure) {
            if(errorLog.length()==0)return failure;
            try(RandomAccessFile log=new RandomAccessFile(errorLog,"r")) {
                byte[] tail=new byte[(int)Math.min(4096,log.length())];log.seek(log.length()-tail.length);log.readFully(tail);
                return new IOException("Clangd: "+new String(tail,StandardCharsets.UTF_8).trim(),failure);
            }catch(IOException ignored){return failure;}
        }
        void abort(){if(closing.compareAndSet(false,true)){child.destroy();CLEANUP.execute(this::reap);}}
        @Override public void close(){abort();boolean interrupted=Thread.interrupted();try{reaped.await(5,TimeUnit.SECONDS);}catch(InterruptedException failure){interrupted=true;}finally{if(interrupted)Thread.currentThread().interrupt();}}
        private void reap() {
            try {if(!child.waitFor(1,TimeUnit.SECONDS)){child.destroyForcibly();child.waitFor(2,TimeUnit.SECONDS);}}
            catch(InterruptedException interrupted){child.destroyForcibly();Thread.currentThread().interrupt();}
            finally {try{rpc.close();}catch(IOException ignored){}errorLog.delete();reaped.countDown();}
        }
    }
}
