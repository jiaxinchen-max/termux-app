package com.termux.ui.activity;

import android.content.*;
import android.os.*;
import android.graphics.Rect;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import androidx.core.content.ContextCompat;
import com.termux.ui.R;
import com.termux.ui.ide.*;
import com.termux.ui.ide.agent.IdeGuiToolError;
import com.termux.x11.X11SessionView;
import com.termux.view.TerminalView;
import com.termux.ui.platform.UiTerminalTheme;
import com.termux.shared.termux.terminal.TermuxTerminalViewClientBase;
import android.util.TypedValue;
import android.view.inputmethod.InputMethodManager;
import java.util.*;
import java.util.concurrent.*;

/** A reattachable display; only the foreground task owns the program, not this view. */
@androidx.annotation.RequiresApi(26)
final class IdeLinuxRunPanel extends LinearLayout implements AutoCloseable {
    private final androidx.appcompat.app.AppCompatActivity host;
    private final Runnable hide, logs;
    private IdeLinuxGraphicsView graphics;
    private boolean visible;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private X11SessionView display;
    private IdeLinuxInputModeControl inputMode;
    private boolean connected;
    private TerminalView terminal;
    private FrameLayout consoleHost;
    private TextView consolePlaceholder;
    private IdeLinuxConsole.Session consoleSession;
    private String runMode=IdeLinuxRunMode.GRAPHICS;
    private TextView status;
    private TextView title;
    private Button stop;
    private String displaySize = IdeLinuxWindow.DEFAULT_SIZE;
    private boolean bound, stopRequested, initializing=true;
    private String project,target,request;
    private boolean active;
    private volatile boolean submitted,closed;
    private boolean debugging;
    private final IdeRunPresentation presentation;
    private final java.util.function.Predicate<IdeRunPresentation.Destination> present;
    private final Runnable consoleChanged=()-> {
        if(closed)return;
        if(consoleSession!=null&&consoleSession.result!=null)showConsoleResult(consoleSession.result.output);
        else if(terminal!=null){terminal.onScreenUpdated(!terminal.isShown() || terminal.getTopRow() < 0);terminal.invalidate();}
    };
    private long dispatchTime;
    private final Runnable poll=this::poll;
    boolean isDebugging() { return debugging; }
    static Bundle prepare(Context context, String project, String target, boolean debug) throws Exception {
        Properties state=new IdeJobStore(context).read();
        String request=UUID.randomUUID().toString();
        IdeLinuxProject linux=new IdeLinuxProject(new IdeWorkspace(new java.io.File(context.getFilesDir(),"home/projects")).project(project));
        String mode=IdeLinuxRunMode.read(context,linux,target);
        if (IdeJobStore.active(state)) {
            if (!"linux".equals(state.getProperty("operation")) || !("run".equals(state.getProperty("linuxAction"))||"debug".equals(state.getProperty("linuxAction")))
                    || !project.equals(state.getProperty("project")))
                throw new java.io.IOException(context.getString(R.string.ide_already_running));
            request=state.getProperty("linuxRequest");
            target=state.getProperty("linuxTarget",target);
            mode=state.getProperty("linuxRunMode",IdeLinuxRunMode.GRAPHICS);
            debug="debug".equals(state.getProperty("linuxAction"));
        }
        Bundle launch = new Bundle();
        launch.putString("project", project); launch.putString("target", target); launch.putString("request", request);
        launch.putString("linuxRunMode", IdeLinuxRunMode.require(mode)); launch.putBoolean("debug", debug);
        return launch;
    }
    IdeLinuxRunPanel(androidx.appcompat.app.AppCompatActivity host, Bundle launch, Runnable hide, Runnable logs, java.util.function.Predicate<IdeRunPresentation.Destination> present) throws Exception {
        super(host); this.host = host; this.hide = hide; this.logs = logs; this.present = present;
        project = launch.getString("project"); target = launch.getString("target"); request = launch.getString("request");
        debugging = launch.getBoolean("debug");
        presentation = new IdeRunPresentation(project, request, launch.getString("presentationJob"), launch.getBoolean("presentationConsumed"));
        if (project == null || request == null || !request.matches("[0-9a-f-]{36}")) throw new java.io.IOException("Invalid run identity");
        runMode = IdeLinuxRunMode.require(launch.getString("linuxRunMode", IdeLinuxRunMode.GRAPHICS));
        String size = launch.getString("displaySize"); if (IdeLinuxWindow.parse(size) != null) displaySize = size;
        submitted = getSharedPreferences("ide_linux_requests", 0).getBoolean(request, false);
        createWindow(launch);
        if (graphics != null) graphics.restore(launch);
        io.execute(()-> {
            boolean leased=false;
            try {
                IdeBuildService.recover(getApplicationContext());
                Properties state=new IdeJobStore(getContext()).read();
                IdeLinuxRunRequest receipt=new IdeLinuxRunRequest(getSharedPreferences("ide_linux_requests",0),request);
                IdeLinuxRunRequest.Mode mode=receipt.mode(state,project);
                boolean attach=mode==IdeLinuxRunRequest.Mode.ATTACH;
                if (attach) submitted = true;
                if (launch.getBoolean("restoreOnly") && mode==IdeLinuxRunRequest.Mode.NEW) {
                    handler.post(()-> {if(!closed){initializing=false;status.setText(R.string.ide_linux_not_started);}});return;
                }
                if (mode==IdeLinuxRunRequest.Mode.FINISHED) {
                    handler.post(()-> {if(!closed){initializing=false;status.setText(R.string.ide_linux_finished);poll();}});return;
                }
                if (mode==IdeLinuxRunRequest.Mode.BUSY) throw new java.io.IOException(getString(R.string.ide_already_running));
                if(!isConsole()){IdeLinuxSession.acquire(getContext(),request);leased=true;}
                String attachedSize=attach&&!isConsole()?IdeLinuxWindow.read(new IdeJobStore(getContext()).directory(state.getProperty("id"))):null;
                handler.post(()-> {
                    if (closed) {if(!submitted)IdeLinuxSession.release(request);return;}
                    try {
                        updateGeometry(attachedSize);
                        if(!isConsole()) {
                        display.bind(host,displaySize,60,new X11SessionView.Listener() {
                            @Override public void onConnectionChanged(boolean ready){connected=ready;refreshStop();}
                            @Override public void onExitRequested(){hide.run();}
                        });
                        bound=true;
                        if(visible)display.onHostResume();else display.setPresentationVisible(false);
                        }
                        if (!attach) {
                            boolean claimed=receipt.claim();
                            submitted=true;
                            if (claimed) {
                                dispatchTime=SystemClock.elapsedRealtime();
                                if(isConsole())IdeBuildService.startLinux(getContext(),project,debugging?"debug":"run",target,request,runMode);
                                else IdeBuildService.startLinux(getContext(),project,debugging?"debug":"run",target,request);
                            }
                        }
                        initializing=false;active=true;refreshStop();poll();
                    } catch(Exception error) {if(!attach)IdeLinuxSession.release(request);showError(error);}
                });
            }catch(Exception error){if(leased&&!submitted)IdeLinuxSession.release(request);handler.post(()->{if(!closed)showError(error);});}
        });
    }

