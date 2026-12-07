package com.termux.ui.activity;

import android.content.*;
import android.os.*;
import android.graphics.Rect;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.activity.OnBackPressedCallback;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.content.ContextCompat;
import com.termux.ui.R;
import com.termux.ui.ide.*;
import com.termux.x11.X11SessionView;
import com.termux.view.TerminalView;
import com.termux.ui.platform.UiTerminalTheme;
import com.termux.shared.termux.terminal.TermuxTerminalViewClientBase;
import android.util.TypedValue;
import android.view.inputmethod.InputMethodManager;
import java.util.*;
import java.util.concurrent.*;

/** A reattachable display; only the foreground task owns the program, not this Activity. */
@androidx.annotation.RequiresApi(26)
public final class IdeLinuxRunActivity extends AppCompatActivity {
    private static final String SAVED_REQUEST = "ide.linux.run.request";
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private X11SessionView display;
    private TerminalView terminal;
    private FrameLayout consoleHost;
    private TextView consolePlaceholder;
    private IdeLinuxConsole.Session consoleSession;
    private String runMode=IdeLinuxRunMode.GRAPHICS;
    private TextView status;
    private TextView title;
    private Button stop;
    private LinearLayout root;
    private String displaySize = IdeLinuxWindow.DEFAULT_SIZE, latestLog = "";
    private WindowInsetsCompat windowInsets;
    private boolean bound, stopRequested, initializing=true;
    private String project,target,request;
    private Bundle pendingLaunch;
    private boolean active,submitted,closed;
    private boolean debugging;
    private final Runnable consoleChanged=()-> {
        if(closed)return;
        if(consoleSession!=null&&consoleSession.result!=null)showConsoleResult(consoleSession.result.output);
        else if(terminal!=null){terminal.onScreenUpdated(!terminal.isShown());terminal.invalidate();}
    };
    private long dispatchTime;
    private final Runnable poll=this::poll;
    public static void open(Context context,String project,String target) throws Exception {
        open(context,project,target,false);
    }
    public static void debug(Context context,String project,String target) throws Exception {
        open(context,project,target,true);
    }
    private static void open(Context context,String project,String target,boolean debug) throws Exception {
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
        context.startActivity(new Intent(context,IdeLinuxRunActivity.class).putExtra("project",project)
            .putExtra("target",target).putExtra("request",request).putExtra("linuxRunMode",IdeLinuxRunMode.require(mode)).putExtra("debug",debug)
            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT|Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }
    @Override protected void onCreate(@Nullable Bundle saved) {
        super.onCreate(saved);
        // The X11 connector replaces the Activity Intent with its binder connection Intent.
        // Keep our launch identity separately so configuration changes can reattach safely.
        Bundle launch=saved==null?null:saved.getBundle(SAVED_REQUEST);
        if (launch==null && isRunIntent(getIntent())) launch=getIntent().getExtras();
        project=launch==null?null:launch.getString("project");
        target=launch==null?null:launch.getString("target");
        request=launch==null?null:launch.getString("request");
        debugging=launch!=null&&launch.getBoolean("debug",false);
        if (project==null || request==null || !request.matches("[0-9a-f-]{36}")) { finish(); return; }
        try {runMode=IdeLinuxRunMode.require(launch.getString("linuxRunMode",IdeLinuxRunMode.GRAPHICS));}
        catch(Exception invalid){finish();return;}
        String savedSize=launch.getString("displaySize");
        if(IdeLinuxWindow.parse(savedSize)!=null)displaySize=savedSize;
        submitted=getSharedPreferences("ide_linux_requests",0).getBoolean(request,false);
        createWindow();
        getOnBackPressedDispatcher().addCallback(this,new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() { backToIde(); }
        });
        io.execute(()-> {
            boolean leased=false;
            try {
                IdeBuildService.recover(getApplicationContext());
                Properties state=new IdeJobStore(this).read();
                IdeLinuxRunRequest receipt=new IdeLinuxRunRequest(getSharedPreferences("ide_linux_requests",0),request);
                IdeLinuxRunRequest.Mode mode=receipt.mode(state,project);
                boolean attach=mode==IdeLinuxRunRequest.Mode.ATTACH;
                if (mode==IdeLinuxRunRequest.Mode.FINISHED) {
                    handler.post(()-> {if(!closed){initializing=false;status.setText(R.string.ide_linux_finished);poll();}});return;
                }
                if (mode==IdeLinuxRunRequest.Mode.BUSY) throw new java.io.IOException(getString(R.string.ide_already_running));
                if(!isConsole()){IdeLinuxSession.acquire(this,request);leased=true;}
                String attachedSize=attach&&!isConsole()?IdeLinuxWindow.read(new IdeJobStore(this).directory(state.getProperty("id"))):null;
                handler.post(()-> {
                    if (closed) {if(!submitted)IdeLinuxSession.release(request);return;}
                    try {
                        updateGeometry(attachedSize);
                        if(!isConsole()) {
                        display.bind(this,displaySize,60,new X11SessionView.Listener() {
                            @Override public void onExitRequested(){getOnBackPressedDispatcher().onBackPressed();}
                        });
                        bound=true;
                        display.onHostResume();
                        }
                        if (!attach) {
                            boolean claimed=receipt.claim();
                            submitted=true;
                            if (claimed) {
                                dispatchTime=SystemClock.elapsedRealtime();
                                if(isConsole())IdeBuildService.startLinux(this,project,debugging?"debug":"run",target,request,runMode);
                                else IdeBuildService.startLinux(this,project,debugging?"debug":"run",target,request);
                            }
                        }
                        initializing=false;active=true;refreshStop();poll();
                    } catch(Exception error) {if(!attach)IdeLinuxSession.release(request);showError(error);}
                });
            }catch(Exception error){if(leased)IdeLinuxSession.release(request);handler.post(()->{if(!closed)showError(error);});}
        });
    }

