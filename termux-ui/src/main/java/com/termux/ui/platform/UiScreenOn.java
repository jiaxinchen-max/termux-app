package com.termux.ui.platform;

import android.app.*;
import android.content.*;
import android.os.*;
import android.view.WindowManager;
import com.termux.shared.termux.settings.preferences.TermuxAppSharedPreferences;
import com.termux.shared.termux.settings.preferences.TermuxPreferenceConstants;
import java.util.*;

/** Uses the original Termux preference for all foreground app pages, without a wake lock. */
public final class UiScreenOn implements Application.ActivityLifecycleCallbacks,SharedPreferences.OnSharedPreferenceChangeListener {
    private final TermuxAppSharedPreferences preferences;
    private final Set<Activity> visible=Collections.newSetFromMap(new WeakHashMap<>());
    private final Handler main=new Handler(Looper.getMainLooper());
    private UiScreenOn(Application app,TermuxAppSharedPreferences preferences){this.preferences=preferences;preferences.getSharedPreferences().registerOnSharedPreferenceChangeListener(this);app.registerActivityLifecycleCallbacks(this);}
    private static UiScreenOn instance;
    public static synchronized void install(Application app){if(instance==null){TermuxAppSharedPreferences prefs=TermuxAppSharedPreferences.build(app,false);if(prefs!=null)instance=new UiScreenOn(app,prefs);}}
    public static boolean enabled(Context context){TermuxAppSharedPreferences prefs=TermuxAppSharedPreferences.build(context,false);return prefs!=null&&prefs.shouldKeepScreenOn();}
    public static void setEnabled(Context context,boolean enabled){TermuxAppSharedPreferences prefs=TermuxAppSharedPreferences.build(context,false);if(prefs!=null)prefs.setKeepScreenOn(enabled);}
    private void apply(Activity activity){if(preferences.shouldKeepScreenOn())activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);else activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);}
    @Override public void onSharedPreferenceChanged(SharedPreferences prefs,String key){if(TermuxPreferenceConstants.TERMUX_APP.KEY_KEEP_SCREEN_ON.equals(key))main.post(()->{for(Activity activity:new ArrayList<>(visible))apply(activity);});}
    @Override public void onActivityResumed(Activity activity){visible.add(activity);apply(activity);}
    @Override public void onActivityPaused(Activity activity){visible.remove(activity);}
    @Override public void onActivityDestroyed(Activity activity){visible.remove(activity);}
    public void onActivityCreated(Activity activity,Bundle state){}
    public void onActivityStarted(Activity activity){}
    public void onActivityStopped(Activity activity){}
    public void onActivitySaveInstanceState(Activity activity,Bundle state){}
}
