package com.termux.ui.activity;

import android.app.Activity;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import com.termux.terminal.TerminalSession;
import com.termux.ui.agent.UiAgentTarget;
import com.termux.ui.api.LocalGames;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.desktop.api.DesktopTasks;
import com.termux.ui.desktop.activity.DesktopSessionActivity;
import com.termux.ui.desktop.data.FileDesktopDistroRepository;
import com.termux.ui.desktop.domain.DesktopDistro;
import com.termux.ui.desktop.domain.DesktopGlMode;
import com.termux.ui.desktop.domain.DesktopGuestGlMode;
import com.termux.ui.ide.agent.IdeAgentClient;
import com.termux.ui.ide.agent.IdeAgentSettings;
import com.termux.ui.ide.agent.IdeGuiToolError;
import android.util.AtomicFile;
import com.termux.ui.wine.api.LaunchTasks;
import com.termux.ui.wine.data.*;
import com.termux.ui.wine.domain.*;
import com.termux.x11.X11SessionView;
import org.json.*;
import java.io.*;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Native entity adapter; the existing Agent approval gate runs before any mutation here. */
final class UiAgentTools implements IdeAgentClient.HostTools {
    private final Context app;
    private final Handler main=new Handler(Looper.getMainLooper());
    private volatile WeakReference<Activity> bound=new WeakReference<>(null);
    private volatile String targetId="",boundInfo="{}";
    private final UiAgentScope scope;
    private final File options;
    private final UiAgentRuntimeRepair repair;
    private final UiAgentGui gui;
    private long bindingEpoch;

    void pause(Activity activity) {
        if (bound.get() == activity) invalidateGui();
    }