    private void createWindow(Bundle launch) {
        setOrientation(VERTICAL);
        LinearLayout controls=new LinearLayout(getContext()); controls.setGravity(Gravity.CENTER_VERTICAL);
        title=new TextView(getContext());title.setText(project+" · "+(target==null?getString(R.string.ide_linux_run):target));
        title.setTextColor(ContextCompat.getColor(getContext(),R.color.local_games_on_surface));
        title.setTextSize(13);title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(dp(8),0,dp(4),0);title.setGravity(Gravity.CENTER_VERTICAL);
        controls.addView(title,new LinearLayout.LayoutParams(0,-1,1));
        Button hidden=IdeWorkspaceToolbar.iconButton(getContext(),R.string.ide_linux_hide,R.drawable.ide_ic_minimize);
        hidden.setOnClickListener(v->hide.run());controls.addView(hidden,new LinearLayout.LayoutParams(dp(40),dp(40)));
        stop=IdeWorkspaceToolbar.iconButton(getContext(),R.string.ide_linux_stop,R.drawable.ide_ic_close);
        stop.setOnClickListener(v->{stopRequested=true;refreshStop();status.setText(R.string.ide_linux_stopping);IdeBuildService.stopLinux(getContext(),request);});
        controls.addView(stop,new LinearLayout.LayoutParams(dp(40),dp(40)));
        Button more=IdeWorkspaceToolbar.iconButton(getContext(),R.string.ide_more,R.drawable.local_games_ic_overflow);
        more.setOnClickListener(this::showMenu);controls.addView(more,new LinearLayout.LayoutParams(dp(40),dp(40)));
        addView(controls,new LinearLayout.LayoutParams(-1,dp(40)));
        status=new TextView(getContext());status.setText(R.string.ide_linux_starting);status.setTextSize(12);
        status.setTextColor(ContextCompat.getColor(getContext(),R.color.local_games_on_surface_secondary));
        status.setPadding(dp(8),0,dp(8),0);status.setSingleLine();status.setEllipsize(TextUtils.TruncateAt.END);
        status.setOnClickListener(v->logs.run());addView(status,new LinearLayout.LayoutParams(-1,dp(22)));
        if(isConsole()) {
            consoleHost=new FrameLayout(getContext());consoleHost.setBackgroundResource(R.color.local_games_terminal_background);
            consolePlaceholder=new TextView(getContext());consolePlaceholder.setText(R.string.ide_linux_console_wait);
            IdeHelp.label(title, R.string.ide_linux_console_help);
            consolePlaceholder.setTextColor(ContextCompat.getColor(getContext(),R.color.local_games_on_surface));
            consolePlaceholder.setPadding(dp(12),dp(12),dp(12),dp(12));consolePlaceholder.setTextIsSelectable(true);
            consoleHost.addView(consolePlaceholder,new FrameLayout.LayoutParams(-1,-1));
            addView(consoleHost,new LinearLayout.LayoutParams(-1,0,1));
        } else {
            graphics=new IdeLinuxGraphicsView(getContext());display=graphics.display;graphics.geometry(displaySize);
            inputMode=new IdeLinuxInputModeControl(getContext(),display,launch);
            controls.addView(inputMode.button,1,new LinearLayout.LayoutParams(dp(40),dp(40)));
            addView(graphics,new LinearLayout.LayoutParams(-1,0,1));
        }
        refreshStop();
    }