    private void createWindow() {
        setFinishOnTouchOutside(false);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);
        getWindow().setBackgroundDrawableResource(R.drawable.local_games_bg_dialog);
        root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(4),dp(4),dp(4),dp(4));
        LinearLayout controls=new LinearLayout(this);controls.setGravity(Gravity.CENTER_VERTICAL);
        title=new TextView(this);title.setText(project+" · "+(target==null?getString(R.string.ide_linux_run):target));
        title.setTextColor(ContextCompat.getColor(this,R.color.local_games_on_surface));
        title.setTextSize(14);title.setSingleLine();title.setEllipsize(TextUtils.TruncateAt.END);title.setPadding(dp(8),0,dp(4),0);
        controls.addView(title,new LinearLayout.LayoutParams(0,-1,1));title.setGravity(Gravity.CENTER_VERTICAL);
        Button hide=IdeWorkspaceToolbar.iconButton(this,R.string.ide_linux_hide,R.drawable.ide_ic_minimize);
        hide.setOnClickListener(v->backToIde());controls.addView(hide,new LinearLayout.LayoutParams(dp(48),dp(48)));
        stop=IdeWorkspaceToolbar.iconButton(this,R.string.ide_linux_stop,R.drawable.ide_ic_close);
        stop.setOnClickListener(v->{stopRequested=true;refreshStop();status.setText(R.string.ide_linux_stopping);IdeBuildService.stopLinux(this,request);});
        controls.addView(stop,new LinearLayout.LayoutParams(dp(48),dp(48)));
        Button more=IdeWorkspaceToolbar.iconButton(this,R.string.ide_more,R.drawable.local_games_ic_overflow);
        more.setOnClickListener(this::showMenu);controls.addView(more,new LinearLayout.LayoutParams(dp(48),dp(48)));
        root.addView(controls,new LinearLayout.LayoutParams(-1,dp(48)));
        status=new TextView(this);status.setText(R.string.ide_linux_starting);status.setTextSize(12);
        status.setTextColor(ContextCompat.getColor(this,R.color.local_games_on_surface_secondary));
        status.setPadding(dp(8),0,dp(8),0);status.setGravity(Gravity.CENTER_VERTICAL);status.setSingleLine();status.setEllipsize(TextUtils.TruncateAt.END);
        status.setOnClickListener(v->showLog());root.addView(status,new LinearLayout.LayoutParams(-1,dp(28)));
        if(isConsole()) {
            consoleHost=new FrameLayout(this);consoleHost.setBackgroundResource(R.color.local_games_terminal_background);
            consolePlaceholder=new TextView(this);consolePlaceholder.setText(R.string.ide_linux_console_wait);
            consolePlaceholder.setTextColor(ContextCompat.getColor(this,R.color.local_games_on_surface));
            consolePlaceholder.setPadding(dp(12),dp(12),dp(12),dp(12));consolePlaceholder.setTextIsSelectable(true);
            ScrollView scroll=new ScrollView(this);scroll.addView(consolePlaceholder);consoleHost.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
            root.addView(consoleHost,new LinearLayout.LayoutParams(-1,0,1));
        } else {
            display=new X11SessionView(this);display.setManageHostWindow(false);
            root.addView(display,new LinearLayout.LayoutParams(-1,0,1));
        }
        setContentView(root);
        ViewCompat.setOnApplyWindowInsetsListener(root,(view,insets)->{windowInsets=insets;resizeWindow();return insets;});
        refreshStop();resizeWindow();
        root.post(()->{if(!closed){ViewCompat.requestApplyInsets(root);resizeWindow();}});
    }

    private void showMenu(View anchor) {
        PopupMenu menu=new PopupMenu(this,anchor);
        menu.getMenu().add(R.string.ide_linux_keyboard).setEnabled(isConsole()?terminal!=null:active&&bound)
            .setOnMenuItemClickListener(item->{
                if(isConsole()){terminal.requestFocus();getSystemService(InputMethodManager.class).showSoftInput(terminal,InputMethodManager.SHOW_IMPLICIT);}
                else display.toggleKeyboard();return true;
            });
        if(isConsole())menu.getMenu().add(R.string.ide_linux_interrupt).setEnabled(active&&consoleSession!=null&&consoleSession.terminal!=null)
            .setOnMenuItemClickListener(item->{if(consoleSession!=null&&consoleSession.terminal!=null)consoleSession.terminal.writeCodePoint(false,3);return true;});
        menu.getMenu().add(R.string.ide_linux_task_log).setOnMenuItemClickListener(item->{showLog();return true;});
        menu.show();
    }

    private void showLog() {
        TextView text=new TextView(this);text.setTextIsSelectable(true);text.setText(latestLog.isEmpty()?status.getText():latestLog);
        text.setPadding(dp(16),dp(8),dp(16),dp(8));
        ScrollView scroll=new ScrollView(this);scroll.addView(text);
        new FrostedDialogBuilder(this,R.style.ThemeOverlay_TermuxLocalGames_Dialog)
            .setTitle(R.string.ide_linux_task_log).setView(scroll).setPositiveButton(android.R.string.ok,null).show();
    }

    private void refreshStop() {
        stop.setEnabled(active&&!stopRequested);stop.setAlpha(stop.isEnabled()?1f:0.4f);
    }

    private void showError(Exception error) {
        initializing=false;active=false;refreshStop();status.setText(error.getMessage()==null?error.getClass().getSimpleName():error.getMessage());
        latestLog=status.getText().toString();unbindDisplay();
    }

    private void unbindDisplay() { bound=false;if(display!=null)display.unbind(); }

    private void resizeWindow() {
        if(root==null)return;
        Rect bounds=new Rect(0,0,getResources().getDisplayMetrics().widthPixels,getResources().getDisplayMetrics().heightPixels);
        Insets bars=Insets.NONE,ime=Insets.NONE;
        if(Build.VERSION.SDK_INT>=30) {
            WindowMetrics metrics=getWindowManager().getCurrentWindowMetrics();bounds=metrics.getBounds();
            android.graphics.Insets safe=metrics.getWindowInsets().getInsetsIgnoringVisibility(
                android.view.WindowInsets.Type.systemBars()|android.view.WindowInsets.Type.displayCutout());
            bars=Insets.of(safe.left,safe.top,safe.right,safe.bottom);
            android.graphics.Insets keyboard=metrics.getWindowInsets().getInsets(android.view.WindowInsets.Type.ime());
            ime=Insets.of(keyboard.left,keyboard.top,keyboard.right,keyboard.bottom);
        }
        if(windowInsets!=null) {
            if(Build.VERSION.SDK_INT<30)bars=windowInsets.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout());
            Insets localIme=windowInsets.getInsets(WindowInsetsCompat.Type.ime());
            ime=Insets.of(Math.max(ime.left,localIme.left),Math.max(ime.top,localIme.top),
                Math.max(ime.right,localIme.right),Math.max(ime.bottom,localIme.bottom));
        }
        int margin=dp(16),chrome=dp(84);
        int availableWidth=Math.max(1,bounds.width()-bars.left-bars.right-margin*2-dp(8));
        int availableHeight=Math.max(1,bounds.height()-bars.top-Math.max(bars.bottom,ime.bottom)-margin*2-chrome);
        int[] size=isConsole()?new int[]{720,420}:IdeLinuxWindow.parse(displaySize);
        int[] fitted=IdeLinuxWindow.fit(dp(size[0]),dp(size[1]),availableWidth,availableHeight);
        int width=Math.min(availableWidth,Math.max(dp(280),fitted[0]))+dp(8),height=fitted[1]+chrome;
        WindowManager.LayoutParams params=getWindow().getAttributes();
        int y=-Math.max(0,ime.bottom-bars.bottom)/2;
        if(params.width!=width||params.height!=height||params.y!=y) {
            params.width=width;params.height=height;params.gravity=Gravity.CENTER;params.y=y;getWindow().setAttributes(params);
        }
    }

    private void updateGeometry(String size) {
        if(isConsole()||size==null||size.equals(displaySize))return;
        displaySize=size;resizeWindow();
        if(bound)display.bind(this,displaySize,60,new X11SessionView.Listener() {
            @Override public void onExitRequested(){getOnBackPressedDispatcher().onBackPressed();}
        });
    }

    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (isRunIntent(intent) && !Objects.equals(request,intent.getStringExtra("request"))) {
            pendingLaunch=new Bundle(intent.getExtras());setIntent(intent);recreate();
        }
    }
    private static boolean isRunIntent(Intent intent) {
        String request=intent==null?null:intent.getStringExtra("request");
        return intent!=null && intent.getStringExtra("project")!=null && request!=null && request.matches("[0-9a-f-]{36}");
    }
    @Override protected void onSaveInstanceState(Bundle saved) {
        Bundle launch=new Bundle();
        launch.putString("project",project);launch.putString("target",target);launch.putString("request",request);
        launch.putString("displaySize",displaySize);launch.putString("linuxRunMode",runMode);
        launch.putBoolean("debug",debugging);
        saved.putBundle(SAVED_REQUEST,pendingLaunch==null?launch:pendingLaunch);
        super.onSaveInstanceState(saved);
    }
    private void poll() {
        if(closed)return;
        io.execute(()-> {
            try {
                Properties state=new IdeJobStore(this).read();
                boolean matching=request.equals(state.getProperty("linuxRequest"));
                String log=matching?new IdeJobStore(this).log(state):"";
                java.io.File job=matching&&state.containsKey("id")?new IdeJobStore(this).directory(state.getProperty("id")):null;
                String geometry=!isConsole()&&job!=null?IdeLinuxWindow.read(job):null;
                String consoleOutput=isConsole()&&job!=null&&!IdeJobStore.active(state)?IdeLinuxConsole.read(job):"";
                boolean cleaning=job!=null&&new java.io.File(job,"supervisor.phase").isFile()
                    &&!new java.io.File(job,"supervisor.result").isFile();
                handler.post(()-> {
                    if(closed)return;
                    if(request.equals(state.getProperty("linuxRequest"))) {
                        latestLog=log;updateGeometry(geometry);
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
                        refreshStop();
                    } else {
                        String rejection=getSharedPreferences("ide_linux_requests",0).getString("error:"+request,null);
                        if(rejection!=null || dispatchTime>0 && SystemClock.elapsedRealtime()-dispatchTime>10000) {
                            active=false;unbindDisplay();refreshStop();IdeLinuxSession.release(request);
                            status.setText(rejection==null?getString(R.string.ide_linux_not_started):rejection);
                            return;
                        }
                    }
                    if(active)handler.postDelayed(poll,500);
                });
            }catch(Exception error){handler.post(()->{if(!closed){status.setText(error.getMessage());handler.postDelayed(poll,1000);}});}
        });
    }
    private boolean isConsole(){return IdeLinuxRunMode.CONSOLE.equals(runMode);}
    private void showConsoleResult(String output) {
        if(consoleSession!=null)consoleSession.detach(consoleChanged);
        if(terminal!=null){getSystemService(InputMethodManager.class).hideSoftInputFromWindow(terminal.getWindowToken(),0);terminal.clearFocus();}
        terminal=null;consoleSession=null;
        if(consoleHost==null)return;
        consoleHost.removeAllViews();
        if(consolePlaceholder.getParent()!=null)((ViewGroup)consolePlaceholder.getParent()).removeView(consolePlaceholder);
        consolePlaceholder.setText(output);
        ScrollView scroll=new ScrollView(this);scroll.addView(consolePlaceholder);consoleHost.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
    }
    private void attachConsole() {
        if(!isConsole()||closed)return;
        IdeLinuxConsole.Session session=IdeLinuxConsole.find(request);
        if(session==null)return;
        if(session.result!=null){showConsoleResult(session.result.output);return;}
        if(consoleSession!=session) {
            if(consoleSession!=null)consoleSession.detach(consoleChanged);
            consoleSession=session;
            terminal=new TerminalView(this,null);terminal.setFocusableInTouchMode(true);
            terminal.setTextSize(Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,13,getResources().getDisplayMetrics())));
            UiTerminalTheme.apply(terminal);
            terminal.setTerminalViewClient(new TermuxTerminalViewClientBase() {
                @Override public void onSingleTapUp(MotionEvent event) {
                    terminal.requestFocus();getSystemService(InputMethodManager.class).showSoftInput(terminal,InputMethodManager.SHOW_IMPLICIT);
                }
            });
            consoleHost.removeAllViews();consoleHost.addView(terminal,new FrameLayout.LayoutParams(-1,-1));
            terminal.attachSession(session.terminal);
        }
        session.attach(consoleChanged);
    }
    private void backToIde() {
        startActivity(new Intent(this,IdeActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT|Intent.FLAG_ACTIVITY_SINGLE_TOP));
        if(!active&&!initializing)finish();
    }
    @Override protected void onResume(){super.onResume();if(display!=null)display.onHostResume();attachConsole();resizeWindow();}
    @Override protected void onPause(){if(consoleSession!=null)consoleSession.detach(consoleChanged);if(display!=null)display.onHostPause();super.onPause();}
    @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(display!=null)display.onHostWindowFocusChanged(focus);}
    @Override protected void onActivityResult(int code,int result,@Nullable Intent intent){super.onActivityResult(code,result,intent);if(display!=null)display.onHostActivityResult(code,result,intent);}
    @Override protected void onDestroy(){closed=true;if(consoleSession!=null)consoleSession.detach(consoleChanged);if(!submitted)IdeLinuxSession.release(request);handler.removeCallbacksAndMessages(null);unbindDisplay();io.shutdownNow();super.onDestroy();}
}
