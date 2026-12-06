package com.termux.ui.activity;

import android.content.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.activity.OnBackPressedCallback;
import com.termux.ui.R;
import com.termux.ui.ide.*;
import com.termux.x11.X11SessionView;
import java.util.*;
import java.util.concurrent.*;

/** A reattachable display; only the foreground task owns the program, not this Activity. */
public final class IdeLinuxRunActivity extends AppCompatActivity {
    private static final String SAVED_REQUEST = "ide.linux.run.request";
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newSingleThreadExecutor();
    private X11SessionView display;
    private TextView status;
    private String project,target,request;
    private Bundle pendingLaunch;
    private boolean active,submitted,closed;
    private long dispatchTime;
    private final Runnable poll=this::poll;
    public static void open(Context context,String project,String target) throws Exception {
        Properties state=new IdeJobStore(context).read();
        String request=UUID.randomUUID().toString();
        if (IdeJobStore.active(state)) {
            if (!"linux".equals(state.getProperty("operation")) || !"run".equals(state.getProperty("linuxAction"))
                    || !project.equals(state.getProperty("project")))
                throw new java.io.IOException(context.getString(R.string.ide_already_running));
            request=state.getProperty("linuxRequest");
        }
        context.startActivity(new Intent(context,IdeLinuxRunActivity.class).putExtra("project",project)
            .putExtra("target",target).putExtra("request",request)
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
        if (project==null || request==null || !request.matches("[0-9a-f-]{36}")) { finish(); return; }
        submitted=getSharedPreferences("ide_linux_requests",0).getBoolean(request,false);
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);
        LinearLayout controls=new LinearLayout(this);
        Button back=new Button(this);back.setText(R.string.ide_linux_back);back.setOnClickListener(v->backToIde());controls.addView(back);
        Button stop=new Button(this);stop.setText(R.string.ide_linux_stop);stop.setOnClickListener(v->IdeBuildService.stopLinux(this,request));controls.addView(stop);
        root.addView(controls);
        status=new TextView(this);status.setText(R.string.ide_linux_starting);root.addView(status);
        display=new X11SessionView(this);root.addView(display,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);
        getOnBackPressedDispatcher().addCallback(this,new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (!active) {backToIde();return;}
                new FrostedDialogBuilder(IdeLinuxRunActivity.this,R.style.ThemeOverlay_TermuxLocalGames_Dialog)
                    .setTitle(R.string.ide_linux_close_title).setMessage(R.string.ide_linux_close_message)
                    .setPositiveButton(R.string.ide_linux_back,(d,w)->backToIde())
                    .setNeutralButton(R.string.ide_linux_stop,(d,w)->IdeBuildService.stopLinux(IdeLinuxRunActivity.this,request))
                    .setNegativeButton(android.R.string.cancel,null).show();
            }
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
                    handler.post(()-> {status.setText(R.string.ide_linux_finished);poll();});return;
                }
                if (mode==IdeLinuxRunRequest.Mode.BUSY) throw new java.io.IOException(getString(R.string.ide_already_running));
                IdeLinuxSession.acquire(this,request);leased=true;
                handler.post(()-> {
                    if (closed) {if(!submitted)IdeLinuxSession.release(request);return;}
                    try {
                        display.bind(this,"1280x720",60,new X11SessionView.Listener() {
                            @Override public void onExitRequested(){getOnBackPressedDispatcher().onBackPressed();}
                        });
                        display.onHostResume();
                        if (!attach) {
                            boolean claimed=receipt.claim();
                            submitted=true;
                            if (claimed) {
                                dispatchTime=SystemClock.elapsedRealtime();
                                IdeBuildService.startLinux(this,project,"run",target,request);
                            }
                        }
                        active=true;poll();
                    } catch(Exception error) {if(!attach)IdeLinuxSession.release(request);status.setText(error.getMessage());}
                });
            }catch(Exception error){if(leased)IdeLinuxSession.release(request);handler.post(()->status.setText(error.getMessage()));}
        });
    }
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
        saved.putBundle(SAVED_REQUEST,pendingLaunch==null?launch:pendingLaunch);
        super.onSaveInstanceState(saved);
    }
    private void poll() {
        if(closed)return;
        io.execute(()-> {
            try {
                Properties state=new IdeJobStore(this).read();
                String log=new IdeJobStore(this).log(state);
                handler.post(()-> {
                    if(closed)return;
                    if(request.equals(state.getProperty("linuxRequest"))) {
                        active=IdeJobStore.active(state);
                        String message=state.getProperty("message","");
                        status.setText(active?getString(R.string.ide_linux_starting):state.getProperty("state","")+" · "+message);
                        if(active&&"running".equals(state.getProperty("linuxPhase")))status.setText(project+" · "+state.getProperty("linuxTarget","")+" · Run");
                        if(!active)display.unbind();
                        if(!active&&!message.isEmpty()) status.setText(message+"\n"+log.substring(Math.max(0,log.length()-1600)));
                    } else {
                        String rejection=getSharedPreferences("ide_linux_requests",0).getString("error:"+request,null);
                        if(rejection!=null || dispatchTime>0 && SystemClock.elapsedRealtime()-dispatchTime>10000) {
                            active=false;display.unbind();IdeLinuxSession.release(request);
                            status.setText(rejection==null?getString(R.string.ide_linux_not_started):rejection);
                            return;
                        }
                    }
                    if(active)handler.postDelayed(poll,1000);
                });
            }catch(Exception error){handler.post(()->{if(!closed){status.setText(error.getMessage());handler.postDelayed(poll,1000);}});}
        });
    }
    private void backToIde() {
        startActivity(new Intent(this,IdeActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT|Intent.FLAG_ACTIVITY_SINGLE_TOP));
        if(!active)finish();
    }
    @Override protected void onResume(){super.onResume();if(display!=null)display.onHostResume();}
    @Override protected void onPause(){if(display!=null)display.onHostPause();super.onPause();}
    @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(display!=null)display.onHostWindowFocusChanged(focus);}
    @Override protected void onActivityResult(int code,int result,@Nullable Intent intent){super.onActivityResult(code,result,intent);if(display!=null)display.onHostActivityResult(code,result,intent);}
    @Override protected void onDestroy(){closed=true;if(!submitted)IdeLinuxSession.release(request);handler.removeCallbacksAndMessages(null);if(display!=null)display.unbind();io.shutdownNow();super.onDestroy();}
}