    private void showMenu(View anchor) {
        PopupMenu menu=new PopupMenu(getContext(),anchor);
        menu.getMenu().add(R.string.ide_linux_keyboard).setEnabled(isConsole()?terminal!=null:active&&bound)
            .setOnMenuItemClickListener(item->{
                menu.setOnDismissListener(ignored->{if(isConsole())IdeKeyboard.show(terminal);else if(display!=null&&bound)IdeKeyboard.show(display.inputView());});return true;
            });
        if(isConsole())menu.getMenu().add(R.string.ide_linux_interrupt).setEnabled(active&&consoleSession!=null&&consoleSession.terminal!=null)
            .setOnMenuItemClickListener(item->{if(consoleSession!=null&&consoleSession.terminal!=null)consoleSession.terminal.writeCodePoint(false,3);return true;});
        menu.getMenu().add(R.string.ide_linux_task_log).setOnMenuItemClickListener(item->{showLog();return true;});
        if(graphics!=null) {
            menu.getMenu().add(R.string.ide_linux_fit).setCheckable(true).setChecked(graphics.isFit()).setOnMenuItemClickListener(item->{graphics.setFit(!graphics.isFit());return true;});
            menu.getMenu().add(R.string.ide_linux_pan).setCheckable(true).setChecked(graphics.isPan()).setOnMenuItemClickListener(item->{graphics.setPan(!graphics.isPan());return true;});
        }
        menu.show();
    }

