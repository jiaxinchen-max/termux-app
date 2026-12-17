package com.termux.ui.ide.agent;

import android.content.Context;
import com.termux.ui.R;
import com.termux.ui.ide.IdeSupervisor;
import com.termux.ui.ide.IdeToolchain;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.net.URI;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Read-only model metadata from the configured service; never loads a model or calls inference. */
@androidx.annotation.RequiresApi(26)
public final class IdeAgentModelDiscovery implements AutoCloseable {
    private final Context context;
    private final String url, key;
    private final int timeoutSeconds;
    private volatile boolean cancelled;
    private volatile File job;
    private volatile long discoveryDeadline;
    public IdeAgentModelDiscovery(Context context,String url,String key) {this(context,url,key,0);}
    public IdeAgentModelDiscovery(Context context,String url,String key,int timeoutSeconds) {
        if(timeoutSeconds<0)throw new IllegalArgumentException("API 超时不能为负数");this.timeoutSeconds=timeoutSeconds;
        this.context=context.getApplicationContext();this.url=IdeAgentSettings.normalizeBaseUrl(url);this.key=key.trim();
        if(this.key.isEmpty()||key.length()>4096||key.indexOf('\n')>=0||key.indexOf('\r')>=0||key.indexOf('\0')>=0)
            throw new IllegalArgumentException(context.getString(R.string.ide_agent_models_key_required));
    }
    @Override public void close(){cancelled=true;File owned=job;if(owned!=null)IdeSupervisor.stop(owned);}
    private IOException error(int resource){return new IOException(context.getString(resource));}
    public List<String> fetch()throws Exception {
        Exception failure=null;
        for(String endpoint:modelUrls(url))try{
            String body=request(endpoint);List<String> models;
            try{models=parse(body);}catch(Exception|StackOverflowError invalid){throw error(R.string.ide_agent_models_bad_response);}
            models.removeIf(id->id.equals(key)||(key.length()>=12&&id.contains(key)));return models;
        }catch(InterruptedException stopped){throw stopped;}
        catch(Exception invalid){if(invalid instanceof HttpFailure&&((HttpFailure)invalid).authentication())throw invalid;failure=invalid;}
        throw failure==null?error(R.string.ide_agent_models_bad_response):failure;
    }
    /** Optional detection has a total network budget, separate from interactive API limits. */
    public int fetchContextWindow(String model)throws Exception {
        discoveryDeadline=android.os.SystemClock.elapsedRealtime()+Math.min(5000,timeoutSeconds>0?timeoutSeconds*1000L:5000);
        try{return detectContextWindow(url,model,this::request);}finally{discoveryDeadline=0;}
    }
    private String request(String endpoint)throws Exception {
        if(cancelled)throw new InterruptedException();
        long now=android.os.SystemClock.elapsedRealtime();
        long deadline=discoveryDeadline>0?discoveryDeadline:timeoutSeconds>0?now+timeoutSeconds*1000L:0;
        if(deadline>0&&now>=deadline)throw error(R.string.ide_agent_models_network_error);
        String timeout=deadline>0?Long.toString(Math.max(1,(deadline-now+999)/1000)):"0";
        IdeToolchain tools=new IdeToolchain(context);File curl=new File(tools.prefix,"bin/curl");
        if(!curl.canExecute())throw error(R.string.ide_agent_models_missing_curl);
        File owned=Files.createTempDirectory(context.getCacheDir().toPath(),"agent-models-").toFile();job=owned;
        Process child=null;Thread reader=null;
        ByteArrayOutputStream output=new ByteArrayOutputStream();AtomicReference<IOException> readError=new AtomicReference<>();
        try{
            if(cancelled)throw new InterruptedException();
            // -q must be first: user curlrc must not enable verbose credential logging or redirects.
            List<String> args=Arrays.asList(curl.getPath(),"-q","--config","-","--silent","--show-error","--request","GET",
                "--connect-timeout",timeout,"--max-time",timeout,"--max-filesize","1048576","--max-redirs","0","--proto","=http,https",
                "--header","Accept: application/json","--url",endpoint,"--write-out","\n%{http_code}");
            ProcessBuilder builder=new ProcessBuilder(IdeSupervisor.command(context,owned,args)).redirectErrorStream(true);
            builder.environment().clear();builder.environment().putAll(tools.environment(context));
            child=builder.start();Process target=child;
            reader=new Thread(()->{try(InputStream input=target.getInputStream()){
                byte[] buffer=new byte[4096];for(int n;(n=input.read(buffer))!=-1;){
                    if(output.size()+n>1048640)throw error(R.string.ide_agent_models_too_large);output.write(buffer,0,n);
                }
            }catch(IOException e){readError.set(e);IdeSupervisor.stop(owned);}},"ide-agent-models-output");reader.setDaemon(true);reader.start();
            // Credentials never appear in argv, environment, response files or logs.
            try(Writer input=new OutputStreamWriter(child.getOutputStream(),StandardCharsets.UTF_8)){
                input.write("header = \"Authorization: Bearer "+key.replace("\\","\\\\").replace("\"","\\\"")+"\"\n");
            }
            if(cancelled)IdeSupervisor.stop(owned);
            while(!child.waitFor(200,TimeUnit.MILLISECONDS)){
                if(cancelled)throw new InterruptedException();
                if(deadline>0&&android.os.SystemClock.elapsedRealtime()>=deadline)throw error(R.string.ide_agent_models_network_error);
            }
            reader.join(1500);
            if(cancelled)throw new InterruptedException();
            if(reader.isAlive())throw error(R.string.ide_agent_models_network_error);
            if(readError.get()!=null)throw readError.get();
            if(child.exitValue()!=0)throw error(R.string.ide_agent_models_network_error);
            String response=new String(output.toByteArray(),StandardCharsets.UTF_8);int boundary=response.lastIndexOf('\n');
            if(boundary<0)throw error(R.string.ide_agent_models_bad_response);
            String status=response.substring(boundary+1).trim();
            if(!status.matches("2[0-9]{2}")){
                if(status.matches("[1-5][0-9]{2}"))throw new HttpFailure(Integer.parseInt(status),context.getString(R.string.ide_agent_models_http_error,status));
                throw error(R.string.ide_agent_models_network_error);
            }
            return response.substring(0,boundary);
        }finally{
            IdeSupervisor.stop(owned);
            if(child!=null){if(!child.waitFor(6,TimeUnit.SECONDS)){child.destroy();if(!child.waitFor(2,TimeUnit.SECONDS))child.destroyForcibly().waitFor();}}
            if(reader!=null)reader.join(1500);
            if(child==null||!child.isAlive()){
                File[] files=owned.listFiles();if(files!=null)for(File file:files)if(file.isFile())Files.deleteIfExists(file.toPath());
                Files.deleteIfExists(owned.toPath());
            }
            job=null;
        }
    }
    interface ModelsRequest {String get(String endpoint)throws Exception;}
    static final class HttpFailure extends IOException {
        final int status;
        HttpFailure(int status,String message){super(message);this.status=status;}
        boolean authentication(){return status==401||status==403;}
    }
    static List<String> modelUrls(String baseUrl){
        String base=IdeAgentSettings.normalizeBaseUrl(baseUrl);
        Set<String> result=new LinkedHashSet<>();result.add(base+"/models");
        URI service=URI.create(base);String path=service.getRawPath();
        result.add(service.getScheme()+"://"+service.getRawAuthority()+(path==null?"":path).replaceFirst("/(?:api/)?v[01]$", "")+"/api/v1/models");
        return new ArrayList<>(result);
    }
    static int detectContextWindow(String baseUrl,String model,ModelsRequest request)throws Exception {
        for(String endpoint:modelUrls(baseUrl))try{
            int window=parseContextWindow(request.get(endpoint),model);if(window>0)return window;
        }catch(InterruptedException stopped){throw stopped;}
        catch(Exception|StackOverflowError invalid){if(invalid instanceof HttpFailure&&((HttpFailure)invalid).authentication())return 0;}
        return 0;
    }
    private static JSONArray entries(String body)throws Exception {
        JSONObject object=new JSONObject(body);JSONArray entries=object.optJSONArray("data");
        if(entries==null)entries=object.getJSONArray("models");return entries;
    }
    private static String modelId(JSONObject entry){
        if(entry==null||"embedding".equals(entry.optString("type")))return "";
        Object id=entry.opt("id");if(!(id instanceof String))id=entry.opt("key");
        return id instanceof String&&IdeAgentSettings.validModelId(((String)id).trim())?((String)id).trim():"";
    }
    private static int capacity(Object value){
        if(!(value instanceof Number))return 0;double number=((Number)value).doubleValue();
        return number>=8192&&number<=2097152&&number==Math.floor(number)?(int)number:0;
    }
    private static int declared(JSONObject entry,String... fields){
        for(String field:fields){int value=capacity(entry.opt(field));if(value>0)return value;}return 0;
    }
    public static List<String> parse(String body)throws Exception {
        JSONArray values=entries(body);Set<String> result=new LinkedHashSet<>();
        for(int i=0;i<values.length();i++){
            String id=modelId(values.optJSONObject(i));if(!id.isEmpty())result.add(id);
            if(result.size()>IdeAgentSettings.MAX_MODELS)throw new IOException("Too many models");
        }
        return new ArrayList<>(result);
    }
    public static int parseContextWindow(String body,String model)throws Exception {
        JSONArray values=entries(body);int detected=0;
        for(int i=0;i<values.length();i++){
            JSONObject entry=values.optJSONObject(i);String id=modelId(entry);if(id.isEmpty())continue;
            boolean matches=model.equals(id);JSONArray variants=entry.optJSONArray("variants");
            if(variants!=null)for(int v=0;v<variants.length();v++)if(model.equals(variants.opt(v)))matches=true;
            JSONArray instances=entry.optJSONArray("loaded_instances");int loaded=0;
            if(instances!=null)for(int n=0;n<instances.length();n++){
                JSONObject instance=instances.optJSONObject(n);if(instance==null)continue;
                JSONObject config=instance.optJSONObject("config");int size=config==null?0:capacity(config.opt("context_length"));
                if(model.equals(instance.opt("id"))){matches=true;if(size>0)return size;}
                if(size>0)loaded=loaded==0?size:Math.min(loaded,size);
            }
            if(!matches)continue;
            int size=declared(entry,"loaded_context_length");
            if(size==0)size=loaded;
            if(size==0)size=declared(entry,"context_length","context_window","max_context_length");
            if(size>0)detected=detected==0?size:Math.min(detected,size);
        }
        return detected;
    }
}
