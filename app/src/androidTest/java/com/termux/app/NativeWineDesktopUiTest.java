package com.termux.app;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.*;
import android.os.SystemClock;
import android.view.*;
import androidx.appcompat.widget.Toolbar;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.LocalGamesActivity;
import com.termux.ui.api.LocalGames;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.wine.activity.GameLaunchActivity;
import com.termux.ui.wine.data.*;
import com.termux.ui.wine.runtime.NativeWineDesktop;
import java.io.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class NativeWineDesktopUiTest {
    @Test(timeout=60000) public void nativeGridAndListOfferDesktopAndDispatchDesktopModeWithoutGameImport()throws Exception {
        Instrumentation instrumentation=InstrumentationRegistry.getInstrumentation();Context context=instrumentation.getTargetContext();
        SharedPreferences prefs=context.getSharedPreferences("local_games_settings",0);Map<String,?> before=new HashMap<>(prefs.getAll());
        GameStoragePaths paths=new GameStoragePaths(context.getFilesDir());FileGameRepository games=new FileGameRepository(paths.getLibraryDirectory());
        FileRuntimeProfileRepository profiles=new FileRuntimeProfileRepository(paths.getProfilesDirectory());
        boolean hadGame=games.find(NativeWineDesktop.ID).isPresent(),hadProfile=profiles.find(NativeWineDesktop.ID).isPresent();
        File desktopRoot=new File(paths.getRuntimeDirectory(),"native-desktop-root");boolean hadRoot=desktopRoot.exists();
        AtomicReference<Intent> launched=new AtomicReference<>();
        Instrumentation.ActivityMonitor monitor=new Instrumentation.ActivityMonitor(){
            @Override public Instrumentation.ActivityResult onStartActivity(Intent intent){
                if(intent.getComponent()!=null&&GameLaunchActivity.class.getName().equals(intent.getComponent().getClassName())) {
                    launched.set(new Intent(intent));return new Instrumentation.ActivityResult(Activity.RESULT_CANCELED,null);
                }
                return null;
            }
        };
        instrumentation.addMonitor(monitor);
        try {
            prefs.edit().putBoolean("wine_proot",false).putString("wine_view_mode","grid").commit();
            try(ActivityScenario<LocalGamesActivity> scenario=ActivityScenario.launch(LocalGames.createLaunchIntent(context))) {
                await(scenario,a->{View v=a.findViewById(R.id.local_games_native_desktop_button);return v!=null&&v.isShown();});
                scenario.onActivity(a->{assertNotNull(a.findViewById(R.id.local_games_add_button));toolbar(a).getMenu().performIdentifierAction(R.id.local_games_action_view_mode,0);});
                await(scenario,a->{View v=a.findViewById(R.id.local_games_native_desktop_button);return v!=null&&v.isShown();});
                assertEquals("list",prefs.getString("wine_view_mode",""));
                scenario.onActivity(a->a.findViewById(R.id.collection_runtime_label).performClick());
                // Runtime badge listener is on the label's parent action view.
                if(!prefs.getBoolean("wine_proot",false))scenario.onActivity(a->((View)a.findViewById(R.id.collection_runtime_label).getParent()).performClick());
                await(scenario,a->a.findViewById(R.id.local_games_native_desktop_button)==null);
                scenario.onActivity(a->((View)a.findViewById(R.id.collection_runtime_label).getParent()).performClick());
                await(scenario,a->a.findViewById(R.id.local_games_native_desktop_button)!=null);
                scenario.onActivity(a->toolbar(a).getMenu().performIdentifierAction(R.id.local_games_action_view_mode,0));
                await(scenario,a->a.findViewById(R.id.local_games_native_desktop_button)!=null);
                screenshot(context,"native-wine-desktop-entry.png");
                scenario.onActivity(a->a.findViewById(R.id.local_games_native_desktop_button).performClick());
                await(scenario,a->launched.get()!=null);
                assertEquals(NativeWineDesktop.ID,launched.get().getStringExtra(GameLaunchActivity.EXTRA_GAME_ID));
                assertTrue(launched.get().getBooleanExtra(GameLaunchActivity.EXTRA_DESKTOP,false));
                assertTrue(games.find(NativeWineDesktop.ID).get().isNativeDesktop());
                if(!hadProfile)assertEquals("glibc_wine_10.0",profiles.find(NativeWineDesktop.ID).get().getWinePackage());
                assertTrue(new GameLibraryRepository(games,g->GameAccessState.ACCESSIBLE).load().stream().noneMatch(item->item.getGame().isNativeDesktop()));
            }
        } finally {
            instrumentation.removeMonitor(monitor);restore(prefs,before);
            if(!hadGame)games.delete(NativeWineDesktop.ID);if(!hadProfile)profiles.delete(NativeWineDesktop.ID);
            if(!hadRoot&&desktopRoot.isDirectory()&&Objects.requireNonNull(desktopRoot.list()).length==0)assertTrue(desktopRoot.delete());
        }
    }
    private static Toolbar toolbar(LocalGamesActivity a){return a.findViewById(R.id.local_games_library_toolbar);}
    private interface Condition{boolean matches(LocalGamesActivity activity);}
    private static void await(ActivityScenario<LocalGamesActivity> scenario,Condition condition){
        long deadline=SystemClock.uptimeMillis()+15000;
        while(SystemClock.uptimeMillis()<deadline){AtomicBoolean ready=new AtomicBoolean();scenario.onActivity(a->ready.set(condition.matches(a)));if(ready.get())return;SystemClock.sleep(100);}
        fail("Native desktop entry did not settle");
    }
    private static void screenshot(Context context,String name)throws Exception{
        android.graphics.Bitmap image=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();assertNotNull(image);
        try(OutputStream out=new FileOutputStream(new File(context.getExternalFilesDir(null),name))){image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);}finally{image.recycle();}
    }
    @SuppressWarnings("unchecked")private static void restore(SharedPreferences prefs,Map<String,?> values){SharedPreferences.Editor e=prefs.edit().clear();for(Map.Entry<String,?> x:values.entrySet()){Object v=x.getValue();String k=x.getKey();if(v instanceof String)e.putString(k,(String)v);else if(v instanceof Boolean)e.putBoolean(k,(Boolean)v);else if(v instanceof Integer)e.putInt(k,(Integer)v);else if(v instanceof Long)e.putLong(k,(Long)v);else if(v instanceof Float)e.putFloat(k,(Float)v);else if(v instanceof Set)e.putStringSet(k,(Set<String>)v);}e.commit();}
}