    private void invalidateGui() {
        bindingEpoch++;
        gui.invalidate();
    }
    void follow(Activity activity){try{if(scope.id.equals(UiAgentScope.of(UiAgent.scene(activity)).id)&&targetId.equals(UiAgent.scene(activity).optString("target_id")))bind(activity);}catch(Exception ignored){}}
    UiAgentTools(Context context,UiAgentScope scope,File storage){app=context.getApplicationContext();this.scope=scope;options=new File(storage,"options.json");repair=new UiAgentRuntimeRepair(app,scope);gui=new UiAgentGui(main,scope.kind.equals("desktop"));}
    void bind(Activity activity)throws Exception {
        JSONObject info=UiAgent.scene(activity);
        if(!scope.id.equals(UiAgentScope.of(info).id))throw new IOException("不能连接其他页面的上下文");
        String id=info.getString("target_id");
        if(bound.get()!=activity||!targetId.equals(id))invalidateGui();
        bound=new WeakReference<>(activity);
        targetId=id;
        boundInfo=info.toString();
    }
    boolean matches(Activity activity)throws Exception{return bound.get()==activity&&scope.id.equals(UiAgentScope.of(UiAgent.scene(activity)).id)&&targetId.equals(UiAgent.scene(activity).getString("target_id"));}
    @Override public List<String> tools(){return scope.tools;}
    @Override public String pageKind(){return scope.kind;}
    @Override public String guide(){return scope.guide();}
    @Override public IdeAgentSettings settings(IdeAgentSettings base)throws Exception{
        List<String> defaultTools=new ArrayList<>(scope.tools);
        defaultTools.remove("ui_input");
        IdeAgentSettings defaults=base.withChoices(base.models,defaultTools).withMode("manual");
        if(!options.isFile())return defaults;
        JSONObject saved=new JSONObject(new String(new AtomicFile(options).readFully(),StandardCharsets.UTF_8));if(!base.baseUrl.equals(saved.optString("provider"))||!base.connectionId.equals(saved.optString("connection",base.connectionId.equals("legacy")?"legacy":"")))return defaults;
        List<String> selected=new ArrayList<>();JSONArray enabled=saved.optJSONArray("tools");if(enabled!=null){for(int i=0;i<enabled.length();i++)if(scope.tools.contains(enabled.optString(i)))selected.add(enabled.getString(i));}else{selected.addAll(base.tools);selected.retainAll(defaultTools);}
        IdeAgentSettings value=base.withChoices(base.models,selected).withMode(saved.optString("mode",base.mode));String model=saved.optString("model",base.model);if(base.models.contains(model))value=value.withModel(model);
        return value.withReasoning(saved.optString("reasoningLevel",base.reasoningLevel),saved.optString("reasoningFormat",base.reasoningFormat));
    }
    @Override public boolean saveSettings(IdeAgentSettings value)throws Exception{
        List<String> enabled=new ArrayList<>(value.tools);enabled.retainAll(scope.tools);
        JSONObject saved=new JSONObject().put("provider",value.baseUrl).put("connection",value.connectionId).put("model",value.model).put("mode",value.mode).put("tools",new JSONArray(enabled)).put("reasoningLevel",value.reasoningLevel).put("reasoningFormat",value.reasoningFormat);
        Files.createDirectories(options.getParentFile().toPath());AtomicFile file=new AtomicFile(options);FileOutputStream output=null;try{output=file.startWrite();output.write(saved.toString().getBytes(StandardCharsets.UTF_8));file.finishWrite(output);}catch(Exception e){file.failWrite(output);throw e;}return true;
    }
    private interface Work<T>{T run(Activity activity,UiAgentTarget target)throws Exception;}
    private <T>T ui(Work<T> work,BooleanSupplier cancelled)throws Exception{
        CompletableFuture<T> result=new CompletableFuture<>();
        main.post(()->{try{
            if(result.isCancelled()||cancelled.getAsBoolean()||!UiAgent.enabled(app))throw new IOException("Agent 已停止或关闭");
            Activity visible=UiAgent.foreground();if(visible!=null)follow(visible);Activity activity=bound.get();if(activity==null||!UiAgent.isCurrent(activity)||!matches(activity))throw new IOException("绑定页面或实体已变化，请重新连接机器人");
            result.complete(work.run(activity,activity instanceof UiAgentTarget?(UiAgentTarget)activity:null));
        }catch(Exception error){result.completeExceptionally(error);}});
        try{return result.get(5,TimeUnit.SECONDS);}catch(TimeoutException timeout){result.cancel(false);throw new IOException("界面响应超时，操作未确认",timeout);}
    }
    private void target(JSONObject args)throws IOException{if(!targetId.equals(args.optString("target_id")))throw new IOException("target_id 与当前绑定实体不一致，请先读取 ui_context");}
    @Override public JSONObject execute(String tool,JSONObject args,BooleanSupplier cancelled)throws Exception{
        if(cancelled.getAsBoolean()||!UiAgent.enabled(app))throw new InterruptedException("Agent 已停止");
        if(!scope.tools.contains(tool))throw new IOException("此工具不属于当前页面");
        if("ui_context".equals(tool)){
            JSONObject out;
            try{out=ui((a,t)->UiAgent.scene(a),cancelled).put("bound_active",true);}catch(ExecutionException changed){if(!(changed.getCause() instanceof IOException)||!changed.getCause().getMessage().contains("绑定页面"))throw changed;out=new JSONObject(boundInfo).put("bound_active",false).put("binding_message","页面或实体已变化，只返回受管清单；控制、终端与目录操作需要用户重新连接");}
            GameStoragePaths paths=new GameStoragePaths(app.getFilesDir());JSONArray desktops=new JSONArray(),games=new JSONArray(),tasks=new JSONArray();
            DesktopTasks desktopTasks=new DesktopTasks(app);
            if(scope.kind.equals("desktop"))for(DesktopDistro d:new FileDesktopDistroRepository(paths.getDesktopDistrosDirectory(),new File(app.getFilesDir(),"home")).list())if(desktops.length()<80&&(scope.entity.isEmpty()||scope.entity.equals(d.getId())))desktops.put(new JSONObject().put("id",d.getId()).put("name",d.getName()).put("mode",d.getRunMode().getStorageValue()).put("state",desktopTasks.state(d).name()).put("resolution",d.getResolution()).put("refresh_rate",d.getRefreshRate()).put("desktop",d.getDe().name()).put("host_gl",d.getHostGlMode().getStorageValue()).put("guest_gl",d.getGuestGlMode().getStorageValue()));
            if(scope.kind.equals("wine"))for(Game g:new FileGameRepository(paths.getLibraryDirectory()).list())if(games.length()<100&&(scope.entity.isEmpty()||scope.entity.equals(g.getId()))){JSONObject row=new JSONObject().put("id",g.getId()).put("name",g.getName());RuntimeProfile profile=new FileRuntimeProfileRepository(paths.getProfilesDirectory()).find(g.getId()).orElse(null);if(profile!=null)row.put("wine",profile.getWinePackage()).put("backend",profile.getRuntimeBackendType().getStorageValue()).put("container_id",profile.getContainerId()).put("graphics",profile.getGraphicsDriver()).put("dx_wrapper",profile.getDxWrapper()).put("resolution",profile.getResolution());games.put(row);}
            if(scope.kind.equals("wine"))for(LaunchTask task:new FileLaunchTaskRepository(paths.getLaunchTasksDirectory()).list())if(tasks.length()<40&&(scope.entity.isEmpty()||scope.entity.equals(task.getGameId())))tasks.put(new JSONObject().put("id",task.getTaskId()).put("game_id",task.getGameId()).put("state",task.getState().name()).put("stage",task.getStage().name()).put("error",task.getErrorCode()));
            if(scope.kind.equals("desktop"))out.put("desktops",desktops);
            if(scope.kind.equals("wine"))out.put("wine_games",games).put("wine_tasks",tasks);
            if(scope.kind.equals("settings"))out.put("ui_theme",com.termux.ui.platform.UiThemePreference.load(app).getStorageValue()).put("agent_enabled",UiAgent.enabled(app));
            return out.put("agent_page",scope.kind);
        }
        if("ui_terminal".equals(tool)){
            target(args);return ui((a,t)->{
                TerminalSession session=t==null?null:t.agentTerminal();if(session==null||!session.isRunning())throw new IOException("没有活动的绑定终端");
                if("send".equals(args.optString("action","read"))){String command=args.getString("command");if(command.isEmpty()||command.length()>8000||command.indexOf('\0')>=0)throw new IOException("终端命令无效");session.write(command+"\r");return new JSONObject().put("command_submitted",true).put("target_id",targetId);}
                if(!"read".equals(args.optString("action","read")))throw new IOException("未知终端操作");
                com.termux.terminal.TerminalEmulator emulator=session.getEmulator();String text="";boolean truncated=false;
                if(emulator!=null){int lines=Math.max(1,20000/Math.max(1,emulator.mColumns)),start=Math.max(-emulator.getScreen().getActiveTranscriptRows(),emulator.mRows-lines);text=emulator.getSelectedText(0,start,emulator.mColumns-1,emulator.mRows-1);truncated=start>-emulator.getScreen().getActiveTranscriptRows()||text.length()>16000;}
                return new JSONObject().put("target_id",targetId).put("cwd",session.getCwd()).put("text",tail(text,16000)).put("truncated",truncated);
            },cancelled);
        }
        if("ui_files".equals(tool)){
            target(args);File root=ui((a,t)->t!=null&&t.agentDirectory()!=null?t.agentDirectory():new File(app.getFilesDir(),"home"),cancelled);return files(root,args,cancelled);
        }
        if("ui_logs".equals(tool)){
            ui((a,t)->true,cancelled);GameStoragePaths paths=new GameStoragePaths(app.getFilesDir());String kind=args.optString("kind"),id=args.optString("entity_id");
            File log;
            if(!kind.isEmpty()&&!(scope.kind.equals("wine")&&kind.equals("wine_task")||scope.kind.equals("desktop")&&kind.equals("desktop")))throw new IOException("不能读取其他页面的日志");
            if(!scope.entity.isEmpty()&&!id.isEmpty()){if(kind.equals("desktop")&&!scope.entity.equals(id))throw new IOException("日志不属于本页实体");if(kind.equals("wine_task")&&!new FileLaunchTaskRepository(paths.getLaunchTasksDirectory()).find(id).orElseThrow(()->new IOException("没有该任务")).getGameId().equals(scope.entity))throw new IOException("日志不属于本页实体");}
            if(!id.isEmpty()&&"desktop".equals(kind)){DesktopDistro d=new FileDesktopDistroRepository(paths.getDesktopDistrosDirectory(),new File(app.getFilesDir(),"home")).find(id).orElseThrow(()->new IOException("没有该桌面"));return new JSONObject().put("entity_id",id).put("text",new DesktopTasks(app).logTail(d,16000));}
            if(!id.isEmpty()&&"wine_task".equals(kind)){LaunchTask task=new FileLaunchTaskRepository(paths.getLaunchTasksDirectory()).find(id).orElseThrow(()->new IOException("没有该 Wine 任务"));log=task.getLogRef()==null?null:new File(task.getLogRef());}
            else if(!id.isEmpty())throw new IOException("日志实体类型无效");else log=ui((a,t)->t==null?null:t.agentLog(),cancelled);
            if(log==null||!log.isFile())return new JSONObject().put("text","").put("message","绑定实体没有日志文件，不代表没有错误");
            File canonical=log.getCanonicalFile();if(!within(paths.getLaunchLogsDirectory(),canonical)&&!within(paths.getDesktopLogsDirectory(),canonical))throw new IOException("日志文件不属于受管日志目录");
            byte[] bytes;try(RandomAccessFile file=new RandomAccessFile(canonical,"r")){file.seek(Math.max(0,file.length()-16000));bytes=new byte[(int)(file.length()-file.getFilePointer())];file.readFully(bytes);}return new JSONObject().put("text",new String(bytes,StandardCharsets.UTF_8)).put("truncated",canonical.length()>16000);
        }
        if("ui_screenshot".equals(tool)||"ui_input".equals(tool))return gui(tool,args,cancelled);
        if(!"ui_control".equals(tool))throw new IOException("未知 UI 工具");
        target(args);ui((a,t)->true,cancelled);String action=args.getString("action"),id=args.optString("entity_id");if(!scope.control(action))throw new IOException("不能调用其他页面的功能");GameStoragePaths paths=new GameStoragePaths(app.getFilesDir());
        if(scope.runtimeRepair(action))return repair.execute(args,()->{target(args);ui((a,t)->true,cancelled);});
        if("open_directory".equals(action))return ui((a,t)->{if(t==null||t.agentDirectory()==null)throw new IOException("当前页面不是文件浏览器");File file=checked(t.agentDirectory(),args.optString("path","."));if(!file.isDirectory()||!t.agentOpenDirectory(file))throw new IOException("无法打开此目录");bind(a);return new JSONObject().put("opened",true).put("path",file.getPath());},cancelled);
        if(action.startsWith("desktop_")){
            if(!scope.entity.isEmpty()&&!scope.entity.equals(id))throw new IOException("不是本页桌面");
            DesktopTasks tasks=new DesktopTasks(app);DesktopDistro desktop=new FileDesktopDistroRepository(paths.getDesktopDistrosDirectory(),new File(app.getFilesDir(),"home")).find(id).orElseThrow(()->new IOException("没有该桌面"));
            if("desktop_start".equals(action))return ui((a,t)->{a.startActivity(DesktopSessionActivity.createIntent(a,id));return new JSONObject().put("submitted",true).put("entity_id",id);},cancelled);
            if("desktop_stop".equals(action)){tasks.stop(desktop);return new JSONObject().put("stop_requested",true).put("entity_id",id);}
            if("desktop_configure".equals(action)){if(tasks.state(desktop).isActive())throw new IOException("请先停止桌面再修改配置");DesktopDistro after=desktop.withOutput(args.optString("resolution",desktop.getResolution()),args.optInt("refresh_rate",desktop.getRefreshRate())).withRenderers(DesktopGlMode.fromStorageValue(args.optString("host_gl",desktop.getHostGlMode().getStorageValue())),DesktopGuestGlMode.fromStorageValue(args.optString("guest_gl",desktop.getGuestGlMode().getStorageValue())));tasks.save(after);return new JSONObject().put("saved",true).put("resolution",after.getResolution()).put("refresh_rate",after.getRefreshRate());}
        }
        if("wine_stop".equals(action)){
            LaunchTask task=new FileLaunchTaskRepository(paths.getLaunchTasksDirectory()).find(id).orElseThrow(()->new IOException("没有该 Wine 任务"));if(!scope.entity.isEmpty()&&!scope.entity.equals(task.getGameId()))throw new IOException("不是本页 Wine 任务");if(task.getState().isTerminal())throw new IOException("任务已经结束");
            app.startService(LaunchTasks.command(app,LaunchTasks.ACTION_CANCEL,id));return new JSONObject().put("stop_requested",true).put("task_id",id);
        }
        if(action.startsWith("wine_")){
            if(!scope.entity.isEmpty()&&!scope.entity.equals(id))throw new IOException("不是本页游戏");
            new FileGameRepository(paths.getLibraryDirectory()).find(id).orElseThrow(()->new IOException("没有该游戏"));
            if("wine_start".equals(action))return ui((a,t)->{a.startActivity(LocalGames.createGameLaunchIntent(a,id));return new JSONObject().put("submitted",true).put("entity_id",id);},cancelled);
            if("wine_configure".equals(action)){if(new FileLaunchTaskRepository(paths.getLaunchTasksDirectory()).findActiveForGame(id).isPresent())throw new IOException("请先停止游戏再修改配置");FileRuntimeProfileRepository profiles=new FileRuntimeProfileRepository(paths.getProfilesDirectory());RuntimeProfile profile=profiles.find(id).orElseThrow(()->new IOException("游戏配置不存在"));RuntimeProfile after=profile.withResolution(args.getString("resolution"));profiles.save(after);return new JSONObject().put("saved",true).put("resolution",after.getResolution());}
        }
        throw new IOException("未知控制操作");
    }
    private JSONObject gui(String tool,JSONObject args,BooleanSupplier cancelled)throws Exception {
        AtomicBoolean finished=new AtomicBoolean();
        try {
            return ui((activity,target)->{
                String id=targetId;
                if(!id.equals(args.opt("target_id")))
                    throw new IdeGuiToolError("wrong_target","target_id 与当前绑定实体不一致","先调用 ui_context");
                X11SessionView display=target==null?null:target.agentDisplay();
                long epoch=bindingEpoch;
                return gui.execute(tool,args,id,display,()->finished.get()||cancelled.getAsBoolean()
                    ||bindingEpoch!=epoch||!UiAgent.isCurrent(activity)||!UiAgent.enabled(app)
                    ||target.agentDisplay()!=display);
            },cancelled).get(25,TimeUnit.SECONDS);
        } catch(InterruptedException interrupted) {
            throw interrupted;
        } catch(Exception failure) {
            Throwable cause=IdeGuiToolError.cause(failure);
            if(cause instanceof IdeGuiToolError)return ((IdeGuiToolError)cause).rejected();
            if("ui_input".equals(tool))
                return IdeGuiToolError.uncertain(cause).put("recovery","动作可能已发送。先用 ui_screenshot 和 ui_logs 核对，避免直接重放。");
            return new IdeGuiToolError("capture_failed",String.valueOf(cause.getMessage()),UiAgentGui.SCREENSHOT_RECOVERY).rejected();
        } finally {
            finished.set(true);
        }
    }

