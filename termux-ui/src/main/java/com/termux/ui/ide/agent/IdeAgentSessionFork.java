package com.termux.ui.ide.agent;

import android.content.Context;
import com.termux.ui.ide.IdeSupervisor;
import com.termux.ui.ide.IdeToolchain;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Runs only the installed engine's offline history operation; never prepares a model. */
@androidx.annotation.RequiresApi(26)
public final class IdeAgentSessionFork {
    private IdeAgentSessionFork(){}
    public static String create(Context context,IdeAgentClient source,IdeAgentChat.ForkPoint point,BooleanSupplier cancelled)throws Exception {
        if(!source.conversationId.equals(point.conversationId))throw new IOException("所选消息不属于当前会话");
        IdeAgentRuntime runtime=new IdeAgentRuntime(context);IdeToolchain tools=new IdeToolchain(context);
        File script=runtime.offlineForkScript();File node=new File(tools.prefix,"bin/node");
        if(!node.canExecute())throw new IOException("请先安装 Agent 的 Node 引擎");
        return source.store.fork(point,(directory,stage,id)->run(context,tools,runtime,script,source.project,directory,stage,id,point,cancelled),cancelled);
    }
    private static void run(Context context,IdeToolchain tools,IdeAgentRuntime runtime,File script,File project,File source,File stage,String id,IdeAgentChat.ForkPoint point,BooleanSupplier cancelled)throws Exception {
        File owned=new File(runtime.root,"fork-job-"+UUID.randomUUID());Process process=null;
        ByteArrayOutputStream output=new ByteArrayOutputStream();
        try{
            ProcessBuilder builder=new ProcessBuilder(IdeSupervisor.command(context,owned,Arrays.asList(new File(tools.prefix,"bin/node").getPath(),script.getPath())))
                .directory(runtime.root).redirectErrorStream(true);
            builder.environment().clear();builder.environment().putAll(tools.environment(context));
            builder.environment().put("PI_SKIP_VERSION_CHECK","1");
            process=builder.start();Process child=process;
            Thread reader=new Thread(()->{try(InputStream input=child.getInputStream()){byte[] bytes=new byte[4096];for(int n;(n=input.read(bytes))!=-1;)synchronized(output){int keep=Math.min(n,8192-output.size());if(keep>0)output.write(bytes,0,keep);}}catch(IOException ignored){}},"agent-fork-output");
            reader.setDaemon(true);reader.start();
            JSONObject config=new JSONObject().put("engine",runtime.engine.getPath()).put("project",project.getPath()).put("source",source.getPath()).put("stage",stage.getPath())
                .put("destinationId",id).put("journal",point.journal).put("length",point.length).put("entryId",point.entryId);
            try(OutputStream input=process.getOutputStream()){input.write(config.toString().getBytes(StandardCharsets.UTF_8));}
            long deadline=System.nanoTime()+TimeUnit.MINUTES.toNanos(2);
            while(!process.waitFor(100,TimeUnit.MILLISECONDS)){
                if(cancelled.getAsBoolean()||Thread.currentThread().isInterrupted())throw new InterruptedIOException("已取消创建会话");
                if(System.nanoTime()>deadline)throw new IOException("创建会话超时");
            }
            reader.join(2000);String response;synchronized(output){response=new String(output.toByteArray(),StandardCharsets.UTF_8).trim();}
            if(process.exitValue()!=0){String message="创建会话失败";try{message=new JSONObject(response).optString("error",message);}catch(Exception ignored){}throw new IOException(message);}
            if(!new JSONObject(response).optBoolean("ok"))throw new IOException("会话分支结果无效");
        }finally{
            IdeSupervisor.stop(owned);
            if(process!=null&&!process.waitFor(2,TimeUnit.SECONDS)){process.destroy();if(!process.waitFor(2,TimeUnit.SECONDS))process.destroyForcibly().waitFor();}
        }
    }
}
