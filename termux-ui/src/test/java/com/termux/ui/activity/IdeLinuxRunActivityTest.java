package com.termux.ui.activity;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Looper;
import androidx.appcompat.app.AppCompatActivity;
import com.termux.ui.R;
import com.termux.ui.ide.*;
import com.termux.x11.X11SessionView;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.util.ReflectionHelpers;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.Assert.*;

/** Keep the real Activity/request lifecycle; replace native display and process boundaries only. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=26,shadows={IdeLinuxRunActivityTest.Display.class,IdeLinuxRunActivityTest.Service.class,IdeLinuxRunActivityTest.Lease.class})
public class IdeLinuxRunActivityTest {
    @Implements(X11SessionView.class) public static class Display extends org.robolectric.shadows.ShadowViewGroup {
        @Implementation protected void __constructor__(Context context){}
        @Implementation protected void bind(AppCompatActivity host,String size,int rate,X11SessionView.Listener listener){}
        @Implementation protected void onHostResume(){}
        @Implementation protected void onHostPause(){}
        @Implementation protected void unbind(){}
    }
    @Implements(IdeLinuxSession.class) public static class Lease {
        @Implementation protected static void acquire(Context context,String request){}
        @Implementation protected static void release(String request){}
    }
    @Implements(IdeBuildService.class) public static class Service {
        static int starts;
        @Implementation protected static void recover(Context context){}
        @Implementation protected static void startLinux(Context context,String project,String action,String target,String request)throws Exception {
            starts++;Properties state=new Properties();state.setProperty("id",UUID.randomUUID().toString());
            state.setProperty("state","running");state.setProperty("operation","linux");state.setProperty("linuxAction",action);
            state.setProperty("project",project);state.setProperty("linuxTarget",target);state.setProperty("linuxRequest",request);
            new IdeJobStore(context).write(state);
        }
    }
    private Intent launch(String project,String request){return new Intent(RuntimeEnvironment.getApplication(),IdeLinuxRunActivity.class).putExtra("project",project).putExtra("target","app").putExtra("request",request);}
    private ActivityController<IdeLinuxRunActivity> create(Intent intent,Bundle state){
        ActivityController<IdeLinuxRunActivity> controller=Robolectric.buildActivity(IdeLinuxRunActivity.class,intent);
        controller.get().setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        controller.create(state);return controller;
    }
    private void drain(IdeLinuxRunActivity activity)throws Exception {
        ExecutorService io=ReflectionHelpers.getField(activity,"io");
        // Startup posts display binding/submission, then polling posts the observed state.
        for(int i=0;i<3;i++){io.submit(()->{}).get(5,TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle();}
    }
    @Before public void reset(){Service.starts=0;}
    @Test public void x11IntentReplacementThenRecreationReattachesWithoutResubmitting()throws Exception {
        String request=UUID.randomUUID().toString();Bundle saved=new Bundle();Intent connection=new Intent("com.termux.x11.CONNECTION");
        try(ActivityController<IdeLinuxRunActivity> first=create(launch("Example",request),null)){
            drain(first.get());assertEquals(1,Service.starts);
            first.get().setIntent(connection);first.saveInstanceState(saved);
        }
        try(ActivityController<IdeLinuxRunActivity> recreated=create(connection,saved)){
            drain(recreated.get());assertFalse(recreated.get().isFinishing());assertEquals("Example",ReflectionHelpers.getField(recreated.get(),"project"));
            assertEquals("app",ReflectionHelpers.getField(recreated.get(),"target"));assertEquals(request,ReflectionHelpers.getField(recreated.get(),"request"));assertEquals(1,Service.starts);
            assertEquals(request,new IdeJobStore(recreated.get()).read().getProperty("linuxRequest"));
        }
    }
    @Test public void aNewLaunchWinsOverThePreviousRequestsSavedState()throws Exception {
        Bundle saved=new Bundle();String oldRequest=UUID.randomUUID().toString(),nextRequest=UUID.randomUUID().toString();
        try(ActivityController<IdeLinuxRunActivity> first=create(launch("Old",oldRequest),null)){
            drain(first.get());
            Properties state=new IdeJobStore(first.get()).read();state.setProperty("state","cancelled");new IdeJobStore(first.get()).write(state);
            first.newIntent(launch("Next",nextRequest));
            Shadows.shadowOf(Looper.getMainLooper()).idle();drain(first.get());
            first.saveInstanceState(saved);
        }
        // The framework may keep the original task Intent when restoring the Activity.
        try(ActivityController<IdeLinuxRunActivity> next=create(launch("Old",oldRequest),saved)){
            drain(next.get());assertFalse(next.get().isFinishing());assertEquals("Next",ReflectionHelpers.getField(next.get(),"project"));assertEquals(nextRequest,ReflectionHelpers.getField(next.get(),"request"));assertEquals(2,Service.starts);
        }
    }
    @Test public void completedRequestRemainsFinishedAfterIntentReplacementAndRecreation()throws Exception {
        String request=UUID.randomUUID().toString();Bundle saved=new Bundle();Intent connection=new Intent("com.termux.x11.CONNECTION");
        try(ActivityController<IdeLinuxRunActivity> first=create(launch("Example",request),null)){
            drain(first.get());Properties state=new IdeJobStore(first.get()).read();state.setProperty("state","succeeded");new IdeJobStore(first.get()).write(state);
            first.get().setIntent(connection);first.saveInstanceState(saved);
        }
        try(ActivityController<IdeLinuxRunActivity> next=create(connection,saved)){
            drain(next.get());assertFalse(next.get().isFinishing());assertEquals(1,Service.starts);
            assertFalse((Boolean)ReflectionHelpers.getField(next.get(),"active"));assertEquals("succeeded",new IdeJobStore(next.get()).read().getProperty("state"));
        }
    }
    @Test public void displayIntentsAreNotInterpretedAsNewRunRequests()throws Exception {
        String request=UUID.randomUUID().toString();
        try(ActivityController<IdeLinuxRunActivity> first=create(launch("Example",request),null)){
            drain(first.get());Intent connection=new Intent("com.termux.x11.CONNECTION");first.newIntent(connection);
            assertEquals(request,ReflectionHelpers.getField(first.get(),"request"));assertEquals(1,Service.starts);assertFalse(first.get().isFinishing());
        }
    }
}
