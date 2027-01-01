package com.termux.ui.ide.agent;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import com.termux.ui.ide.IdeSupervisor;
import com.termux.ui.ide.IdeToolchain;
import org.json.JSONObject;
import org.json.JSONArray;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/** Retainable project owner. No Activity reference; native supervisor reaps the complete child tree. */
@androidx.annotation.RequiresApi(26)
public final class IdeAgentClient implements AutoCloseable {
    private static final Set<IdeAgentClient> clients=Collections.newSetFromMap(new WeakHashMap<>());
    public static void connectionsChanged(Context context){
        List<IdeAgentClient> snapshot; synchronized(clients){snapshot=new ArrayList<>(clients);}
        for(IdeAgentClient client:snapshot)if(!client.running&&client.testSettings==null&&IdeAgentSettings.file(context).getBaseFile().equals(IdeAgentSettings.file(client.context).getBaseFile()))client.close();
    }
    /** The manual model-directory refresh also invalidates verified context metadata. */
    public static void refreshModelMetadata(Context context,IdeAgentSettings configured)throws Exception {
        List<IdeAgentContextResolver> resolvers=new ArrayList<>();
        resolvers.add(new IdeAgentContextResolver(new File(context.getNoBackupFilesDir(),"ide-agent")));
        synchronized(clients){for(IdeAgentClient client:clients)resolvers.add(client.contextResolver);}
        for(IdeAgentContextResolver resolver:resolvers)for(String model:configured.models)resolver.invalidate(configured.withModel(model));
    }
    public interface HostTools {
        String guide();
        default List<String> tools(){return null;}
        default IdeAgentSettings settings(IdeAgentSettings base)throws Exception{return base;}
        default boolean saveSettings(IdeAgentSettings value)throws Exception{return false;}
        default String pageKind(){return "";}
        JSONObject execute(String tool,JSONObject args,java.util.function.BooleanSupplier cancelled)throws Exception;
    }
    private final HostTools hostTools;
    public List<String> availableTools(){if(hostTools!=null&&hostTools.tools()!=null)return hostTools.tools();List<String> names=new ArrayList<>();for(String name:IdeAgentSettings.TOOL_NAMES)if(hostTools==null?!name.startsWith("ui_"):!name.startsWith("ide_"))names.add(name);return names;}
    private IdeAgentSettings effective(IdeAgentSettings settings){List<String> selected=new ArrayList<>(settings.tools);selected.retainAll(availableTools());return settings.withChoices(settings.models,selected);}
    public interface Listener { void changed(); void approval(JSONObject request); void finished(); }
    private final Context context;
    public final File project;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "ide-agent"));
    private final IdeAgentRuntime runtime;
    private final IdeAgentIdeTools ideTools;
    private final ExecutorService toolWorker=Executors.newSingleThreadExecutor(r->new Thread(r,"ide-agent-tools"));
    private final ExecutorService metadataWorker=Executors.newSingleThreadExecutor(r->new Thread(r,"ide-agent-metadata"));
    private final IdeAgentContextResolver contextResolver;
    private volatile IdeAgentSettings activeSettings;
    private volatile String contextWindowSource="configured";
    private boolean refreshingContext;
    private String lastWindowState="";
    private volatile IdeAgentModelDiscovery modelDiscovery;
    private final LinkedHashMap<String,JSONObject> approvals=new LinkedHashMap<>(),children=new LinkedHashMap<>();
    private final ArrayDeque<JSONObject> ideGrants=new ArrayDeque<>();
    private final File state;
    public final IdeAgentStore store;
    public final String conversationId;
    private final IdeAgentSettings testSettings;
    private volatile IdeAgentStore.Lease lease;
    private volatile JSONArray plan = new JSONArray();
    private String lastPrompt = "";
    private boolean interrupted,maintenanceOnly,maintenanceInterrupted;
    private volatile String contextInfo="下一次请求前将估算上下文用量";
    private final IdeAgentRequestMetrics requestMetrics=new IdeAgentRequestMetrics();
    private volatile long contextPreparationMillis=-1;
    public synchronized String contextInfo(){return contextInfo+(contextPreparationMillis<0?"":"\n窗口准备 "+contextPreparationMillis+" ms")+(requestMetrics.detail().isEmpty()?"":"\n"+requestMetrics.detail());}
    private volatile boolean incompleteResponse;
    private volatile boolean persistenceFailed;
    private final CountDownLatch stopped = new CountDownLatch(1);
    private final StringBuilder transcript = new StringBuilder();
    private final StringBuilder terminalReply = new StringBuilder();
    private int terminalReplyCheckpoint;
    private final List<IdeAgentToolOutput> toolOutputs=new ArrayList<>();
    private final IdeAgentChat.Buffer chat=new IdeAgentChat.Buffer();
    public volatile IdeAgentChat.Source chatHistory;
    private long chatEpoch;
    private volatile Listener listener;
    private volatile Process process;
    private volatile File job;
    private volatile boolean closed, ready;
    public volatile boolean running;
    public volatile String status = "就绪";
    public volatile String title;
    public volatile JSONObject approval;
    private String pending, secret = "";
    private final Map<String,JSONArray> attachmentImages=new HashMap<>();
    private final LinkedHashMap<String,String> steering = new LinkedHashMap<>();
    private final AtomicBoolean refreshPending = new AtomicBoolean();
    private String waitingPhase="";private long waitingSince;private boolean receivedContent=true;
    private String requestId="",requestTranscript="",retryReason="";private int requestAttempt=-1,retryNumber;
    private String reasoningPause="";private boolean correctingRequest;
    private boolean requestOpen;private long retryUntil;
    private final LinkedHashSet<String> retiredRequests=new LinkedHashSet<>();
    private final Set<String> generatingCode=new HashSet<>();
    private BufferedWriter input;
    private final Runnable waitingTick=this::refreshWaiting;
    private final Runnable deadline = () -> { append("系统", "本轮超时，已停止 Agent"); close(); };
    private final Runnable notifyChanged = () -> { refreshPending.set(false); Listener target=listener; if(target!=null)target.changed(); };

    public IdeAgentClient(Context context, File project) throws Exception {
        this(context,project,false,null,null);
    }
    public IdeAgentClient(Context context,File project,boolean fresh)throws Exception {
        this(context,project,fresh,null,null);
    }
    @androidx.annotation.VisibleForTesting
    public IdeAgentClient(Context context,File project,boolean fresh,IdeAgentSettings testSettings,File testStorage)throws Exception {
        this(context,project,fresh,testSettings,testStorage,null);
    }
    public IdeAgentClient(Context context,File project,boolean fresh,IdeAgentSettings testSettings,File testStorage,HostTools hostTools)throws Exception {
        this(context,project,fresh,testSettings,testStorage,hostTools,null);
    }
    public IdeAgentClient(Context context,File project,String conversationId)throws Exception {
        this(context,project,false,null,null,null,conversationId);
    }
    private IdeAgentClient(Context context,File project,boolean fresh,IdeAgentSettings testSettings,File testStorage,HostTools hostTools,String requestedConversation)throws Exception {
        this.context = context.getApplicationContext(); this.project = project.getCanonicalFile();this.hostTools=hostTools;
        this.testSettings=testSettings;
        IdeAgentSettings initial=testSettings==null?IdeAgentSettings.load(this.context):testSettings;
        if(hostTools==null&&!"plan".equals(initial.mode))IdeAgentEnvironment.ensureProjectInstructions(this.context,this.project);
        runtime = new IdeAgentRuntime(this.context);ideTools=new IdeAgentIdeTools(this.context,this.project);
        store=new IdeAgentStore(testStorage==null?new File(context.getNoBackupFilesDir(),"ide-agent"):testStorage,this.project);
        contextResolver=new IdeAgentContextResolver(store.root);
        IdeAgentStore.Conversation saved=requestedConversation==null?store.current(fresh):store.load(requestedConversation);conversationId=saved.id;
        state=store.directory(conversationId);transcript.append(saved.transcript);plan=saved.plan;
        title=saved.title;
        lastPrompt=saved.lastPrompt;interrupted="running".equals(saved.status)||"interrupted".equals(saved.status);
        chatHistory=new IdeAgentChat.Source(state,saved.transcript,interrupted?saved.lastPrompt:null,this.project);
        if(interrupted)status="上次任务已中断，发送消息继续";
        synchronized(clients){clients.add(this);}
    }
    public void listen(Listener value) {
        listener = value;
        if (value != null) { value.changed(); if (approval != null) value.approval(approval); }
    }
    public boolean closed() { return closed; }
    public synchronized boolean compacting(){return running&&maintenanceOnly;}
    public void ideUi(IdeAgentIdeTools.Ui value){ideTools.ui(value);}
    public void ideRunRequest(String request){ideTools.runRequest(request);}
    public synchronized JSONArray subagents(){return new JSONArray(new ArrayList<>(children.values()));}
    public IdeAgentSettings settings()throws Exception{if(running&&activeSettings!=null)return activeSettings;IdeAgentSettings base=testSettings==null?IdeAgentSettings.load(context):testSettings;return hostTools==null?base:hostTools.settings(base);}
    public void saveSettings(IdeAgentSettings value)throws Exception{if(hostTools==null||!hostTools.saveSettings(value))value.save(context);}
    public boolean configured() throws Exception {return settings().configured();}
    public JSONArray plan(){return plan;}
    public boolean awaitClosed(long milliseconds)throws InterruptedException{return stopped.await(milliseconds,TimeUnit.MILLISECONDS);}
    public synchronized String transcript() { return transcript.toString(); }
    public File transcriptDirectory(){return state;}
    public synchronized List<IdeAgentChat.Message> chatMessages(){return chat.snapshot(running);}
    public synchronized IdeAgentChat.Snapshot chatSnapshot(){return new IdeAgentChat.Snapshot(chatHistory,chat.snapshot(running));}
    public synchronized List<IdeAgentToolOutput> toolOutputs(){return new ArrayList<>(toolOutputs);}
    public String redact(String value) { return secret.isEmpty() ? value : value.replace(secret,"[REDACTED]"); }
    private synchronized void append(String role, String value) {
        IdeAgentAttachments.Message attached=role.startsWith("你")?IdeAgentAttachments.restore(state,value):null;
        chat.append(role,attached==null?redact(value):redact(attached.display));if(attached!=null)chat.attachImages(attached.previews);transcript.append('\n').append(role).append("\n").append(redact(value)).append('\n'); trim(); changed();
    }
    private synchronized void text(String value) {
        String safe = redact(value);
        chat.delta(safe);transcript.append(safe);trim();
        if (hostTools != null && "terminal_wish".equals(hostTools.pageKind()) && terminalReply.length() < 8193)
            terminalReply.append(safe, 0, Math.min(safe.length(), 8193 - terminalReply.length()));
        changed();
    }
    synchronized String terminalReply() {
        return running || closed || incompleteResponse || persistenceFailed || !reasoningPause.isEmpty()
            || terminalReply.length() > 8192 ? "" : terminalReply.toString();
    }
    private synchronized void persist(String status,boolean newTurn) {
        if(persistenceFailed)return;
        try{store.snapshot(conversationId,redact(transcript.toString()),status,redact(lastPrompt),newTurn,plan);}
        catch(Exception error){persistenceFailed=true;transcript.append("\n会话保存失败：").append(error.getClass().getSimpleName());close();}
    }
    private void trim() { if (transcript.length()>160000) transcript.delete(0,transcript.length()-128000); }
    private void changed() { if (refreshPending.compareAndSet(false,true)) main.postDelayed(notifyChanged,60); }
    public synchronized int pendingMessages() { return steering.size(); }
    /** SDK steering is delivered between model/tool steps; an unsent draft is never submitted. */
    public synchronized void steer(IdeAgentAttachments.Message message)throws Exception {
        attachmentImages.put(message.text,message.images);try{steer(message.text);}catch(Exception error){attachmentImages.remove(message.text);throw error;}
    }
    public synchronized void prompt(IdeAgentAttachments.Message message){attachmentImages.put(message.text,message.images);prompt(message.text);}
    private JSONObject command(String type,String text)throws Exception{return new JSONObject().put("type",type).put("text",text).put("images",attachmentImages.getOrDefault(text,new JSONArray()));}
    public synchronized void steer(String message) throws Exception {
        if(maintenanceOnly)throw new IOException("正在整理上下文，请完成后再发送；草稿已保留");
        if(closed)throw new IOException("Agent 已停止，请重新发送");
        if(!running){prompt(message);return;}
        if(message.trim().isEmpty()||message.length()>64000)throw new IOException("消息为空或超过 64000 字符");
        int length=message.length();for(String text:steering.values())length+=text.length();
        if(steering.size()>=8||length>64000)throw new IOException("待处理消息已满，请等待后再发送");
        String id=UUID.randomUUID().toString();steering.put(id,message);
        try{if(ready&&!refreshingContext)send(command("steer",message).put("id",id));}
        catch(Exception error){steering.remove(id);throw error;}
        changed();
    }
    private synchronized void stopWaiting(){receivedContent=true;waitingPhase="";main.removeCallbacks(waitingTick);}
    private synchronized void refreshWaiting(){
        if(closed||!running||waitingPhase.isEmpty())return;
        long now=android.os.SystemClock.elapsedRealtime(),seconds=Math.max(0,(now-waitingSince)/1000);
        status=waitingPhase.equals("retry")?retryReason+" · 第 "+retryNumber+" 次重试 · "+Math.max(0,(retryUntil-now+999)/1000)+" 秒后重试":
            (correctingRequest?"自动纠偏（1/1） · ":"")+(waitingPhase.equals("connecting")?"连接模型服务":"已连接，等待内容")+" · "+seconds+"秒";
        chat.activity(status);changed();main.postDelayed(waitingTick,1000);
    }
    private synchronized void waitFor(String phase,boolean newRequest){
        if(closed||!running||approval!=null)return;
        if(newRequest){receivedContent=false;generatingCode.clear();}
        if(receivedContent||!newRequest&&phase.equals(waitingPhase))return;
        waitingPhase=phase;waitingSince=android.os.SystemClock.elapsedRealtime();main.removeCallbacks(waitingTick);refreshWaiting();
    }
    private synchronized void status(String value) { stopWaiting();status=redact(value); changed(); }
    private synchronized void requestState(JSONObject event){
        String id=event.optString("request_id"),phase=event.optString("phase");int attempt=event.optInt("attempt",-1);
        if(id.isEmpty()||attempt<0||closed||!running||approval!=null||retiredRequests.contains(id))return;
        if("attempt".equals(phase)){
            if(!id.equals(requestId)){
                if(!requestId.isEmpty())retiredRequests.add(requestId);
                while(retiredRequests.size()>64)retiredRequests.remove(retiredRequests.iterator().next());
                requestMetrics.begin(id);requestId=id;requestAttempt=-1;requestOpen=true;requestTranscript=transcript.toString();terminalReplyCheckpoint=terminalReply.length();chat.beginRequest();
            }
            if(!requestOpen||attempt<=requestAttempt)return;
            if(requestAttempt>=0)resetRequest();
            requestAttempt=attempt;correctingRequest=event.optInt("correction")>0;incompleteResponse=false;stopWaiting();
        }else if(("correcting".equals(phase)||"paused".equals(phase))&&requestOpen&&id.equals(requestId)&&attempt==requestAttempt){
            resetRequest();
            if("paused".equals(phase))reasoningPause=redact(event.optString("reason"));
            status(event.optString("reason"));
        }else if("waiting".equals(phase)&&requestOpen&&id.equals(requestId)&&attempt==requestAttempt){
            resetRequest();stopWaiting();waitingPhase="retry";receivedContent=false;retryNumber=event.optInt("retry",attempt+1);
            retryReason=redact(event.optString("reason","连接暂时中断"));if(retryReason.length()>240)retryReason=retryReason.substring(0,240);
            long delay=Math.max(0,Math.min(event.optLong("delay_ms"),Long.MAX_VALUE/4));retryUntil=android.os.SystemClock.elapsedRealtime()+delay;refreshWaiting();
        }
    }
    private synchronized void resetRequest(){
        chat.resetRequest();generatingCode.clear();transcript.setLength(0);transcript.append(requestTranscript);terminalReply.setLength(terminalReplyCheckpoint);changed();
    }
    public synchronized void prompt(String message) { start(message,false); }
    public synchronized void compactContext() { start("",true); }
    private IdeAgentContextResolver.Resolution resolveContext(IdeAgentSettings settings)throws Exception {
        if(closed)throw new InterruptedException();
        status("读取模型上下文窗口");
        IdeAgentModelDiscovery discovery=new IdeAgentModelDiscovery(context,settings.baseUrl,settings.apiKey,settings.apiTimeoutSeconds);
        modelDiscovery=discovery;
        long started=android.os.SystemClock.elapsedRealtime();
        try{
            if(closed)throw new InterruptedException();
            return contextResolver.resolve(settings,()->discovery.fetchContextWindow(settings.model));
        }finally{contextPreparationMillis=android.os.SystemClock.elapsedRealtime()-started;discovery.close();modelDiscovery=null;}
    }
    private synchronized void applyContext(IdeAgentContextResolver.Resolution result){
        if(closed)return;
        activeSettings=result.settings;contextWindowSource=result.source;
        String state=result.source+":"+result.settings.contextWindow;
        if(!state.equals(lastWindowState)){
            if("configured".equals(result.source))append("系统","未读取到模型窗口，使用连接设置："+result.settings.contextWindow+" token；探测失败后冷却 30 秒");
            else if("detected".equals(result.source)&&!lastWindowState.isEmpty()&&!lastWindowState.startsWith("detected:"))append("系统","已重新读取模型窗口："+result.settings.contextWindow+" token");
            lastWindowState=state;
        }
    }
    private synchronized void sendTurn(String message,boolean maintenance,boolean updateContext)throws Exception {
        if(closed)return;
        if(updateContext)send(new JSONObject().put("type","context_config").put("contextWindow",activeSettings.contextWindow)
            .put("contextTriggerTokens",activeSettings.contextTriggerTokens).put("contextWindowSource",contextWindowSource));
        refreshingContext=false;status("处理中");
        send(maintenance?new JSONObject().put("type","compact"):command("prompt",message));attachmentImages.remove(message);
        for(Map.Entry<String,String> entry:steering.entrySet())send(command("steer",entry.getValue()).put("id",entry.getKey()));
    }
    private synchronized void start(String message,boolean maintenance) {
        if (closed || running || !maintenance&&message.trim().isEmpty()) return;
        terminalReply.setLength(0);
        terminalReplyCheckpoint=0;
        chatEpoch++;
        maintenanceOnly=maintenance;maintenanceInterrupted=interrupted;
        final IdeAgentSettings configured;
        try{configured=settings();if(!configured.configured())throw new IOException("请先配置模型服务");secret=configured.apiKey;}
        catch(Exception error){failed(error);return;}
        activeSettings=effective(configured);reasoningPause="";correctingRequest=false;incompleteResponse=false;running=true;refreshingContext=true;if(!maintenance){lastPrompt=message;append("你",message);append("Agent", "");}
        main.removeCallbacks(deadline); if(configured.taskTimeoutSeconds>0)main.postDelayed(deadline, configured.taskTimeoutSeconds*1000L);
        if (ready) {
            persist("running",!maintenance);if(closed)return;
            metadataWorker.execute(()->{try{applyContext(resolveContext(effective(configured)));sendTurn(message,maintenance,true);}catch(Exception error){if(!closed)failed(error);}});
            return;
        }
        pending=message; status("准备 Agent");
        worker.execute(() -> {
            try {
                IdeAgentSettings settings=effective(configured);
                if(!settings.configured())throw new IOException("请先在 Agent 设置中填写 API 地址、模型和密钥");
                secret=settings.apiKey;
                long waitUntil=android.os.SystemClock.elapsedRealtime()+10000;
                while(lease==null&&!closed)try{lease=store.lease(conversationId);}catch(IOException busy){if(android.os.SystemClock.elapsedRealtime()>waitUntil)throw busy;Thread.sleep(100);}
                if(closed)return;
                IdeAgentStore.Conversation latest=store.load(conversationId);
                String recovery=!maintenance&&("running".equals(latest.status)||"interrupted".equals(latest.status))?latest.lastPrompt:"";
                synchronized(this){transcript.setLength(0);transcript.append(latest.transcript);if(!maintenance)transcript.append("\n你\n").append(redact(message)).append("\n\nAgent\n\n");persist("running",!maintenance);title=store.load(conversationId).title;}
                if(closed)return;
                File engine=runtime.prepare(this::status);
                if(closed)return;
                IdeAgentContextResolver.Resolution resolution=resolveContext(settings);
                applyContext(resolution);settings=resolution.settings;
                if(closed)return;
                Files.createDirectories(state.toPath());
                IdeToolchain tools=new IdeToolchain(context);
                File owned=new File(runtime.root,"run-"+UUID.randomUUID()); job=owned;
                List<String> command=Arrays.asList(new File(tools.prefix,"bin/node").getPath(),new File(runtime.root,"bridge.mjs").getPath());
                ProcessBuilder builder=new ProcessBuilder(IdeSupervisor.command(context,owned,command)).directory(project);
                Map<String,String> environment=IdeAgentEnvironment.environment(context,project,tools);
                builder.environment().clear(); builder.environment().putAll(environment);
                builder.environment().put("PI_SKIP_VERSION_CHECK","1");
                builder.environment().put("PI_CODING_AGENT_DIR",state.getPath());
                // stderr has no request credentials. It is drained and bounded, never parsed as protocol.
                Process child=builder.start(); process=child;
                synchronized(this){ input=new BufferedWriter(new OutputStreamWriter(child.getOutputStream(),StandardCharsets.UTF_8)); }
                Thread errors=new Thread(()->drainErrors(child),"ide-agent-stderr");errors.setDaemon(true);errors.start();
                send(resolution.wire().put("type","configure").put("project",project.getPath()).put("state",state.getPath()).put("engine",engine.getPath())
                    .put("conversation",state.getPath()).put("userMemory",store.userMemory.getPath()).put("projectMemory",store.projectMemory.getPath())
                    .put("recoverPrompt",recovery).put("scope",hostTools==null?"ide":"ui").put("pageKind",hostTools==null?"":hostTools.pageKind()).put("hostGuide",hostTools==null?"":hostTools.guide()).put("environment",hostTools==null?IdeAgentEnvironment.snapshot(context,project,tools,environment):hostTools.guide()).put("toolchainGuide",hostTools==null?IdeAgentEnvironment.guideText(context):""));
                try(InputStream stdout=child.getInputStream()) {
                    ByteArrayOutputStream line=new ByteArrayOutputStream();
                    for(int value;!closed&&(value=stdout.read())!=-1;){
                        if(value==10){ String json=new String(line.toByteArray(),StandardCharsets.UTF_8);line.reset(); if(!json.trim().isEmpty())event(new JSONObject(json)); }
                        else { if(line.size()>=512*1024)throw new IOException("Agent 响应过长");line.write(value); }
                    }
                }
                if(!closed)throw new IOException("Agent 进程已退出");
            } catch(Exception e) { if(!closed)failed(e); }
            finally { cleanup(); }
        });
    }
    private void drainErrors(Process child) {
        try(InputStream in=child.getErrorStream()) {
            byte[] buffer=new byte[4096];int total=0;
            for(int n;(n=in.read(buffer))!=-1;){ if(total<8192){ append("引擎",new String(buffer,0,Math.min(n,8192-total),StandardCharsets.UTF_8));total+=n; } }
        }catch(IOException ignored){}
    }
    private void event(JSONObject event) throws Exception {
        if(closed)return;
        // Maintenance/child request IDs deliberately do not own the main UI state,
        // but their numeric diagnostics must remain available in the log export.
        if("request_metrics".equals(event.optString("type"))){
            JSONObject safe=IdeAgentRequestMetrics.diagnostic(event);
            if(safe!=null)com.termux.ui.diagnostics.DiagnosticLog.event(context.getFilesDir(),"ide","agent_request",
                safe.getString("request_id"),safe.getString("status"),safe.toString(),null);
        }
        if(!"request_state".equals(event.optString("type"))&&event.has("request_id"))synchronized(this){
            if(!requestOpen||!requestId.equals(event.optString("request_id"))||requestAttempt!=event.optInt("attempt",-1))return;
        }
        switch(event.getString("type")) {
            case "request_state":requestState(event);break;
            case "request_metrics":synchronized(this){if(requestOpen&&requestMetrics.record(event))changed();}break;
            case "context_overflow":
                if(activeSettings!=null)contextResolver.invalidate(activeSettings);
                break;
            case "ready":
                if(event.optInt("protocol")!=1)throw new IOException("Agent 协议不匹配");
                synchronized(this){
                    ready=true;sendTurn(pending,maintenanceOnly,false);pending=null;
                }break;
            case "steering_rejected":
                synchronized(this){String message=steering.remove(event.optString("id"));attachmentImages.remove(message);if(message!=null)append("追加指令未处理",message+"\n"+event.optString("message"));if(event.optBoolean("idle"))completeTurn();}break;
            case "steering_consumed":
                synchronized(this){String message=steering.remove(event.optString("id"));attachmentImages.remove(message);if(message!=null){lastPrompt=message;append("你 · 追加指令",message);append("Agent","");persist("running",true);}}
                changed();break;
            case "activity":{
                String phase=event.optString("phase");
                if("connecting".equals(phase)){incompleteResponse=false;waitFor(phase,true);}
                else if("connected".equals(phase))waitFor(phase,false);
                else if("thinking".equals(phase)||"tool_arguments".equals(phase)){
                    synchronized(this){String value="thinking".equals(phase)?"正在思考":generatingCode.isEmpty()?"正在准备工具调用":"正在生成代码";chat.activity(value);status(value);}
                }
                break;
            }
            case "text": text(event.getString("text"));status("正在输出");break;
            case "thinking":synchronized(this){chat.thinking(redact(event.getString("text")));}status("正在思考");break;
            case "tool_code":synchronized(this){
                chat.toolCode(new JSONObject(event.toString()).put("path",redact(event.optString("path"))).put("text",redact(event.optString("text"))));
                if(event.optBoolean("done"))generatingCode.remove(event.optString("id"));
                else{generatingCode.add(event.optString("id"));status("正在生成代码");}
            }changed();break;
            case "message_complete":synchronized(this){requestOpen=false;chat.finish();stopWaiting();generatingCode.clear();}changed();break;
            case "response_end":incompleteResponse=true;status("模型响应未完成");append("错误",IdeAgentChat.responseNotice(event.optString("reason")));persist("running",false);break;
            case "tool_start":synchronized(this){String value="工具："+event.optString("tool");chat.activity(value);status(value);}break;
            case "tool_end": synchronized(this){toolOutputs.add(new IdeAgentToolOutput(event.optString("tool"),event.optBoolean("error"),redact(event.optString("text"))));if(toolOutputs.size()>256)toolOutputs.remove(0);}append(event.optBoolean("error")?"工具失败":"工具 · "+event.optString("tool"),event.optString("text"));
                try{List<String> images=IdeAgentImages.save(state,event.optJSONArray("images"));if(!images.isEmpty()){synchronized(this){chat.attachImages(images);}changed();}}catch(IOException unavailable){append("错误","截图预览保存失败："+unavailable.getMessage());}
                persist("running",false);break;
            case "checkpoint": persist(running?"running":"idle",false);break;
            case "plan": plan=event.getJSONArray("steps");persist(running?"running":"idle",false);changed();break;
            case "context_usage":
                contextInfo=IdeAgentContextUsage.format(event,contextWindowSource);changed();break;
            case "context_compaction":synchronized(this){
                String value=redact(event.optString("text")),phase=event.optString("phase");
                String reason=event.optString("reason");
                if(Arrays.asList("screenshots","manual","tokens").contains(reason)&&Arrays.asList("start","complete","failed").contains(phase))
                    com.termux.ui.diagnostics.DiagnosticLog.event(context.getFilesDir(),"ide","agent_compaction",conversationId,phase,"reason="+reason,null);
                boolean active="start".equals(phase)||"progress".equals(phase)||"recovering".equals(phase);
                if(active)chat.contextActivity(value);status(value);
                if(!active){append("系统",value);persist(running?"running":"idle",false);}}break;
            case "status": status(event.optString("text"));break;
            case "subagent":synchronized(this){children.put(event.getString("id"),event);while(children.size()>8)children.remove(children.keySet().iterator().next());}changed();break;
            case "ide_request":
                toolWorker.execute(()->{
                    JSONObject response=new JSONObject();
                    try{
                        String tool=event.getString("tool");JSONObject args=event.getJSONObject("args");IdeAgentSettings cfg=activeSettings;
                        if("__workspace_resource".equals(tool)){
                            if(hostTools!=null||cfg==null||closed)throw new IOException("会话不能访问工程资源");
                            response.put("result",resource(args));
                        }else{
                        if(cfg==null||!cfg.tools.contains(tool))throw new IOException("IDE 工具未启用");
                        String action=args.optString("action");
                        boolean read=tool.startsWith("ui_")?(Arrays.asList("ui_context","ui_logs","ui_files","ui_screenshot").contains(tool)||"ui_terminal".equals(tool)&&"read".equals(args.optString("action","read"))||"ui_control".equals(tool)&&Arrays.asList("runtime_plan","runtime_status").contains(action)):IdeAgentIdeTools.readOnly(tool,args);
                        if(("plan".equals(cfg.mode)||event.optBoolean("child"))&&!read)throw new IOException("当前模式不允许修改或执行");
                        boolean ask=!read&&(!"auto".equals(cfg.mode)||"ide_run".equals(tool)&&"install".equals(action)||"ui_control".equals(tool)&&"runtime_apply".equals(action));
                        if(ask){synchronized(this){JSONObject grant=null;for(JSONObject g:ideGrants)if(tool.equals(g.optString("tool"))&&args.toString().equals(g.optJSONObject("input").toString())){grant=g;break;}if(grant==null)throw new IOException("IDE 操作没有对应授权");ideGrants.remove(grant);}}
                        if(tool.startsWith("ui_")&&hostTools==null)throw new IOException("当前会话没有 UI 实体连接");
                        Thread worker=Thread.currentThread();
                        response.put("result",tool.startsWith("ui_")?hostTools.execute(tool,args,()->closed||worker.isInterrupted()):ideTools.execute(tool,args,()->closed||worker.isInterrupted()));
                        }
                    }catch(Exception error){try{response.put("error",redact(error.getMessage()==null?error.getClass().getSimpleName():error.getMessage()));}catch(Exception ignored){}}
                    try{send(response.put("type","ide_response").put("id",event.getString("id")));}catch(Exception ignored){}
                });break;
            case "approval":synchronized(this){approvals.put(event.getString("id"),event);showApproval();}break;
            case "approval_expired":synchronized(this){approvals.remove(event.optString("id"));approval=null;showApproval();}break;
            case "error":
                incompleteResponse=true;
                status("模型请求失败");
                append("错误",event.optString("message"));
                if(event.optBoolean("fatal"))close();
                break;
            case "done":
                completeTurn();break;
            default: break;
        }
    }
    private synchronized void completeTurn() {
        if(!steering.isEmpty()||closed)return;
        IdeAgentResources.releaseAll(this);
        attachmentImages.clear();chat.finish();running=false;interrupted=maintenanceOnly&&maintenanceInterrupted;maintenanceOnly=false;approval=null;approvals.clear();ideGrants.clear();persist(interrupted?"interrupted":"idle",false);main.removeCallbacks(deadline);status(!reasoningPause.isEmpty()?"已暂停："+reasoningPause:incompleteResponse?"未完成：模型未返回完整回答":"就绪");
        if(!persistenceFailed&&!closed){
            long epoch=++chatEpoch;String savedTranscript=transcript.toString();
            try{metadataWorker.execute(()->{
                IdeAgentChat.Source next=new IdeAgentChat.Source(state,savedTranscript,null,project);
                if(!next.durable())return;
                synchronized(this){if(!closed&&!running&&epoch==chatEpoch){chatHistory=next;chat.clear();changed();}}
            });}catch(RejectedExecutionException closing){/* Closing owns the final snapshot. */}
        }
        main.post(()->{Listener target=listener;if(target!=null&&!running)target.finished();});
    }
    private synchronized void showApproval(){
        if(approval!=null)return;
        approval=approvals.isEmpty()?null:approvals.values().iterator().next();JSONObject next=approval;
        status(next==null?"处理中":"等待操作确认");
        if(next!=null)main.post(()->{Listener target=listener;if(target!=null&&approval==next)target.approval(next);});
    }
    public synchronized void approve(String id,boolean allowed) {
        JSONObject request=approval;if(request==null||!id.equals(request.optString("id")))return;
        if(allowed&&(request.optString("tool").startsWith("ide_")||request.optString("tool").startsWith("ui_"))){ideGrants.addLast(request);while(ideGrants.size()>32)ideGrants.removeFirst();}
        approvals.remove(id);approval=null;
        try { send(new JSONObject().put("type","approval_response").put("id",id).put("allowed",allowed));showApproval(); }
        catch(Exception e){failed(e);}
    }
    private synchronized void send(JSONObject command)throws IOException {
        if(closed||input==null)throw new IOException("Agent 未连接");
        input.write(command.toString());input.write('\n');input.flush();
    }
    private void failed(Exception error) {
        append("错误",error instanceof InterruptedException?"已停止":String.valueOf(error.getMessage())); close();
    }
    @Override public void close() {
        if(closed)return;boolean wasRunning=running;closed=true;running=false;ready=false;approval=null;
        synchronized(clients){clients.remove(this);}
        synchronized(this){for(String message:steering.values())append("追加指令未处理 · 已停止",message);steering.clear();}if(lease!=null)persist((maintenanceOnly?maintenanceInterrupted:wasRunning||interrupted)?"interrupted":"idle",false);status("已停止");
        main.removeCallbacks(deadline);runtime.cancel();IdeAgentModelDiscovery discovery=modelDiscovery;if(discovery!=null)discovery.close();metadataWorker.shutdownNow();ideTools.close(wasRunning);toolWorker.shutdownNow();
        synchronized(this){approvals.clear();ideGrants.clear();}
        File owned=job;if(owned!=null)IdeSupervisor.stop(owned);
        synchronized(this){if(input!=null)try{input.close();}catch(IOException ignored){}}
        worker.shutdown();
        if(process==null&&worker.isTerminated())stopped.countDown();
    }
    private void cleanup() {
        File owned=job;if(owned!=null)IdeSupervisor.stop(owned);
        Process child=process;
        if(child!=null)try{
            if(!child.waitFor(6,TimeUnit.SECONDS)){child.destroy();if(!child.waitFor(2,TimeUnit.SECONDS))child.destroyForcibly().waitFor();}
        }catch(InterruptedException e){Thread.currentThread().interrupt();}
        process=null;
        if(lease!=null)try{lease.close();}catch(IOException ignored){}lease=null;IdeAgentResources.releaseAll(this);stopped.countDown();
    }
    private JSONObject resource(JSONObject args)throws Exception {
        String token=args.getString("token"),action=args.getString("action");
        if(token.length()>100||token.isEmpty())throw new IOException("资源请求标识无效");
        if("release".equals(action)){
            String job=args.optString("job_id","");
            if(!job.isEmpty())ideTools.releaseAfterJob(job,IdeAgentResources.transfer(this,token),token);
            else IdeAgentResources.release(this,token);
            return new JSONObject().put("released",true);
        }
        if(!"acquire".equals(action))throw new IOException("未知资源操作");
        String kind=args.getString("resource"),key;
        switch(kind){
            case "gui":key="gui:device";break;
            case "project":key="files:"+project.getCanonicalPath();break;
            case "memory":
                String scope=args.getString("scope");if(!Arrays.asList("user","project").contains(scope))throw new IOException("记忆范围无效");
                key="memory:"+("user".equals(scope)?store.userMemory:store.projectMemory).getCanonicalPath();break;
            case "file":
                File file=new File(args.getString("path")).getCanonicalFile();
                if(!file.getPath().startsWith(project.getPath()+File.separator))throw new IOException("资源文件不属于工程");
                key="files:"+file.getPath();break;
            default:throw new IOException("未知共享资源");
        }
        java.util.concurrent.atomic.AtomicBoolean waiting=new java.util.concurrent.atomic.AtomicBoolean();
        String before=status;
        try{IdeAgentResources.acquire(this,token,key,()->closed,()->{
            waiting.set(true);main.post(()->{if(waiting.get()&&!closed)status("等待共享资源");});
        });}finally{waiting.set(false);if(status.equals("等待共享资源")&&!closed)status(before);}
        return new JSONObject().put("acquired",true);
    }
}
