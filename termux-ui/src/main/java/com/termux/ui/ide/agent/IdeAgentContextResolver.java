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
import java.util.function.LongSupplier;

/** Optional, private model metadata cache. Saved connection settings remain authoritative fallback. */
@androidx.annotation.RequiresApi(26)
public final class IdeAgentContextResolver {
    private static final Object LOCK=new Object();
    static final long MAX_AGE=24*60*60*1000L;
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
        int detected;
        try{detected=detection.fetch();}
        catch(InterruptedException stopped){throw stopped;}
        catch(Exception unavailable){detected=0;}
        String identity=identity(configured);long now=clock.getAsLong();
        if(valid(detected)){
            // A real smaller window must not be hidden by a larger cached/configured value.
            IdeAgentSettings settings=configured.withDetectedContextWindow(detected);
            synchronized(LOCK){try{
                JSONObject values=read();values.put(identity,new JSONObject().put("window",detected).put("updated",now));
                List<String> keys=new ArrayList<>();values.keys().forEachRemaining(keys::add);
                keys.sort(Comparator.comparingLong(key->values.optJSONObject(key)==null?0:values.optJSONObject(key).optLong("updated")));
                while(keys.size()>32)values.remove(keys.remove(0));
                write(values);
            }catch(Exception ignored){/* Cache failure cannot fail a valid metadata response. */}}
            return new Resolution(settings,"detected");
        }
        synchronized(LOCK){try{
            JSONObject cached=read().optJSONObject(identity);
            if(cached!=null){
                Object value=cached.opt("window");long updated=cached.optLong("updated",-1);
                if(value instanceof Number&&((Number)value).doubleValue()==((Number)value).intValue()&&valid(((Number)value).intValue())&&updated>=0&&now>=updated&&now-updated<MAX_AGE)
                    return new Resolution(configured.withDetectedContextWindow(((Number)value).intValue()),"cached");
            }
        }catch(IllegalArgumentException conflict){throw conflict;}
        catch(Exception ignored){/* Missing, corrupt or expired cache uses the connection setting. */}}
        return new Resolution(configured,"configured");
    }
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
        return saved.getInt("version")==1?saved.getJSONObject("entries"):new JSONObject();
    }
    private void write(JSONObject values)throws Exception {
        Files.createDirectories(file.getParentFile().toPath());
        File temporary=new File(file.getParentFile(),file.getName()+'.'+UUID.randomUUID()+".tmp");
        try{
            Files.write(temporary.toPath(),new JSONObject().put("version",1).put("entries",values).toString().getBytes(StandardCharsets.UTF_8));
            Files.move(temporary.toPath(),file.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{Files.deleteIfExists(temporary.toPath());}
    }
}
