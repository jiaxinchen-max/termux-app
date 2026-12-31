package com.termux.ui.ide.agent;

import android.content.Context;
import com.termux.ui.ide.*;
import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BooleanSupplier;

/** Project-scoped adapter to the existing foreground job store, build service and debugger. */
@androidx.annotation.RequiresApi(26)
public final class IdeAgentIdeTools {
    public interface Ui { CompletableFuture<JSONObject> perform(String action,JSONObject args,BooleanSupplier cancelled); }
    private final Context context;private final File project;private final IdeJobStore jobs;
    private final Set<String> owned=Collections.newSetFromMap(new ConcurrentHashMap<String,Boolean>());
    private volatile Ui ui;private volatile boolean stopped;
    private final Set<String> pending=Collections.newSetFromMap(new ConcurrentHashMap<String,Boolean>()),runs=Collections.newSetFromMap(new ConcurrentHashMap<String,Boolean>());
    private final Map<String,Properties> known=new ConcurrentHashMap<>();
    public void runRequest(String request){runs.add(request);if(stopped)IdeBuildService.stopLinux(context,request);}

    public IdeAgentIdeTools(Context context,File project)throws IOException{this.context=context.getApplicationContext();this.project=project.getCanonicalFile();jobs=new IdeJobStore(context);}
    public void ui(Ui value){ui=value;}
    public void releaseAfterJob(String id,Object owner,String token)throws IOException {
        if(!owned.contains(id)){IdeAgentResources.releaseAll(owner);throw new IOException("任务不属于当前会话");}
        Thread monitor=new Thread(()->{
            try{
                while(true){Properties current=jobs.read();if(!id.equals(current.getProperty("id"))||!IdeJobStore.active(current))break;Thread.sleep(100);}
            }catch(Exception unavailable){/* Always release a lease whose task can no longer be observed. */}
            finally{IdeAgentResources.release(owner,token);}
        },"agent-build-lease");monitor.setDaemon(true);monitor.start();
    }
    public static boolean readOnly(String tool,JSONObject args){return Arrays.asList("ide_status","ide_logs","ide_wait","ide_screenshot").contains(tool)||"ide_debug".equals(tool)&&"status".equals(args.optString("action","status"));}
    private CompletableFuture<JSONObject> present(String action,JSONObject args)throws IOException{
        Ui target=ui;if(target==null)throw new IOException("需要打开当前工程的 IDE 界面执行此操作");return target.perform(action,args,()->stopped);
    }
    private void workspace()throws Exception{
        IdeWorkspace ws=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));
        if(!project.equals(ws.project(project.getName()).getCanonicalFile()))throw new IOException("IDE 操作必须属于当前已打开的工程");
        IdeLinuxProject.validateRoot(project);
    }
    private Properties task(String id)throws Exception{
        Properties current=jobs.read();
        if(id!=null&&!id.isEmpty()){
            if(!id.matches("[0-9a-f-]{36}"))throw new IOException("任务 ID 无效");
            if(!id.equals(current.getProperty("id"))){
                Properties saved=known.get(id);if(saved==null)throw new IOException("没有可确认归属的任务");current=new Properties();current.putAll(saved);
                if(IdeJobStore.active(current)){current.setProperty("state","superseded");current.setProperty("message","状态已被其他任务替换，不能推断成功；请读取原任务日志");}
            }
        }
        if(!project.getName().equals(current.getProperty("project")))return new Properties();if(current.containsKey("id"))known.put(current.getProperty("id"),(Properties)current.clone());return current;
    }
    private JSONObject job(Properties p)throws Exception{
        JSONObject out=new JSONObject();for(String field:Arrays.asList("id","project","state","operation","message","exit","gradleTask","linuxPhase","linuxTarget","linuxRequest","linuxProgramStarted"))if(p.containsKey(field))out.put(field,p.getProperty(field));
        JSONArray apks=new JSONArray();int count=Math.min(100,Integer.parseInt(p.getProperty("apk.count","0")));for(int i=0;i<count;i++)apks.put(p.getProperty("apk."+i));
        return out.put("active",IdeJobStore.active(p)).put("apks",apks);
    }
    public JSONObject execute(String tool,JSONObject args,BooleanSupplier cancelled)throws Exception{
        if(cancelled.getAsBoolean())throw new InterruptedException("Agent 已停止");
        if(!project.equals(new IdeWorkspace(new File(context.getFilesDir(),"home/projects")).project(project.getName()).getCanonicalFile()))throw new IOException("IDE 工具仅作用于当前工作区工程");
        switch(tool){
            case "ide_status":{
                Properties current=jobs.read();JSONObject out=new JSONObject().put("project",project.getName())
                    .put("linux",IdeLinuxProject.isLinux(project)).put("windows",IdeLinuxProject.isWindows(project))
                    .put("busy",IdeJobStore.active(current)).put("job",job(task(null))).put("debug",debug());
                if(IdeLinuxProject.isNative(project))try{IdeLinuxProject nativeProject=new IdeLinuxProject(project);out.put("profile",nativeProject.profile.type);JSONArray targets=new JSONArray();for(IdeLinuxProject.Target target:nativeProject.targets())targets.put(target.name);out.put("targets",targets);}catch(Exception missing){out.put("targets_message","先构建以生成目标模型");}
                else try{
                    JSONObject model=new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity());IdeGradleTargets targets=new IdeGradleTargets(model);JSONArray tasks=new JSONArray(),apps=new JSONArray();
                    for(IdeGradleTargets.Task t:targets.tasks)if(tasks.length()<300)tasks.put(t.path);
                    for(IdeLaunchTargets.Target t:new IdeLaunchTargets(model).applications)apps.put(new JSONObject().put("module",t.module).put("application_id",t.applicationId).put("variant",t.variant));
                    out.put("gradle_tasks",tasks).put("applications",apps);
                }catch(Exception missing){out.put("model_message","先执行 ide_build action=sync 获取当前工程模型");}
                return out;
            }
            case "ide_logs":{
                if("runtime".equals(args.optString("source"))&&!IdeLinuxProject.isNative(project)){
                    IdeRunLogs.Snapshot logs=IdeRunLogs.snapshot(args.optString("filter",""),2);
                    JSONObject model=new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity());boolean belongs=false;
                    for(IdeLaunchTargets.Target application:new IdeLaunchTargets(model).applications)if(application.applicationId.equals(logs.applicationId))belongs=true;
                    if(!belongs)throw new IOException("当前工程没有匹配的运行日志会话，请先通过 ide_run 启动应用");
                    int max=Math.max(1000,Math.min(16000,args.optInt("max_chars",12000)));String text=logs.text;boolean truncated=text.length()>max;
                    return new JSONObject().put("application_id",logs.applicationId).put("session_id",logs.sessionId).put("active",logs.active).put("connections",logs.connections)
                        .put("text",truncated?text.substring(text.length()-max):text).put("truncated",truncated).put("message",logs.connections==0&&text.isEmpty()?"未收到日志；应用需要 IDE 日志桥接，不能据此判断没有错误":"");
                }
                Properties p=task(args.optString("job_id",null));String log=p.isEmpty()?"":jobs.log(p);
                if(p.containsKey("id")){String console=IdeLinuxConsole.read(jobs.directory(p.getProperty("id")));if(!console.isEmpty())log+="\n[console]\n"+console;}
                if(IdeJobStore.active(p)&&p.containsKey("linuxRequest")&&ui!=null)try{String live=present("console",new JSONObject().put("request",p.getProperty("linuxRequest"))).get(3,TimeUnit.SECONDS).optString("text");if(!live.isEmpty())log+="\n[console]\n"+live;}catch(Exception unavailable){}
                String filter=args.optString("filter","");
                if(!filter.isEmpty()){StringBuilder selected=new StringBuilder();for(String line:log.split("\n"))if(line.toLowerCase(Locale.ROOT).contains(filter.toLowerCase(Locale.ROOT)))selected.append(line).append('\n');log=selected.toString();}
                int max=Math.max(1000,Math.min(16000,args.optInt("max_chars",12000)));boolean truncated=log.length()>max;
                return new JSONObject().put("job",job(p)).put("text",truncated?log.substring(log.length()-max):log).put("truncated",truncated);
            }
            case "ide_wait":{
                String id=args.getString("job_id");Properties p=task(id);if(p.isEmpty())throw new IOException("没有该工程的任务");
                long until=android.os.SystemClock.elapsedRealtime()+Math.max(0,Math.min(60,args.optInt("timeout_seconds",30)))*1000L;
                while(IdeJobStore.active(p)&&android.os.SystemClock.elapsedRealtime()<until){if(cancelled.getAsBoolean())throw new InterruptedException();Thread.sleep(150);p=task(id);}
                return job(p);
            }
            case "ide_build":return build(args,cancelled);
            case "ide_screenshot":case "ide_input":{
                workspace();Properties p=task(null);
                if(!IdeLinuxProject.isNative(project)||!IdeJobStore.active(p)||!p.containsKey("linuxRequest")||!Arrays.asList("running","debugging").contains(p.getProperty("linuxPhase")))
                    return new IdeGuiToolError("no_active_gui_task","当前工程没有活动的内置图形运行任务","先 ide_status / ide_logs 检查任务和退出状态；不支持操作其他应用或系统屏幕").rejected().put("job",job(p));
                int edge=args.optInt("max_edge",0);if(args.has("max_edge")&&(edge<256||edge>1600))
                    return new IdeGuiToolError("invalid_capture_size","截图边长范围为 256–1600","修正 max_edge").rejected();
                JSONObject request=new JSONObject().put("request",p.getProperty("linuxRequest"));
                if("ide_input".equals(tool))request.put("input",args);else request.put("max_edge",edge);
                Ui target=ui;if(target==null)return new IdeGuiToolError("ui_unavailable","需要打开当前工程的 IDE 界面","打开工程后重新截图").rejected();
                java.util.concurrent.atomic.AtomicBoolean finished=new java.util.concurrent.atomic.AtomicBoolean();
                try {
                    JSONObject image=target.perform("ide_input".equals(tool)?"input":"screenshot",request,()->finished.get()||stopped||cancelled.getAsBoolean()).get(25,TimeUnit.SECONDS);
                    if("ide_screenshot".equals(tool)) {
                        if(cancelled.getAsBoolean())throw new InterruptedException("Agent 已停止");
                        Properties after=task(p.getProperty("id"));if(!IdeJobStore.active(after))return new IdeGuiToolError("run_ended","运行任务已结束，丢弃截图","读取 ide_logs 检查退出原因").rejected().put("job",job(after));
                    }
                    return image.put("job_id",p.getProperty("id"));
                } catch(Exception error) {
                    Throwable cause=IdeGuiToolError.cause(error);
                    if(cause instanceof IdeGuiToolError)return ((IdeGuiToolError)cause).rejected().put("job_id",p.getProperty("id"));
                    if("ide_input".equals(tool))return IdeGuiToolError.uncertain(cause).put("job_id",p.getProperty("id"));
                    return new IdeGuiToolError("capture_failed",String.valueOf(cause.getMessage()),"先检查 ide_status，再重新截图").rejected();
                } finally { finished.set(true); }
            }
            case "ide_run":{
                workspace();String action=args.optString("action","start");
                if("stop".equals(action)){Properties p=task(args.optString("job_id",null));if(p.isEmpty()||!IdeJobStore.active(p))throw new IOException("当前工程没有活动 IDE 任务；系统应用不能通过此入口强制结束");if(!owned.contains(p.getProperty("id"))&&!runs.contains(p.getProperty("linuxRequest","")))throw new IOException("不能停止其他会话或用户启动的任务");IdeBuildService.cancelAgentJob(context,project.getName(),p.getProperty("id"));return job(p).put("stop_requested",true);}
                if("install".equals(action)){
                    File apk=checked(args.getString("path"));if(!apk.isFile()||!apk.getName().endsWith(".apk"))throw new IOException("不是当前工程的 APK");
                    return present("install",new JSONObject().put("path",apk.getPath())).get(15,TimeUnit.SECONDS);
                }
                if(!"start".equals(action))throw new IOException("未知运行操作");
                if(IdeLinuxProject.isWindows(project))throw new IOException("请先构建 Windows 可执行文件，再通过 Wine 文件浏览器打开。");
                if(!IdeLinuxProject.isLinux(project))return present("launch",args).get(15,TimeUnit.SECONDS);
                if(IdeJobStore.active(jobs.read()))throw new IOException("已有 IDE 任务运行，请先查询状态");
                if(IdePractice.isAlgorithm(project)&&args.has("path"))IdePractice.selectSource(project,checked(args.getString("path")));
                String request=present("run",args).get(15,TimeUnit.SECONDS).getString("request");return acknowledge(request,true,cancelled);
            }
            case "ide_debug":return control(args,cancelled);
            default:throw new IOException("未知 IDE 工具");
        }
    }
    private JSONObject build(JSONObject args,BooleanSupplier cancelled)throws Exception{
        workspace();if(IdeJobStore.active(jobs.read()))throw new IOException("已有 IDE 任务运行，请使用 ide_wait 或明确停止");
        String action=args.optString("action","build"),request=UUID.randomUUID().toString();
        pending.add(request);if(stopped)IdeBuildService.cancelAgentRequest(context,request);String target=args.optString("target",null);if(target!=null&&(target.length()>200||!target.matches("[A-Za-z0-9_.:+-]+")))throw new IOException("目标名无效");
        if(IdeLinuxProject.isNative(project)){
            if(!Arrays.asList("build","clean","configure","prepare","check").contains(action))throw new IOException("此项目支持 build/clean/configure/prepare/check");
            IdeBuildService.startAgent(context,"linux",project.getName(),null,"prepare".equals(action)?"prepare-native":"check".equals(action)?"check-native":action,target,0,request);
        }else if("sync".equals(action))IdeBuildService.startAgent(context,"sync",project.getName(),null,null,null,0,request);
        else{
            JSONObject model=new IdeProjectModelStore(context.getFilesDir()).readForLanguage(project,new IdeToolchain(context).identity());IdeGradleTargets targets=new IdeGradleTargets(model);
            String gradle=args.optString("task",null);
            if(gradle!=null){targets.requireTask(gradle,false);IdeBuildService.startAgent(context,"gradle",project.getName(),gradle,null,null,targets.syncedAt,request);}
            else{
                String selected=action.toUpperCase(Locale.ROOT);new IdeGradleBuildPlan(model).require(selected,target,targets.syncedAt);
                IdeBuildService.startAgent(context,"build-action",project.getName(),null,selected,target,targets.syncedAt,request);
            }
        }
        Ui targetUi=ui;if(targetUi!=null)targetUi.perform("logs",new JSONObject(),cancelled);
        return acknowledge(request,false,cancelled);
    }
    private JSONObject acknowledge(String request,boolean linux,BooleanSupplier cancelled)throws Exception{
        long until=android.os.SystemClock.elapsedRealtime()+12000;
        do{
            Properties p=jobs.read();if(project.getName().equals(p.getProperty("project"))&&request.equals(p.getProperty(linux?"linuxRequest":"agentRequest"))){owned.add(p.getProperty("id"));known.put(p.getProperty("id"),(Properties)p.clone());if(cancelled.getAsBoolean())IdeBuildService.cancelAgentJob(context,project.getName(),p.getProperty("id"));return job(p);}
            Thread.sleep(100);
        }while(android.os.SystemClock.elapsedRealtime()<until);
        throw new IOException("IDE 未确认任务启动；请查询 ide_status，不能假定构建或运行成功");
    }
    private static JSONArray rows(List<String> values,String... fields)throws Exception{
        JSONArray result=new JSONArray();for(int i=0;i+fields.length<=values.size();i+=fields.length){JSONObject row=new JSONObject();for(int j=0;j<fields.length;j++)row.put(fields[j],values.get(i+j));result.put(row);}return result;
    }
    private JSONArray breakpoints()throws Exception{
        JSONArray result=new JSONArray();for(IdeBreakpointStore.Point point:new IdeBreakpointStore(context,project).read())result.put(new JSONObject().put("path",point.path).put("line",point.line).put("enabled",point.enabled));return result;
    }
    private JSONObject debug()throws Exception{
        IdeDebugSession session=IdeDebugSession.current();if(session==null||!session.belongsTo(project))return new JSONObject().put("active",false).put("breakpoints",breakpoints());
        IdeDebugSession.Snapshot s=session.snapshot();return new JSONObject().put("active",s.active).put("ready",s.ready).put("phase",s.phase).put("paused",s.paused).put("pause_id",s.pause)
            .put("thread",s.thread).put("frame",s.frame).put("source",s.source).put("line",s.line).put("message",s.message)
            .put("threads",rows(s.threads,"id","name","state")).put("frames",rows(s.frames,"id","name","source","line")).put("variables",rows(s.variables,"name","value","type","handle")).put("breakpoints",breakpoints());
    }
    private JSONObject control(JSONObject args,BooleanSupplier cancelled)throws Exception{
        workspace();String action=args.optString("action","status");if("status".equals(action))return debug().put("job",job(task(null)));
        if("start".equals(action)){
            if(!IdeLinuxProject.isNative(project))throw new IOException("当前 IDE 调试后端支持 Linux Java/C/C++ 和 Windows C++ 项目");
            if(IdeJobStore.active(jobs.read()))throw new IOException("已有 IDE 任务运行");
            String request=present("debug",args).get(15,TimeUnit.SECONDS).getString("request");return acknowledge(request,true,cancelled);
        }
        Properties active=task(null);
        if(IdeJobStore.active(active)&&!owned.contains(active.getProperty("id"))&&!runs.contains(active.getProperty("linuxRequest","")))throw new IOException("不能控制其他会话或用户启动的调试任务");
        if("breakpoint".equals(action)){
            File source=checked(args.getString("path"));int line=args.getInt("line");if(line<1||line>1000000)throw new IOException("断点行号无效");IdeBreakpointStore store=new IdeBreakpointStore(context,project);boolean enabled=args.optBoolean("enabled",true),found=false;
            for(IdeBreakpointStore.Point p:store.read())if(p.path.equals(store.relative(source))&&p.line==line){found=true;if(!enabled)store.remove(p);else store.enabled(p,true);break;}
            if(!found&&enabled){if(source.length()>2*1024*1024)throw new IOException("源码过大");store.toggle(source,line,new String(Files.readAllBytes(source.toPath()),StandardCharsets.UTF_8));}
            IdeDebugSession current=IdeDebugSession.current();if(current!=null&&current.belongsTo(project))current.refreshBreakpoints();return debug().put("breakpoint_updated",true);
        }
        IdeDebugSession session=IdeDebugSession.current();if(session==null||!session.belongsTo(project)||!session.isActive())throw new IOException("当前工程没有活动调试会话");
        IdeDebugSession.Snapshot before=session.snapshot();if(args.has("pause_id")&&args.getLong("pause_id")!=before.pause)throw new IOException("调试暂停位置已变化，请重新读取状态");
        if("children".equals(action)){
            if(!before.paused)throw new IOException("调试尚未暂停");CompletableFuture<List<String>> result=new CompletableFuture<>();session.children(args.getString("handle"),Math.max(0,Math.min(100000,args.optInt("offset",0))),result::complete);
            return new JSONObject().put("pause_id",before.pause).put("variables",rows(result.get(4,TimeUnit.SECONDS),"name","value","type","handle"));
        }
        if("stop".equals(action))session.requestStop();
        else if("frame".equals(action)){if(!before.paused)throw new IOException("调试尚未暂停");session.frame(args.getString("frame"));}
        else if("thread".equals(action)){if(!before.paused)throw new IOException("调试尚未暂停");session.thread(args.getString("thread"));}
        else{
            if(!Arrays.asList("pause","continue","step-over","step-into","step-out").contains(action))throw new IOException("未知调试操作");
            if(!before.ready||!"pause".equals(action)&&!before.paused)throw new IOException("调试器未就绪或未暂停");
            if("pause".equals(action)&&!before.canPause)throw new IOException("当前调试后端不支持运行中暂停");
            session.control(action);
        }
        long until=android.os.SystemClock.elapsedRealtime()+1500;while(session.snapshot().revision==before.revision&&android.os.SystemClock.elapsedRealtime()<until&&!cancelled.getAsBoolean())Thread.sleep(50);
        return debug().put("command_submitted",true);
    }
    private File checked(String value)throws IOException{
        File file=new File(value);if(!file.isAbsolute())file=new File(project,value);file=file.getCanonicalFile();
        if(!file.getPath().startsWith(project.getPath()+File.separator))throw new IOException("路径必须属于当前工程");
        for(String part:project.toPath().relativize(file.toPath()).toString().split("/"))if(part.equals(".git")||part.equals(".ssh")||part.startsWith(".env")||part.matches(".*\\.(key|pem|jks|keystore)"))throw new IOException("不能访问凭据或 Git 内部文件");
        return file;
    }
    public void close(boolean cancel){
        if(cancel)stopped=true;
        if(cancel){for(String request:pending)IdeBuildService.cancelAgentRequest(context,request);for(String request:runs)IdeBuildService.stopLinux(context,request);}
        if(cancel)try{Properties p=jobs.read();if(project.getName().equals(p.getProperty("project"))&&(owned.contains(p.getProperty("id",""))||pending.contains(p.getProperty("agentRequest",""))||runs.contains(p.getProperty("linuxRequest","")))&&IdeJobStore.active(p))IdeBuildService.cancelAgentJob(context,project.getName(),p.getProperty("id"));}catch(Exception ignored){}
        ui=null;
    }
}
