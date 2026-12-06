package com.termux.ui.activity;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import android.util.TypedValue;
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
@Config(sdk=26,shadows={IdeLinuxRunActivityTest.Display.class,IdeLinuxRunActivityTest.Service.class,IdeLinuxRunActivityTest.Lease.class,IdeLinuxConsoleTest.NativeSession.class})
public class IdeLinuxRunActivityTest {
    @Implements(X11SessionView.class) public static class Display extends org.robolectric.shadows.ShadowViewGroup {
        static String size;
        static final List<String> sizes=new ArrayList<>();
        @Implementation protected void __constructor__(Context context){}
        @Implementation protected void bind(AppCompatActivity host,String value,int rate,X11SessionView.Listener listener){size=value;sizes.add(value);}
        @Implementation protected void onHostResume(){}
        @Implementation protected void onHostPause(){}
        @Implementation protected void unbind(){}
    }
    @Implements(IdeLinuxSession.class) public static class Lease {
        static int acquires;
        @Implementation protected static void acquire(Context context,String request){acquires++;}
        @Implementation protected static void release(String request){}
    }
    @Implements(IdeBuildService.class) public static class Service {
        static int starts,stops;
        @Implementation protected static void recover(Context context){}
        @Implementation protected static void startLinux(Context context,String project,String action,String target,String request)throws Exception {
            starts++;Properties state=new Properties();state.setProperty("id",UUID.randomUUID().toString());
            state.setProperty("state","running");state.setProperty("operation","linux");state.setProperty("linuxAction",action);
            state.setProperty("project",project);state.setProperty("linuxTarget",target);state.setProperty("linuxRequest",request);
            new IdeJobStore(context).write(state);
        }
        @Implementation protected static void startLinux(Context context,String project,String action,String target,String request,String mode)throws Exception {
            startLinux(context,project,action,target,request);Properties state=new IdeJobStore(context).read();
            state.setProperty("linuxRunMode",mode);new IdeJobStore(context).write(state);
        }
        @Implementation protected static void stopLinux(Context context,String request){stops++;}
    }
    private Intent launch(String project,String request){return new Intent(RuntimeEnvironment.getApplication(),IdeLinuxRunActivity.class).putExtra("project",project).putExtra("target","app").putExtra("request",request);}
    private ActivityController<IdeLinuxRunActivity> create(Intent intent,Bundle state){
        ActivityController<IdeLinuxRunActivity> controller=Robolectric.buildActivity(IdeLinuxRunActivity.class,intent);
        controller.get().setTheme(R.style.Theme_TermuxLocalGames_LinuxRun);
        controller.create(state);return controller;
    }
    private void drain(IdeLinuxRunActivity activity)throws Exception {
        ExecutorService io=ReflectionHelpers.getField(activity,"io");
        // Startup posts display binding/submission, then polling posts the observed state.
        for(int i=0;i<3;i++){io.submit(()->{}).get(5,TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle();}
    }
    @Before public void reset(){Service.starts=0;Service.stops=0;Display.size=null;Display.sizes.clear();Lease.acquires=0;ReflectionHelpers.setStaticField(IdeLinuxConsole.class,"latest",null);IdeLinuxConsoleTest.NativeSession.starts=0;}
    private View find(View view,String description) {
        if(description.contentEquals(view.getContentDescription()==null?"":view.getContentDescription()))return view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){
            View result=find(((ViewGroup)view).getChildAt(i),description);if(result!=null)return result;
        }
        return null;
    }
    @Test public void consoleRunNeverBindsX11AndRecreationKeepsTheSameInteractiveSession()throws Exception {
        String request=UUID.randomUUID().toString();Intent launch=launch("Console",request).putExtra("linuxRunMode","console");Bundle saved=new Bundle();
        IdeLinuxConsole.Session session;
        try(ActivityController<IdeLinuxRunActivity> first=create(launch,null)) {
            first.start().resume();drain(first.get());session=IdeLinuxConsoleTest.start(request);
            ReflectionHelpers.callInstanceMethod(first.get(),"poll");drain(first.get());
            assertNotNull(ReflectionHelpers.getField(first.get(),"terminal"));assertTrue(Display.sizes.isEmpty());assertEquals(0,Lease.acquires);
            first.get().getOnBackPressedDispatcher().onBackPressed();assertEquals(0,Service.stops);assertFalse(first.get().isFinishing());
            first.saveInstanceState(saved);
        }
        try(ActivityController<IdeLinuxRunActivity> next=create(launch,saved)) {
            drain(next.get());assertSame(session,IdeLinuxConsole.find(request));assertEquals(1,Service.starts);assertEquals(1,IdeLinuxConsoleTest.NativeSession.starts);
            assertNotNull(ReflectionHelpers.getField(next.get(),"terminal"));assertTrue(Display.sizes.isEmpty());assertEquals(0,Lease.acquires);
        }
    }
    @Test public void reopeningAnActiveRunUsesItsRecordedModeInsteadOfNewPreferences()throws Exception {
        String request=UUID.randomUUID().toString();Intent launch=launch("Console",request).putExtra("linuxRunMode","console");
        try(ActivityController<IdeLinuxRunActivity> first=create(launch,null)) {
            drain(first.get());java.io.File root=new java.io.File(first.get().getFilesDir(),"home/projects/Console");assertTrue(root.mkdirs());
            java.nio.file.Files.write(new java.io.File(root,"CMakeLists.txt").toPath(),new byte[0]);
            IdeLinuxProject project=new IdeLinuxProject(root);first.get().getSharedPreferences("termux_ide",0).edit().putString("linux-run-mode:"+project.root+":another","graphics").commit();
            IdeLinuxRunActivity.open(first.get(),"Console","another");Intent reopened=Shadows.shadowOf(first.get()).getNextStartedActivity();
            assertEquals(request,reopened.getStringExtra("request"));assertEquals("app",reopened.getStringExtra("target"));
            assertEquals("console",reopened.getStringExtra("linuxRunMode"));assertEquals(1,Service.starts);
        }
    }
    @Test public void completedConsoleKeepsOutputAndExitCodeWithoutResubmitting()throws Exception {
        String request=UUID.randomUUID().toString();Intent launch=launch("Console",request).putExtra("linuxRunMode","console");Bundle saved=new Bundle();
        try(ActivityController<IdeLinuxRunActivity> first=create(launch,null)) {
            drain(first.get());IdeLinuxConsole.Session session=IdeLinuxConsoleTest.start(request);IdeLinuxConsoleTest.finish(session,7,"result\r\n");
            IdeJobStore store=new IdeJobStore(first.get());Properties state=store.read();state.setProperty("state","failed");state.setProperty("exit","7");store.write(state);
            ReflectionHelpers.callInstanceMethod(first.get(),"poll");drain(first.get());first.saveInstanceState(saved);
        }
        try(ActivityController<IdeLinuxRunActivity> next=create(launch,saved)) {
            drain(next.get());TextView status=ReflectionHelpers.getField(next.get(),"status");
            assertEquals(next.get().getString(R.string.ide_linux_exit_code,7),status.getText().toString());
            assertNull(IdeLinuxConsole.find(request));assertNull(ReflectionHelpers.getField(next.get(),"terminal"));assertEquals(1,Service.starts);assertEquals(0,Lease.acquires);
        }
    }
    @Test public void restoredFinishedRequestReadsSavedOutputAfterTheProcessSessionIsGone()throws Exception {
        String request=UUID.randomUUID().toString();Context context=RuntimeEnvironment.getApplication();IdeJobStore store=new IdeJobStore(context);
        Properties state=new Properties();state.setProperty("id",UUID.randomUUID().toString());state.setProperty("state","succeeded");
        state.setProperty("operation","linux");state.setProperty("linuxAction","run");state.setProperty("project","Console");
        state.setProperty("linuxRequest",request);state.setProperty("linuxRunMode","console");state.setProperty("exit","0");store.write(state);
        java.io.File job=store.directory(state.getProperty("id"));assertTrue(job.mkdirs());IdeLinuxConsole.save(job,"saved result");
        try(ActivityController<IdeLinuxRunActivity> restored=create(launch("Console",request).putExtra("linuxRunMode","console"),null)) {
            drain(restored.get());TextView output=ReflectionHelpers.getField(restored.get(),"consolePlaceholder");
            assertTrue(output.getText().toString().contains("saved result"));assertEquals(0,Service.starts);assertEquals(0,Lease.acquires);
            assertNull(ReflectionHelpers.getField(restored.get(),"terminal"));
        }
    }
    @Test public void failedConsoleBuildHasNoTerminalOrDisplayAndDoesNotRerun()throws Exception {
        String request=UUID.randomUUID().toString();Intent launch=launch("Console",request).putExtra("linuxRunMode","console");
        try(ActivityController<IdeLinuxRunActivity> first=create(launch,null)) {
            drain(first.get());IdeJobStore store=new IdeJobStore(first.get());Properties state=store.read();state.setProperty("state","failed");state.setProperty("message","Build failed");store.write(state);
            ReflectionHelpers.callInstanceMethod(first.get(),"poll");drain(first.get());
            assertNull(IdeLinuxConsole.find(request));assertNull(ReflectionHelpers.getField(first.get(),"terminal"));
            assertEquals(0,IdeLinuxConsoleTest.NativeSession.starts);assertTrue(Display.sizes.isEmpty());assertEquals(0,Lease.acquires);assertEquals(1,Service.starts);
        }
    }
    @Test public void floatingHostHidesWithoutStoppingAndStopIsExplicit()throws Exception {
        try(ActivityController<IdeLinuxRunActivity> first=create(launch("Example",UUID.randomUUID().toString()),null)){
            IdeLinuxRunActivity activity=first.get();drain(activity);
            TypedValue floating=new TypedValue();activity.getTheme().resolveAttribute(android.R.attr.windowIsFloating,floating,true);
            assertNotEquals(0,floating.data);
            View root=activity.getWindow().getDecorView();
            find(root,activity.getString(R.string.ide_linux_hide)).performClick();
            assertFalse(activity.isFinishing());assertEquals(1,Service.starts);assertEquals(0,Service.stops);
            Intent back=Shadows.shadowOf(activity).getNextStartedActivity();assertEquals(IdeActivity.class.getName(),back.getComponent().getClassName());
            Button stop=(Button)find(root,activity.getString(R.string.ide_linux_stop));assertTrue(stop.isEnabled());
            stop.performClick();assertEquals(1,Service.stops);assertFalse(stop.isEnabled());
        }
    }
    @Test public void observedWindowSizeChangesDisplayWithoutResubmittingAndErrorsStayCompact()throws Exception {
        try(ActivityController<IdeLinuxRunActivity> first=create(launch("Example",UUID.randomUUID().toString()),null)){
            IdeLinuxRunActivity activity=first.get();drain(activity);assertEquals("640x480",Display.size);
            IdeJobStore store=new IdeJobStore(activity);Properties state=store.read();java.io.File job=store.directory(state.getProperty("id"));assertTrue(job.mkdirs());
            java.nio.file.Files.write(new java.io.File(job,IdeLinuxWindow.GEOMETRY_FILE).toPath(),"900x600\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            ReflectionHelpers.callInstanceMethod(activity,"poll");drain(activity);
            assertEquals("900x600",Display.size);assertEquals(1,Service.starts);
            state.setProperty("state","failed");state.setProperty("message","Build failed");store.write(state);
            ReflectionHelpers.callInstanceMethod(activity,"poll");drain(activity);
            Button stop=(Button)find(activity.getWindow().getDecorView(),activity.getString(R.string.ide_linux_stop));assertFalse(stop.isEnabled());
            TextView status=ReflectionHelpers.getField(activity,"status");assertFalse(status.getText().toString().contains("\n"));
            Bundle saved=new Bundle();first.saveInstanceState(saved);
            assertEquals(1,Service.starts);
        }
    }
    @Test public void reattachLoadsGeometryBeforeBindingWithoutResizingTheLiveProgram()throws Exception {
        String request=UUID.randomUUID().toString();Bundle saved=new Bundle();
        try(ActivityController<IdeLinuxRunActivity> first=create(launch("Example",request),null)) {
            drain(first.get());IdeJobStore store=new IdeJobStore(first.get());
            java.io.File job=store.directory(store.read().getProperty("id"));assertTrue(job.mkdirs());
            java.nio.file.Files.write(new java.io.File(job,IdeLinuxWindow.GEOMETRY_FILE).toPath(),"900x600\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            first.saveInstanceState(saved);
        }
        for(Bundle state:Arrays.asList(saved,null)) {
            Display.sizes.clear();
            try(ActivityController<IdeLinuxRunActivity> next=create(launch("Example",request),state)) {
                drain(next.get());assertFalse(Display.sizes.isEmpty());assertEquals("900x600",Display.sizes.get(0));assertEquals(1,Service.starts);
            }
        }
    }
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
