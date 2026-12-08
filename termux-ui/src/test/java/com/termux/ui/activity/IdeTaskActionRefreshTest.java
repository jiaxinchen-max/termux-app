package com.termux.ui.activity;

import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.termux.ui.R;
import com.termux.ui.ide.IdeJobStore;
import com.termux.ui.ide.IdeProjectCapabilities;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.Assert.*;

/** Exercises the actual task polling callback, without launching the full IDE/toolchain. */
@RunWith(RobolectricTestRunner.class) @Config(sdk=26)
public class IdeTaskActionRefreshTest {
    private View described(View view,String description){
        if(view.getContentDescription()!=null&&description.contentEquals(view.getContentDescription()))return view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){
            View found=described(((ViewGroup)view).getChildAt(i),description);if(found!=null)return found;
        }return null;
    }
    private void poll(IdeActivity activity,ExecutorService io)throws Exception {
        ReflectionHelpers.callInstanceMethod(activity,"refreshTask");
        io.submit(()->{}).get(5,TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    @Test public void pollingShowsActiveCleanupStatesAndKeepsStopAvailable()throws Exception {
        IdeActivity activity=Robolectric.buildActivity(IdeActivity.class).get();
        activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        ExecutorService io=ReflectionHelpers.getField(activity,"io");
        try {
            ReflectionHelpers.setField(activity,"linuxWorkspace",true);
            ReflectionHelpers.setField(activity,"toolProject",new java.io.File(activity.getFilesDir(),"home/projects/Example"));
            ReflectionHelpers.setField(activity,"projectCapabilities",IdeProjectCapabilities.LINUX_NATIVE);
            TextView status=new TextView(activity);ReflectionHelpers.setField(activity,"status",status);
            IdeWorkspaceToolbar toolbar=new IdeWorkspaceToolbar(activity,
                action->ReflectionHelpers.callInstanceMethod(activity,"canRunWorkspaceAction",ReflectionHelpers.ClassParameter.from(IdeWorkspaceToolbar.Action.class,action)),
                action->false,action->{},()->{},()->{});
            ReflectionHelpers.setField(activity,"workspaceToolbar",toolbar);
            ReflectionHelpers.setField(activity,"editorToolbar",new IdeEditorToolbar(activity,new LinearLayout(activity),action->{},()->{},v->{}));
            toolbar.setCapabilities(IdeProjectCapabilities.LINUX_NATIVE);
            ReflectionHelpers.callInstanceMethod(activity,"refreshWorkspaceActions");
            IdeJobStore store=new IdeJobStore(activity);Properties task=new Properties();
            task.setProperty("operation","linux");task.setProperty("linuxAction","debug");task.setProperty("project","Example");
            for(String state:Arrays.asList("cleaning","cleanup-pending")) {
                task.setProperty("state",state);store.write(task);poll(activity,io);
                String label=state.equals("cleaning")?"Cleaning up":"Cleanup pending";
                assertEquals(label+" · Example",status.getText().toString());
                assertTrue(described(ReflectionHelpers.getField(activity,"editorToolbar"),activity.getString(R.string.ide_linux_stop)).isEnabled());
            }
        }finally{io.shutdownNow();}
    }
    @Test public void pollingEnablesStopOnStartAndDisablesItForEveryTerminalState()throws Exception {
        IdeActivity activity=Robolectric.buildActivity(IdeActivity.class).get();
        activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        ExecutorService io=ReflectionHelpers.getField(activity,"io");
        try{
            ReflectionHelpers.setField(activity,"linuxWorkspace",true);
            ReflectionHelpers.setField(activity,"toolProject",new java.io.File(activity.getFilesDir(),"home/projects/Example"));
            ReflectionHelpers.setField(activity,"projectCapabilities",IdeProjectCapabilities.LINUX_NATIVE);
            ReflectionHelpers.setField(activity,"status",new TextView(activity));
            List<IdeWorkspaceToolbar.Action> calls=new ArrayList<>();
            IdeWorkspaceToolbar toolbar=new IdeWorkspaceToolbar(activity,
                action->ReflectionHelpers.callInstanceMethod(activity,"canRunWorkspaceAction",ReflectionHelpers.ClassParameter.from(IdeWorkspaceToolbar.Action.class,action)),
                action->false,calls::add,()->{},()->{});
            ReflectionHelpers.setField(activity,"workspaceToolbar",toolbar);
            ReflectionHelpers.setField(activity,"editorToolbar",new IdeEditorToolbar(activity,new LinearLayout(activity),calls::add,()->{},v->{}));
            toolbar.setCapabilities(IdeProjectCapabilities.LINUX_NATIVE);
            ReflectionHelpers.callInstanceMethod(activity,"refreshWorkspaceActions");
            View stop=described(ReflectionHelpers.getField(activity,"editorToolbar"),activity.getString(R.string.ide_linux_stop));assertNotNull(stop);assertFalse(stop.isEnabled());
            IdeJobStore store=new IdeJobStore(activity);Properties task=new Properties();
            task.setProperty("operation","linux");task.setProperty("linuxAction","run");task.setProperty("project","Example");
            for(String terminal:Arrays.asList("succeeded","failed","cancelled","interrupted")){
                task.setProperty("state","running");store.write(task);poll(activity,io);assertTrue(stop.isEnabled());
                stop.performClick();assertEquals(IdeWorkspaceToolbar.Action.STOP,calls.get(calls.size()-1));
                task.setProperty("state",terminal);store.write(task);poll(activity,io);assertFalse(terminal,stop.isEnabled());
            }
            for(String[] other:new String[][]{{"sync","Example"},{"linux","Other"}}) {
                task.setProperty("state","running");task.setProperty("operation",other[0]);task.setProperty("project",other[1]);
                store.write(task);poll(activity,io);assertFalse(stop.isEnabled());
            }
        }finally{io.shutdownNow();}
    }
}