    private void showLog() { logs.run(); }

    private void refreshStop() {
        stop.setEnabled(active&&!stopRequested);stop.setAlpha(stop.isEnabled()?1f:0.4f);
        if(inputMode!=null)inputMode.setAvailable(active&&bound&&connected&&!stopRequested);
    }

    private void showError(Exception error) {
        String message=error.getMessage()==null?error.getClass().getSimpleName():error.getMessage();
        initializing=false;active=false;refreshStop();status.setText(message);
        if(!visible)Toast.makeText(getContext(),message,Toast.LENGTH_LONG).show();
        unbindDisplay();
    }

    private void unbindDisplay() { bound=false;connected=false;if(display!=null)display.unbind(); }

    private void updateGeometry(String size) {
        if(isConsole()||size==null||size.equals(displaySize))return;
        displaySize=size;if(graphics!=null)graphics.geometry(size);
        if(bound)display.bind(host,displaySize,60,new X11SessionView.Listener() {
            @Override public void onConnectionChanged(boolean ready){connected=ready;refreshStop();}
            @Override public void onExitRequested(){hide.run();}
        });
    }

    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    Bundle save() {
        Bundle state = new Bundle(); state.putString("project", project);state.putString("target",target);
        state.putString("request",request);state.putString("displaySize",displaySize);state.putString("linuxRunMode",runMode);
        state.putString("presentationJob",presentation.job());state.putBoolean("presentationConsumed",presentation.consumed());
        if(inputMode!=null)inputMode.save(state);
        state.putBoolean("debug",debugging);state.putBoolean("restoreOnly",true);if(graphics!=null)graphics.save(state);return state;
    }
    String request() { return request; }
    void abandonPresentation() { presentation.abandon(); }
    private final Set<CompletableFuture<org.json.JSONObject>> captures=Collections.synchronizedSet(new HashSet<>());
    private final ExecutorService encoder=Executors.newSingleThreadExecutor();
    private X11SessionView.AutomationFrame lastFrame;
    private Object frameOwner;
    private String frameId;
    private int frameWidth,frameHeight;
    private int frameEdge=1280;
    private String frameDigest="";
    private boolean observingInput;
    CompletableFuture<org.json.JSONObject> screenshot(String expected,int maxEdge,Object owner) {
        return screenshot(expected,maxEdge,owner,()->false,false);
    }
    CompletableFuture<org.json.JSONObject> screenshot(String expected,int maxEdge,Object owner,java.util.function.BooleanSupplier cancelled) {
        return screenshot(expected,maxEdge,owner,cancelled,false);
    }
    private CompletableFuture<org.json.JSONObject> screenshot(String expected,int maxEdge,Object owner,java.util.function.BooleanSupplier cancelled,boolean observation) {
        CompletableFuture<org.json.JSONObject> result=new CompletableFuture<>();
        if(observingInput&&!observation){result.completeExceptionally(new IdeGuiToolError("input_busy","正在执行输入或观察回图","等待当前 ide_input 完成"));return result;}
        if(closed){result.completeExceptionally(new IdeGuiToolError("run_closed","运行窗口已关闭","先 ide_status / ide_logs 检查运行"));return result;}
        captures.add(result);result.whenComplete((value,error)->captures.remove(result));
        // Root captures are independent of the dock layout.
        int edge=maxEdge==0?frameEdge:maxEdge;
        handler.post(()->{
            if(cancelled.getAsBoolean()){result.completeExceptionally(new IdeGuiToolError("observation_cancelled","截图已取消","重新截图"));return;}
            captureScreenshot(expected,edge,owner,cancelled,result);
        });
        return result;
    }
    private void captureScreenshot(String expected,int maxEdge,Object owner,java.util.function.BooleanSupplier cancelled,CompletableFuture<org.json.JSONObject> result) {
        if(result.isDone())return;
        if(closed||!request.equals(expected)||isConsole()||display==null||!bound||!IdeLinuxSession.owns(request)){
            result.completeExceptionally(new IdeGuiToolError("run_unavailable","当前工程没有可操作的图形运行窗口；控制台请使用 ide_logs","先 ide_status / ide_logs 检查运行，再 ide_screenshot"));return;
        }
        display.captureRootFrame(maxEdge,()->cancelled.getAsBoolean()||result.isDone()).whenComplete((capture,error)->{
            if(error!=null){result.completeExceptionally(error);return;}
            android.graphics.Bitmap bitmap=capture.bitmap;
            X11SessionView.AutomationFrame frame=capture.frame;
            try{encoder.execute(()->{
                android.graphics.Bitmap current=bitmap;
                try{
                    java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream();
                    for(int quality=85;;quality-=15){
                        bytes.reset();if(!current.compress(android.graphics.Bitmap.CompressFormat.JPEG,quality,bytes))throw new java.io.IOException("无法编码运行截图");
                        if(bytes.size()<=240*1024)break;
                        if(quality<=40){
                            android.graphics.Bitmap smaller=android.graphics.Bitmap.createScaledBitmap(current,Math.max(1,current.getWidth()*3/4),Math.max(1,current.getHeight()*3/4),true);
                            if(current!=bitmap)current.recycle();current=smaller;quality=100;
                        }
                    }
                    int width=current.getWidth(),height=current.getHeight();
                    java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");
                    java.nio.ByteBuffer row=java.nio.ByteBuffer.allocate(width*4);
                    int[] pixels=new int[width];
                    for(int y=0;y<height;y++) {current.getPixels(pixels,0,width,0,y,width,1);row.asIntBuffer().put(pixels);digest.update(row.array());}
                    StringBuilder hex=new StringBuilder();for(byte b:digest.digest())hex.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
                    String pixelDigest=width+"x"+height+":"+hex;
                    org.json.JSONObject image=new org.json.JSONObject().put("project",project).put("request",request).put("scope","x11_root")
                        .put("width",width).put("height",height).put("captured_at",System.currentTimeMillis())
                        .put("max_edge",Math.max(width,height)).put("pixel_digest",pixelDigest).put("coordinate_space","image_pixels")
                        .put("mime_type","image/jpeg").put("data",android.util.Base64.encodeToString(bytes.toByteArray(),android.util.Base64.NO_WRAP));
                    handler.post(()->{
                        try {
                            if(result.isDone())return;
                            if(cancelled.getAsBoolean())throw new IdeGuiToolError("observation_cancelled","截图已取消","重新截图");
                            if(closed||!request.equals(expected)||!IdeLinuxSession.owns(request)||!frame.current())throw new IdeGuiToolError("geometry_changed","截图期间源几何或运行已变化","重新 ide_screenshot，不沿用旧坐标");
                            String id=java.util.UUID.randomUUID().toString();
                            com.termux.x11.X11RootGeometry g=frame.geometry;
                            image.put("frame_id",id).put("root_geometry_generation",g.generation)
                                .put("x11_width",g.width).put("x11_height",g.height).put("cursor_included",false)
                                .put("coordinate_mapping","floor((image_pixel + 0.5) * x11_size / image_size)");
                            lastFrame=frame;frameId=id;frameOwner=owner;frameWidth=width;frameHeight=height;
                            frameEdge=Math.max(256,Math.max(width,height));frameDigest=pixelDigest;result.complete(image);
                        }catch(Exception changed){result.completeExceptionally(changed);}
                    });
                }catch(Exception failure){result.completeExceptionally(failure);}
                finally{if(current!=bitmap)current.recycle();bitmap.recycle();}
            });}catch(RejectedExecutionException closed){bitmap.recycle();result.completeExceptionally(closed);}
        });
    }
    CompletableFuture<org.json.JSONObject> input(String expected,org.json.JSONObject args,Object owner,java.util.function.BooleanSupplier cancelled) throws Exception {
        if(observingInput)throw new IdeGuiToolError("input_busy","正在执行输入或观察回图","等待当前 ide_input 完成");
        if(cancelled.getAsBoolean())throw new IdeGuiToolError("input_cancelled","Agent 已停止","恢复会话后重新截图");
        if(closed||!active||!request.equals(expected)||display==null||graphics==null||!bound||!IdeLinuxSession.owns(request))throw new IdeGuiToolError("run_unavailable","当前图形运行不可操作","先 ide_status / ide_logs 检查运行");
        if(frameOwner!=owner||frameId==null||!frameId.equals(args.optString("frame_id"))||lastFrame==null)throw new IdeGuiToolError("stale_frame","截图已失效或已消费","先 ide_screenshot，再按新图坐标操作");
        String invalid=lastFrame.invalidReason();
        if(invalid!=null)throw new IdeGuiToolError(invalid,"截图已失效："+invalid,"先 ide_screenshot 重新观察，不沿用旧坐标");
        IdeGuiInput.Command command;
        try {command=IdeGuiInput.parse(args,lastFrame.geometry,frameWidth,frameHeight);}
        catch(Exception bad){throw new IdeGuiToolError("invalid_input",String.valueOf(bad.getMessage()),"按当前截图及动作 schema 修正参数");}
        com.termux.x11.X11Automation lease;
        try {lease=display.beginAutomation(lastFrame);}
        catch(IllegalStateException busy){throw new IdeGuiToolError("input_busy",busy.getMessage(),"等人工或自动输入结束后重新截图");}
        int edge=frameEdge;String baseline=frameDigest,inputFrameId=frameId;
        observingInput=true;
        frameId=null;lastFrame=null;frameOwner=null;
        IdeGuiInput.Sink sink=new IdeGuiInput.Sink(){
            public boolean valid(){return !closed&&active&&IdeLinuxSession.owns(request)&&lease.valid();}
            public void move(float x,float y){lease.move(x,y);}public void button(int b,boolean down){lease.button(b,down);}
            public void scroll(float dx,float dy){lease.scroll(dx,dy);}public void touch(int a,int x,int y){lease.touch(a,x,y);}
            public void text(String text){lease.text(text);}public void key(int key,boolean down){lease.key(key,down);}
            public void close(){lease.close();}
        };
        return IdeGuiInput.run(new Handler(Looper.getMainLooper()),command,sink,cancelled)
            .thenCompose(action->{
                try {action.put("project",project).put("request",request).put("input_frame_id",inputFrameId);}
                catch(org.json.JSONException impossible){throw new CompletionException(impossible);}
                return IdeGuiObservation.after(handler,action,baseline,
                    ()->screenshot(expected,edge,owner,cancelled,true),cancelled);
            })
            .whenComplete((value,error)->{observingInput=false;if(error!=null||value.has("screenshot_error")){frameId=null;lastFrame=null;frameOwner=null;}});
    }
    CompletableFuture<org.json.JSONObject> recoverInput(IdeGuiToolError refusal,String expected,Object owner,java.util.function.BooleanSupplier cancelled) {
        CompletableFuture<org.json.JSONObject> result=new CompletableFuture<>();
        final org.json.JSONObject rejected;
        try {rejected=refusal.rejected();}catch(org.json.JSONException error){result.completeExceptionally(error);return result;}
        if(cancelled.getAsBoolean()||observingInput||closed) {result.complete(rejected);return result;}
        screenshot(expected,0,owner,cancelled).whenComplete((image,error)->{
            try {
                if(image!=null&&!cancelled.getAsBoolean()) {
                    java.util.Iterator<String> keys=image.keys();while(keys.hasNext()){String key=keys.next();rejected.put(key,image.get(key));}
                }else if(error!=null)rejected.put("screenshot_error",String.valueOf(IdeGuiToolError.cause(error).getMessage()));
                result.complete(rejected);
            }catch(Exception failed){result.completeExceptionally(failed);}
        });
        return result;
    }
    boolean isRunning() { return initializing || active; }
    void show(boolean shown) {
        if(visible==shown&&getVisibility()==(shown?VISIBLE:GONE))return;
        visible=shown;setVisibility(shown?VISIBLE:GONE);
        if(shown){attachConsole();if(display!=null&&bound){display.setPresentationVisible(true);display.onHostResume();}}
        else {if(consoleSession!=null)consoleSession.detach(consoleChanged);if(terminal!=null)terminal.clearFocus();if(display!=null){display.onHostPause();display.setPresentationVisible(false);}}
    }
    void windowFocus(boolean focus) { if(display!=null&&bound)display.onHostWindowFocusChanged(focus&&visible); }
    void activityResult(int code,int result,Intent data) { if(display!=null&&bound)display.onHostActivityResult(code,result,data); }
    Rect inputAnchor(View focus) {
        if(graphics==null||display==null||focus!=display.inputView())return null;
        Rect rect=graphics.inputAnchor();if(rect==null)return null;
        int[] parent=new int[2],child=new int[2];graphics.getLocationOnScreen(parent);focus.getLocationOnScreen(child);
        rect.offset(parent[0]-child[0],parent[1]-child[1]);return rect;
    }
    private void poll() {
        if(closed)return;
        io.execute(()-> {
            try {
                Properties state=new IdeJobStore(getContext()).read();
                boolean matching=request.equals(state.getProperty("linuxRequest"));
                java.io.File job=matching&&state.containsKey("id")?new IdeJobStore(getContext()).directory(state.getProperty("id")):null;
                String geometry=!isConsole()&&job!=null?IdeLinuxWindow.read(job):null;
                String consoleOutput=isConsole()&&job!=null&&!IdeJobStore.active(state)?IdeLinuxConsole.read(job):"";
                boolean cleaning=job!=null&&new java.io.File(job,"supervisor.phase").isFile()
                    &&!new java.io.File(job,"supervisor.result").isFile();
                handler.post(()-> {
                    if(closed)return;
                    if(request.equals(state.getProperty("linuxRequest"))) {
                        updateGeometry(geometry);
                        title.setText(project+" · "+state.getProperty("linuxTarget",target==null?getString(R.string.ide_linux_run):target));
                        active=IdeJobStore.active(state);
                        String message=state.getProperty("message","");
                        status.setText(active?getString(R.string.ide_linux_starting):state.getProperty("state","")+" · "+message);
                        if(active&&"running".equals(state.getProperty("linuxPhase")))status.setText(R.string.ide_linux_running);
                        IdeDebugSession debug=IdeDebugSession.current();
                        if(active&&debug!=null&&request.equals(debug.request))status.setText(getString(R.string.ide_debug_phase,debug.snapshot().phase));
                        if(active&&stopRequested)status.setText(R.string.ide_linux_stopping);
                        if(active&&cleaning)status.setText(R.string.ide_linux_cleaning);
                        if(isConsole()) {
                            attachConsole();
                            if(consoleSession==null&&!active&&!consoleOutput.isEmpty())showConsoleResult(consoleOutput);
                            String exit=state.getProperty("exit");
                            if(!active&&exit!=null&&!"cancelled".equals(state.getProperty("state")))try {status.setText(getString(R.string.ide_linux_exit_code,Integer.parseInt(exit)));}catch(NumberFormatException ignored){ }
                        }
                        if(!active){unbindDisplay();stopRequested=false;}
                        presentation.observe(state, geometry != null, present);
                        refreshStop();
                    } else {
                        // A superseded receipt has no authority to keep polling or change the workspace.
                        if (presentation.job() != null || submitted && dispatchTime == 0) {
                            active=false;presentation.abandon();unbindDisplay();refreshStop();return;
                        }
                        String rejection=getSharedPreferences("ide_linux_requests",0).getString("error:"+request,null);
                        if(rejection!=null || dispatchTime>0 && SystemClock.elapsedRealtime()-dispatchTime>10000) {
                            active=false;unbindDisplay();refreshStop();IdeLinuxSession.release(request);
                            status.setText(rejection==null?getString(R.string.ide_linux_not_started):rejection);
                            return;
                        }
                    }
                    if(active || !presentation.consumed())handler.postDelayed(poll,500);
                });
            }catch(Exception error){handler.post(()->{if(!closed){status.setText(error.getMessage());handler.postDelayed(poll,1000);}});}
        });
    }
    boolean isConsole(){return IdeLinuxRunMode.CONSOLE.equals(runMode);}
    private void showConsoleResult(String output) {
        if(consoleSession!=null)consoleSession.detach(consoleChanged);
        if(terminal!=null&&terminal.hasFocus()){host.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(terminal.getWindowToken(),0);terminal.clearFocus();}
        terminal=null;consoleSession=null;
        if(consoleHost==null)return;
        consoleHost.removeAllViews();
        if(consolePlaceholder.getParent()!=null)((ViewGroup)consolePlaceholder.getParent()).removeView(consolePlaceholder);
        consolePlaceholder.setText(output);
        ScrollView scroll=new ScrollView(getContext());scroll.addView(consolePlaceholder);consoleHost.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
    }
    private void attachConsole() {
        if(!isConsole()||closed||!visible)return;
        IdeLinuxConsole.Session session=IdeLinuxConsole.find(request);
        if(session==null)return;
        if(session.result!=null){showConsoleResult(session.result.output);return;}
        if(consoleSession!=session) {
            if(consoleSession!=null)consoleSession.detach(consoleChanged);
            consoleSession=session;
            terminal=new TerminalView(getContext(),null);terminal.setFocusableInTouchMode(true);
            terminal.setTextSize(Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,13,getResources().getDisplayMetrics())));
            UiTerminalTheme.apply(terminal);
            terminal.setTerminalViewClient(new TermuxTerminalViewClientBase() {
                @Override public boolean onCodePoint(int point, boolean control, com.termux.terminal.TerminalSession session) {
                    IdeKeyboard.input(terminal); return false;
                }
                @Override public boolean onKeyDown(int code, android.view.KeyEvent event, com.termux.terminal.TerminalSession session) {
                    if (!event.isSystem() && !(event.isShiftPressed() && (code == android.view.KeyEvent.KEYCODE_PAGE_UP || code == android.view.KeyEvent.KEYCODE_PAGE_DOWN))) IdeKeyboard.input(terminal);
                    return false;
                }
                @Override public void onSingleTapUp(MotionEvent event) {
                    IdeKeyboard.show(terminal);
                }
            });
            consoleHost.removeAllViews();consoleHost.addView(terminal,new FrameLayout.LayoutParams(-1,-1));
            terminal.attachSession(session.terminal);
        }
        session.attach(consoleChanged);
    }
    private String getString(int resource, Object... args) { return host.getString(resource,args); }
    private SharedPreferences getSharedPreferences(String name,int mode) {return host.getSharedPreferences(name,mode);}
    private Context getApplicationContext() {return getContext().getApplicationContext();}
    @Override public void close() {
        closed=true;if(consoleSession!=null)consoleSession.detach(consoleChanged);
        if(terminal!=null)terminal.clearFocus();
        if(!submitted)IdeLinuxSession.release(request);handler.removeCallbacksAndMessages(null);unbindDisplay();io.shutdownNow();
        lastFrame=null;frameId=null;frameOwner=null;
        for(CompletableFuture<org.json.JSONObject> capture:new ArrayList<>(captures))capture.completeExceptionally(new java.io.IOException("运行窗口已关闭"));
        encoder.shutdown();
        removeAllViews();
    }
}
