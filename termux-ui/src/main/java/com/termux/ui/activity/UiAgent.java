package com.termux.ui.activity;

import android.app.*;
import android.content.*;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import androidx.activity.*;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import com.termux.ui.R;
import com.termux.ui.agent.UiAgentTarget;
import com.termux.ui.ide.agent.*;
import com.termux.ui.platform.UiThemePreference;
import org.json.JSONObject;
import java.io.File;
import java.lang.ref.WeakReference;
import java.util.*;

/** App-local floating assistant. No SYSTEM_ALERT_WINDOW permission or cross-app capture. */
public final class UiAgent implements Application.ActivityLifecycleCallbacks,SharedPreferences.OnSharedPreferenceChangeListener {
    private static UiAgent instance;
    public static final String PREFERENCES="termux_ui_agent";
    private final Application app;
    private final SharedPreferences prefs;
    private final Handler main=new Handler(Looper.getMainLooper());
    private WeakReference<Activity> current=new WeakReference<>(null);
    private Overlay overlay;
    private IdeAgentClient client;
    private UiAgentTools tools;
    private UiAgentScope scope;
    private File storeRoot;
    private final Runnable reap=new Runnable(){public void run(){if(client!=null&&(overlay==null||overlay.panel==null)){boolean attaching=false;try{IdeAgentAttachments.Draft draft=IdeAgentAttachments.draft(client.transcriptDirectory());attaching=draft.returning||draft.busy||draft.pdf!=null;}catch(Exception ignored){}if(client.running||attaching)main.postDelayed(this,30000);else{client.close();client=null;}}}};
    private UiAgent(Application app){this.app=app;storeRoot=new File(app.getNoBackupFilesDir(),"ui-agent");prefs=app.getSharedPreferences(PREFERENCES,0);prefs.registerOnSharedPreferenceChangeListener(this);app.registerActivityLifecycleCallbacks(this);}
    public static synchronized void install(Application app){if(instance==null&&Build.VERSION.SDK_INT>=26)instance=new UiAgent(app);}
    public static boolean dismiss(Activity activity){if(instance==null||instance.overlay==null||instance.overlay.activity!=activity||instance.overlay.card==null)return false;instance.overlay.minimize();return true;}
    public static boolean dispatchBack(Activity activity,KeyEvent event){if(event.getKeyCode()!=KeyEvent.KEYCODE_BACK||instance==null||instance.overlay==null||instance.overlay.activity!=activity||instance.overlay.card==null)return false;if(event.getAction()==KeyEvent.ACTION_UP&&!event.isCanceled())dismiss(activity);return true;}
    public static boolean enabled(Context context){return Build.VERSION.SDK_INT>=26&&context.getSharedPreferences(PREFERENCES,0).getBoolean("enabled",false);}
    public static void setEnabled(Context context,boolean enabled){context.getSharedPreferences(PREFERENCES,0).edit().putBoolean("enabled",enabled).apply();}
    static Activity foreground(){return instance==null?null:instance.current.get();}
    static boolean isCurrent(Activity activity){return instance!=null&&instance.current.get()==activity&&!activity.isFinishing()&&!activity.isDestroyed();}
    static JSONObject scene(Activity activity)throws Exception{
        JSONObject value=activity instanceof UiAgentTarget?((UiAgentTarget)activity).agentContext():new JSONObject().put("kind",activity.getClass().getSimpleName()).put("target_id","page:"+activity.getClass().getName()+":"+System.identityHashCode(activity));
        if(!value.has("target_id")||value.optString("target_id").isEmpty())throw new IllegalStateException("页面实体 ID 缺失");
        value.put("page",activity.getClass().getSimpleName());
        for(String[] pair:new String[][]{{"game_id","com.termux.ui.extra.GAME_ID"},{"desktop_id","com.termux.ui.extra.DESKTOP_ID"},{"task_id","com.termux.ui.extra.LAUNCH_TASK_ID"}}){String id=activity.getIntent()==null?null:activity.getIntent().getStringExtra(pair[1]);if(id!=null&&id.matches("[A-Za-z0-9._-]{1,128}"))value.put(pair[0],id);}if(activity instanceof UiAgentTarget){File directory=((UiAgentTarget)activity).agentDirectory();if(directory!=null)value.put("directory",directory.getCanonicalPath());}
        return value;
    }
    private static boolean supports(Activity a){String name=a.getClass().getName();return a instanceof UiAgentTarget||name.startsWith("com.termux.ui.activity.")||name.startsWith("com.termux.ui.desktop.activity.")||name.startsWith("com.termux.ui.wine.activity.");}
    @Override public void onActivityResumed(Activity a){if(!supports(a))return;detach();current=new WeakReference<>(a);switchPage(a);if(tools!=null&&client!=null&&client.running)tools.follow(a);if(enabled(app))a.getWindow().getDecorView().post(()->{if(isCurrent(a)&&enabled(app)&&overlay==null){overlay=new Overlay(a);try{if(client!=null){IdeAgentAttachments.Draft draft=IdeAgentAttachments.draft(client.transcriptDirectory());if(draft.returning){draft.returning=false;overlay.open();}}}catch(Exception error){android.util.Log.w("TermuxUiAgent","Cannot restore attachment draft",error);}}});}
    @Override public void onActivityPaused(Activity a){if(current.get()==a){if(tools!=null)tools.pause(a);detach();current.clear();}}
    @Override public void onActivityDestroyed(Activity a){if(current.get()==a){detach();current.clear();}}
    @Override public void onSharedPreferenceChanged(SharedPreferences p,String key){if(!"enabled".equals(key))return;main.post(()->{Activity a=current.get();detach();if(!enabled(app)){if(client!=null)client.close();client=null;}else if(a!=null&&isCurrent(a)){overlay=new Overlay(a);try{if(client!=null){IdeAgentAttachments.Draft draft=IdeAgentAttachments.draft(client.transcriptDirectory());if(draft.returning){draft.returning=false;overlay.open();}}}catch(Exception error){android.util.Log.w("TermuxUiAgent","Cannot restore attachment draft",error);}}});}
    private void detach(){if(overlay!=null){overlay.close();overlay=null;}main.removeCallbacks(reap);main.postDelayed(reap,30000);}
    public static void pageChanged(Activity activity){if(instance!=null&&isCurrent(activity))instance.switchPage(activity);}
    private void switchPage(Activity activity){
        try{UiAgentScope next=UiAgentScope.of(scene(activity));if(scope!=null&&!scope.id.equals(next.id)){
            if(overlay!=null)overlay.minimize();if(client!=null)client.close();client=null;tools=null;scope=null;
        }}catch(Exception error){if(client!=null)client.close();client=null;tools=null;scope=null;}
    }
    private IdeAgentClient owner(boolean fresh)throws Exception{
        main.removeCallbacks(reap);Activity activity=current.get();if(activity==null)throw new IllegalStateException("没有前台 UI 页面");switchPage(activity);
        if(fresh&&client!=null){client.close();client=null;}
        if(client==null||client.closed()){
            scope=UiAgentScope.of(scene(activity));File pageRoot=new File(storeRoot,"pages/"+scope.storageKey());
            tools=new UiAgentTools(app,scope,pageRoot);tools.bind(activity);
            File home=new File(app.getFilesDir(),"home");if(!home.isDirectory()&&!home.mkdirs())throw new IllegalStateException("请先初始化 Termux 环境");
            client=new IdeAgentClient(app,home,fresh,null,pageRoot,tools);
        }
        return client;
    }
    private final class Overlay implements AutoCloseable {
        final Activity activity;final Context context;final FrameLayout root;final ImageButton robot;final ViewGroup decor;
        FrameLayout card;View shade;IdeAgentPanel panel;IdeImeController ime;AlertDialog configuration;OnBackPressedCallback back;int oldInputMode;View oldFocus;
        float downX,downY,startX,startY;boolean dragged,closed;WindowInsetsCompat windowInsets;
        int safeTop=-1,safeBottom=-1;
        final ViewTreeObserver.OnPreDrawListener placement=()->{int top=robotTop(),bottom=robotBottom();if(top!=safeTop||bottom!=safeBottom){safeTop=top;safeBottom=bottom;place();}return true;};
        Overlay(Activity activity){
            this.activity=activity;ContextThemeWrapper themed=new ContextThemeWrapper(activity,R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            int night=UiThemePreference.load(activity).getNightMode();android.content.res.Configuration config=new android.content.res.Configuration(activity.getResources().getConfiguration());
            if(night!=androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)config.uiMode=(config.uiMode&~android.content.res.Configuration.UI_MODE_NIGHT_MASK)|(night==androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES?android.content.res.Configuration.UI_MODE_NIGHT_YES:android.content.res.Configuration.UI_MODE_NIGHT_NO);
            themed.applyOverrideConfiguration(config);context=themed;UiThemePreference.applyPalette(context);
            decor=(ViewGroup)activity.getWindow().getDecorView();root=new FrameLayout(context);root.setId(R.id.ui_agent_overlay);root.setClipChildren(false);decor.addView(root,new ViewGroup.LayoutParams(-1,-1));
            robot=new ImageButton(context);robot.setId(R.id.ui_agent_robot);robot.setContentDescription(context.getString(R.string.ui_agent_title));androidx.appcompat.widget.TooltipCompat.setTooltipText(robot,context.getString(R.string.ui_agent_hint));
            robot.setImageResource(R.drawable.ui_agent_icon);
            robot.setImageTintList(android.content.res.ColorStateList.valueOf(color(R.color.local_games_on_surface)));
            robot.setPadding(dp(10),dp(10),dp(10),dp(10));
            GradientDrawable surface=new GradientDrawable();
            surface.setShape(GradientDrawable.OVAL);
            surface.setColor(color(R.color.local_games_surface));
            surface.setStroke(dp(1),color(R.color.local_games_outline));
            robot.setBackground(surface);
            robot.setElevation(dp(1));
            root.addView(robot,new FrameLayout.LayoutParams(dp(46),dp(46)));
            robot.setOnClickListener(v->open());robot.setOnTouchListener((v,e)->{
                if(e.getActionMasked()==MotionEvent.ACTION_DOWN){downX=e.getRawX();downY=e.getRawY();startX=robot.getX();startY=robot.getY();dragged=false;return true;}
                if(e.getActionMasked()==MotionEvent.ACTION_MOVE){if(Math.hypot(e.getRawX()-downX,e.getRawY()-downY)>ViewConfiguration.get(context).getScaledTouchSlop())dragged=true;if(dragged){robot.setX(clamp(startX+e.getRawX()-downX,0,root.getWidth()-robot.getWidth()));robot.setY(clamp(startY+e.getRawY()-downY,robotTop(),robotBottom()));}return true;}
                if(e.getActionMasked()==MotionEvent.ACTION_UP){if(dragged)prefs.edit().putFloat("x",robot.getX()/Math.max(1,root.getWidth()-robot.getWidth())).putFloat("y",robot.getY()/Math.max(1,root.getHeight()-robot.getHeight())).apply();else robot.performClick();return true;}return true;
            });
            root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(r-l!=or-ol||b-t!=ob-ot){place();size();}});ViewCompat.setOnApplyWindowInsetsListener(root,(v,insets)->{windowInsets=insets;place();return insets;});root.post(()->{ViewCompat.requestApplyInsets(root);place();});
            root.getViewTreeObserver().addOnPreDrawListener(placement);
            if(activity instanceof ComponentActivity){back=new OnBackPressedCallback(false){public void handleOnBackPressed(){minimize();}};((ComponentActivity)activity).getOnBackPressedDispatcher().addCallback(back);}
        }
        WindowInsetsCompat insets(){WindowInsetsCompat current=ViewCompat.getRootWindowInsets(root);return current==null?windowInsets:current;}
        int robotTop(){WindowInsetsCompat value=insets();return value==null?dp(28):Math.max(dp(8),value.getInsets(WindowInsetsCompat.Type.statusBars()|WindowInsetsCompat.Type.displayCutout()).top+dp(8));}
        int robotBottom(){WindowInsetsCompat value=insets();int inset=value==null?0:value.getInsets(WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.ime()).bottom;
            int bottom=root.getHeight()-Math.max(dp(30),inset+dp(8));
            // Some OEM windows consume the IME dispatch before the overlay. The visible
            // display frame still tracks that keyboard and uses screen coordinates.
            Rect visible=new Rect();decor.getWindowVisibleDisplayFrame(visible);int[] origin=new int[2];root.getLocationOnScreen(origin);
            if(visible.height()>0)bottom=Math.min(bottom,visible.bottom-origin[1]-dp(8));
            return bottom-robot.getHeight();}
        void place(){robot.setX(clamp(prefs.getFloat("x",.95f)*(root.getWidth()-robot.getWidth()),0,root.getWidth()-robot.getWidth()));robot.setY(clamp(prefs.getFloat("y",.72f)*(root.getHeight()-robot.getHeight()),robotTop(),robotBottom()));}
        void size(){if(card==null)return;FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)card.getLayoutParams();int width=Math.min(root.getWidth()-dp(12),dp(600)),height=(int)(root.getHeight()*.82f);if(p.width!=width||p.height!=height){p.width=width;p.height=height;card.setLayoutParams(p);}}
        void open(){if(closed||card!=null)return;if(activity instanceof IdeActivity&&((IdeActivity)activity).openProjectAgentFromRobot())return;
            try{
                owner(false);oldFocus=activity.getCurrentFocus();oldInputMode=activity.getWindow().getAttributes().softInputMode;
                shade=new View(context);shade.setBackgroundColor(0x44000000);shade.setOnClickListener(v->minimize());root.addView(shade,new FrameLayout.LayoutParams(-1,-1));
                card=new FrameLayout(context);card.setId(R.id.ui_agent_window);card.setBackgroundColor(color(R.color.local_games_background));card.setElevation(dp(10));card.setClickable(true);
                FrameLayout.LayoutParams bounds=new FrameLayout.LayoutParams(Math.max(1,root.getWidth()-dp(12)),Math.max(1,(int)(root.getHeight()*.82f)),Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);bounds.bottomMargin=dp(24);root.addView(card,bounds);size();
                LinearLayout title=new LinearLayout(context);title.setGravity(Gravity.CENTER_VERTICAL);title.setPadding(dp(10),0,dp(4),0);TextView label=new TextView(context);String kind=scene(activity).optString("kind");label.setText(context.getString(R.string.ui_agent_title)+(Arrays.asList("terminal","wine","desktop","files","settings").contains(kind)?" · "+kind:""));label.setTextSize(13);label.setTextColor(color(R.color.local_games_on_surface));title.addView(label,new LinearLayout.LayoutParams(0,-2,1));
                ImageButton minimize=new ImageButton(context);minimize.setId(R.id.ui_agent_minimize);minimize.setContentDescription(context.getString(R.string.ui_agent_minimize));minimize.setImageResource(R.drawable.ide_ic_more_horizontal);minimize.setImageTintList(android.content.res.ColorStateList.valueOf(color(R.color.local_games_on_surface)));minimize.setBackgroundColor(Color.TRANSPARENT);minimize.setOnClickListener(v->minimize());title.addView(minimize,new LinearLayout.LayoutParams(dp(38),dp(34)));card.addView(title,new FrameLayout.LayoutParams(-1,dp(34)));
                ime=new IdeImeController(activity,root,focus->null);ime.layer(card);
                panel=new IdeAgentPanel(context,new IdeAgentPanel.Host(){
                    public boolean global(){return true;}
                    public IdeAgentClient client(boolean fresh)throws Exception{return owner(fresh);}
                    public IdeAgentClient resume(String id)throws Exception{IdeAgentClient old=owner(false);if(old.running)throw new IllegalStateException("请先停止当前任务");old.store.activate(id);old.close();client=null;return owner(false);}
                    public void beforeSend(Runnable send){try{if(scope==null||!scope.id.equals(UiAgentScope.of(scene(activity)).id))throw new IllegalStateException("页面已变化，请重新打开本页助手");if(client.running&&!tools.matches(activity))throw new IllegalStateException("任务仍绑定原页面，请先停止任务再连接此页面");if(!client.running)tools.bind(activity);send.run();}catch(Exception e){Toast.makeText(context,e.getMessage(),Toast.LENGTH_LONG).show();}}
                    public IdeAgentKeysBar keyboard(EditText input,java.util.function.BooleanSupplier visible,java.util.function.Predicate<String> navigate){IdeAgentKeysBar bar=new IdeAgentKeysBar(activity,card,input,visible,ime,navigate);bar.global(true);return bar;}
                    public void runningChanged(){}
                    public void finished(){}
                    public String selection(){try{return scene(activity).toString(2);}catch(Exception e){return "";}}
                },()->UiNavigation.openDestination(activity,R.id.local_games_navigation_settings));
                FrameLayout.LayoutParams body=new FrameLayout.LayoutParams(-1,-1);body.topMargin=dp(34);card.addView(panel,0,body);card.findViewById(R.id.ide_agent_prompt).requestFocus();robot.setVisibility(View.GONE);if(back!=null)back.setEnabled(true);
            }catch(Exception e){android.util.Log.e("TermuxUiAgent","Cannot open assistant",e);minimize();Toast.makeText(context,String.valueOf(e.getMessage()),Toast.LENGTH_LONG).show();}
        }
        void minimize(){if(card==null)return;
            if(configuration!=null){configuration.dismiss();configuration=null;}
            View focus=card.findFocus();if(focus!=null)((InputMethodManager)activity.getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(focus.getWindowToken(),0);
            if(panel!=null){panel.detach();panel=null;}if(ime!=null){ime.close();ime=null;}root.removeView(card);card=null;root.removeView(shade);shade=null;robot.setVisibility(View.VISIBLE);if(back!=null)back.setEnabled(false);activity.getWindow().setSoftInputMode(oldInputMode);if(oldFocus!=null&&oldFocus.isAttachedToWindow())oldFocus.requestFocus();oldFocus=null;main.removeCallbacks(reap);main.postDelayed(reap,30000);
        }
        public void close(){if(closed)return;closed=true;minimize();if(back!=null)back.remove();if(root.getViewTreeObserver().isAlive())root.getViewTreeObserver().removeOnPreDrawListener(placement);decor.removeView(root);}
        int color(int id){return ContextCompat.getColor(context,id);}
        int dp(int value){return Math.round(value*context.getResources().getDisplayMetrics().density);}
    }
    private static float clamp(float value,float min,float max){return Math.max(min,Math.min(value,Math.max(min,max)));}
    public void onActivityCreated(Activity a,Bundle b){}
    public void onActivityStarted(Activity a){}
    public void onActivityStopped(Activity a){}
    public void onActivitySaveInstanceState(Activity a,Bundle b){}
}