    private static String tail(String value,int max){return value.length()>max?value.substring(value.length()-max):value;}
    private static boolean within(File root,File file)throws IOException{String base=root.getCanonicalPath(),path=file.getCanonicalPath();return path.equals(base)||path.startsWith(base+File.separator);}
    private static boolean protectedName(String name){return Arrays.asList(".git",".ssh",".npmrc",".netrc",".pypirc").contains(name)||name.equals(".env")||name.startsWith(".env.")||name.toLowerCase(Locale.ROOT).matches(".*\\.(pem|key|jks|keystore)");}
    static File checked(File root,String input)throws IOException{
        File raw=new File(input);if(!raw.isAbsolute())raw=new File(root,input);File target=raw.getCanonicalFile();if(!within(root,target))throw new IOException("路径超出绑定目录");
        for(Path part:root.getCanonicalFile().toPath().relativize(target.toPath()))if(protectedName(part.toString()))throw new IOException("不能访问凭据或 Git 内部目录");return target;
    }
    static JSONObject files(File root,JSONObject args,BooleanSupplier cancelled)throws Exception{
        File start=checked(root,args.optString("path","."));if(!start.isDirectory())throw new IOException("不是目录");String name=args.optString("name","").toLowerCase(Locale.ROOT);boolean recursive=args.optBoolean("recursive",!name.isEmpty());
        JSONArray rows=new JSONArray();ArrayDeque<File> pending=new ArrayDeque<>();pending.add(start);int visited=0;long end=android.os.SystemClock.elapsedRealtime()+3000;boolean truncated=false;
        outer:while(!pending.isEmpty())try(DirectoryStream<Path> entries=Files.newDirectoryStream(pending.remove().toPath())){for(Path entry:entries){if(cancelled.getAsBoolean())throw new InterruptedException();if(++visited>6000||rows.length()>=200||android.os.SystemClock.elapsedRealtime()>end){truncated=true;break outer;}if(Files.isSymbolicLink(entry)||protectedName(entry.getFileName().toString()))continue;File file=entry.toFile();if(file.getName().toLowerCase(Locale.ROOT).contains(name))rows.put(new JSONObject().put("path",file.getCanonicalPath()).put("directory",file.isDirectory()).put("bytes",file.isFile()?file.length():0));if(recursive&&file.isDirectory())pending.add(file);}}
        return new JSONObject().put("root",start.getCanonicalPath()).put("entries",rows).put("truncated",truncated).put("visited",visited);
    }
}
