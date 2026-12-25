package com.termux.ui.ide.agent;

import org.json.JSONObject;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.LongSupplier;

/** Optional, private model metadata cache. Saved connection settings remain authoritative fallback. */
@androidx.annotation.RequiresApi(26)
public final class IdeAgentContextResolver {
    private static final Object LOCK=new Object();
    static final long FAILURE_COOLDOWN=30000;
    private static final LinkedHashMap<String,State> STATES=new LinkedHashMap<>(16,.75f,true);
    private static final class State {
        final ReentrantLock gate=new ReentrantLock();
        int users,generation,window;
        long failed=-1;
        boolean invalid;
    }
    private final File file;
    private final LongSupplier clock;
    interface Detection { int fetch() throws Exception; }
    public static final class Resolution {
        public final IdeAgentSettings settings;
        public final String source;
        Resolution(IdeAgentSettings settings,String source){this.settings=settings;this.source=source;}
        JSONObject wire()throws Exception{return settings.wire().put("contextWindowSource",source);}
    }
    public IdeAgentContextResolver(File directory){this(directory,System::currentTimeMillis);}
    IdeAgentContextResolver(File directory,LongSupplier clock){this.file=new File(directory,"model-context-cache.json");this.clock=clock;}
    Resolution resolve(IdeAgentSettings configured,Detection detection)throws Exception {
        String identity=identity(configured),key=file.getAbsolutePath()+'\0'+identity;
        State state=acquire(key);
        try{
            state.gate.lockInterruptibly();
            try{
                if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                int generation;
                synchronized(LOCK){
                    generation=state.generation;
                    if(!state.invalid){
                        int window=state.window;
                        if(!valid(window))try{
                            JSONObject entry=read().optJSONObject(identity);Object value=entry==null?null:entry.opt("window");
                            if(value instanceof Number&&((Number)value).doubleValue()==((Number)value).intValue())window=((Number)value).intValue();
                        }catch(Exception ignored){/* Invalid metadata is queried again, never migrated. */}
                        if(valid(window)){state.window=window;return new Resolution(configured.withDetectedContextWindow(window),"cached");}
                    }
                    long elapsed=clock.getAsLong()-state.failed;
                    if(state.failed>=0&&elapsed>=0&&elapsed<FAILURE_COOLDOWN)return new Resolution(configured,"configured");
                }
                int detected;
                try{detected=detection.fetch();}
                catch(InterruptedException stopped){throw stopped;}
                catch(java.util.concurrent.CancellationException stopped){throw stopped;}
                catch(Exception unavailable){detected=0;}
                if(Thread.currentThread().isInterrupted())throw new InterruptedException();
                synchronized(LOCK){
                    // A refresh racing an in-flight query must not resurrect its result.
                    if(generation!=state.generation)return new Resolution(configured,"configured");
                    if(!valid(detected)){state.failed=clock.getAsLong();return new Resolution(configured,"configured");}
                    state.window=detected;state.invalid=false;state.failed=-1;
                    try{
                        JSONObject loaded;
                        try{loaded=read();}catch(Exception invalid){loaded=new JSONObject();}
                        final JSONObject values=loaded;
                        values.put(identity,new JSONObject().put("window",detected).put("updated",clock.getAsLong()));
                        List<String> keys=new ArrayList<>();values.keys().forEachRemaining(keys::add);
                        keys.sort(Comparator.comparingLong(k->values.optJSONObject(k)==null?0:values.optJSONObject(k).optLong("updated")));
                        while(keys.size()>32)values.remove(keys.remove(0));
                        write(values);
                    }catch(Exception ignored){/* A valid response remains usable if persistence is unavailable. */}
                }
                return new Resolution(configured.withDetectedContextWindow(detected),"detected");
            }finally{state.gate.unlock();}
        }finally{release(state);}
    }
    /** Explicit refresh and real provider overflow invalidate only this model identity. */
    public void invalidate(IdeAgentSettings configured)throws Exception {
        String identity=identity(configured),key=file.getAbsolutePath()+'\0'+identity;State state=acquire(key);
        try{synchronized(LOCK){
            state.generation++;state.window=0;state.failed=-1;state.invalid=true;
            try{JSONObject values=read();values.remove(identity);write(values);state.invalid=false;}catch(Exception ignored){/* The in-memory tombstone still prevents reuse. */}
        }}finally{release(state);}
    }
    private static State acquire(String key){synchronized(LOCK){
        State value=STATES.get(key);if(value==null){value=new State();STATES.put(key,value);}value.users++;return value;
    }}
    private static void release(State value){synchronized(LOCK){
        value.users--;java.util.Iterator<Map.Entry<String,State>> it=STATES.entrySet().iterator();
        while(STATES.size()>64&&it.hasNext()){State candidate=it.next().getValue();if(candidate.users==0&&!candidate.invalid)it.remove();}
    }}
    private static boolean valid(int window){return window>=8192&&window<=2097152;}
    private static String identity(IdeAgentSettings settings)throws Exception {
        // Neither credentials, URLs, model names nor conversation text are stored in this file.
        String text=settings.connectionId+'\0'+settings.baseUrl+'\0'+settings.model+'\0'+settings.apiKey;
        StringBuilder hash=new StringBuilder();
        for(byte b:MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)))hash.append(String.format(Locale.ROOT,"%02x",b&255));
        return hash.toString();
    }
    private JSONObject read()throws Exception {
        if(!file.exists())return new JSONObject();
        if(Files.isSymbolicLink(file.toPath())||!file.isFile()||file.length()>16384)throw new java.io.IOException("Invalid metadata cache");
        JSONObject saved=new JSONObject(new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));
        if(saved.getInt("version")!=2)throw new java.io.IOException("Invalid metadata contract");
        return saved.getJSONObject("entries");
    }
    private void write(JSONObject values)throws Exception {
        Files.createDirectories(file.getParentFile().toPath());
        File temporary=new File(file.getParentFile(),file.getName()+'.'+UUID.randomUUID()+".tmp");
        try{
            Files.write(temporary.toPath(),new JSONObject().put("version",2).put("entries",values).toString().getBytes(StandardCharsets.UTF_8));
            Files.move(temporary.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{Files.deleteIfExists(temporary.toPath());}
    }
}
