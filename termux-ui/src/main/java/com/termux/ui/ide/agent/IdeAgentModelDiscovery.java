package com.termux.ui.ide.agent;

import android.content.Context;
import com.termux.ui.R;
import com.termux.ui.ide.IdeSupervisor;
import com.termux.ui.ide.IdeToolchain;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** GET only the configured service's OpenAI model list; no SDK engine or model request. */
@androidx.annotation.RequiresApi(26)
public final class IdeAgentModelDiscovery implements AutoCloseable {
    private final Context context;
    private final String url, key;
    private final int timeoutSeconds;
    private volatile boolean cancelled;
    private volatile File job;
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
        if(cancelled)throw new InterruptedException();
        IdeToolchain tools=new IdeToolchain(context);File curl=new File(tools.prefix,"bin/curl");
        if(!curl.canExecute())throw error(R.string.ide_agent_models_missing_curl);
        File owned=Files.createTempDirectory(context.getCacheDir().toPath(),"agent-models-").toFile();job=owned;
        Process child=null;Thread reader=null;
        ByteArrayOutputStream output=new ByteArrayOutputStream();AtomicReference<IOException> readError=new AtomicReference<>();
        try{
            if(cancelled)throw new InterruptedException();
            // -q must be first: user curlrc must not enable verbose credential logging or redirects.
            List<String> args=Arrays.asList(curl.getPath(),"-q","--config","-","--silent","--show-error","--request","GET",
                "--connect-timeout",Integer.toString(timeoutSeconds),"--max-time",Integer.toString(timeoutSeconds),"--max-filesize","1048576","--max-redirs","0","--proto","=http,https",
                "--header","Accept: application/json","--url",url+"/models","--write-out","\n%{http_code}");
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
            long deadline=timeoutSeconds>0?android.os.SystemClock.elapsedRealtime()+timeoutSeconds*1000L:0;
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
                if(status.matches("[1-5][0-9]{2}"))throw new IOException(context.getString(R.string.ide_agent_models_http_error,status));
                throw error(R.string.ide_agent_models_network_error);
            }
            List<String> models;
            try{models=parse(response.substring(0,boundary));}catch(Exception|StackOverflowError invalid){throw error(R.string.ide_agent_models_bad_response);}
            models.removeIf(id->id.equals(key)||(key.length()>=12&&id.contains(key)));return models;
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
    public static List<String> parse(String body)throws Exception {
        JSONArray values=new JSONObject(body).getJSONArray("data");Set<String> result=new LinkedHashSet<>();
        for(int i=0;i<values.length();i++){
            JSONObject entry=values.optJSONObject(i);Object value=entry==null?null:entry.opt("id");
            if(!(value instanceof String))continue;String id=((String)value).trim();
            if(IdeAgentSettings.validModelId(id))result.add(id);
            if(result.size()>IdeAgentSettings.MAX_MODELS)throw new IOException("Too many models");
        }
        return new ArrayList<>(result);
    }
}
