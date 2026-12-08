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

/** Real embedded panel/request lifecycle; only native display and process boundaries are replaced. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=26,shadows={IdeLinuxRunActivityTest.Display.class,IdeLinuxRunActivityTest.Service.class,IdeLinuxRunActivityTest.Lease.class,IdeLinuxConsoleTest.NativeSession.class})
public class IdeLinuxRunActivityTest {
    @Implements(X11SessionView.class) public static class Display extends org.robolectric.shadows.ShadowViewGroup {
        static String size;
        static final List<String> sizes=new ArrayList<>();
        @Implementation protected void __constructor__(Context context){}
        @Implementation protected void bind(AppCompatActivity host,String value,int rate,X11SessionView.Listener listener){size=value;sizes.add(value);}
        @Implementation protected void setEmbeddedHost(boolean value){}
        @Implementation protected void setEmbeddedViewport(boolean fit,int x,int y){}
        @Implementation protected void setPresentationVisible(boolean visible){}
        @Implementation protected void releaseEmbeddedInput(){}
        @Implementation protected View inputView(){return new View(RuntimeEnvironment.getApplication());}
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
    private static final class Host implements AutoCloseable {
        final ActivityController<AppCompatActivity> controller;
        IdeLinuxRunPanel panel;
        final java.util.List<IdeRunPresentation.Destination> presentations=new java.util.ArrayList<>();
        Host(Bundle launch) throws Exception {
            controller=Robolectric.buildActivity(AppCompatActivity.class);
            controller.get().setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            controller.create().start().resume();
            panel=new IdeLinuxRunPanel(controller.get(),launch,()->panel.show(false),()->{},destination->{presentations.add(destination);return true;});
            controller.get().setContentView(panel);panel.show(true);drain();
        }
        void drain() throws Exception {
            ExecutorService io=ReflectionHelpers.getField(panel,"io");
            for(int i=0;i<3;i++){io.submit(()->{}).get(5,TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle();}
        }
        void poll()throws Exception{ReflectionHelpers.callInstanceMethod(panel,"poll");drain();}
        @Override public void close(){panel.close();controller.pause().stop().destroy();}
    }
    private Bundle launch(String project,String request,String mode){
        Bundle b=new Bundle();b.putString("project",project);b.putString("target","app");b.putString("request",request);b.putString("linuxRunMode",mode);return b;
    }
    @Before public void reset(){Service.starts=0;Service.stops=0;Display.size=null;Display.sizes.clear();Lease.acquires=0;ReflectionHelpers.setStaticField(IdeLinuxConsole.class,"latest",null);IdeLinuxConsoleTest.NativeSession.starts=0;}
    private View find(View view,String description) {
        if(description.contentEquals(view.getContentDescription()==null?"":view.getContentDescription()))return view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){
            View result=find(((ViewGroup)view).getChildAt(i),description);if(result!=null)return result;
        }
        return null;
    }
    @Test public void consoleRecreationReattachesTheSamePtyWithoutResubmitting()throws Exception {
        String request=UUID.randomUUID().toString();Bundle saved;IdeLinuxConsole.Session session;
        try(Host first=new Host(launch("Console",request,"console"))){
            session=IdeLinuxConsoleTest.start(request);first.poll();
            assertNotNull(ReflectionHelpers.getField(first.panel,"terminal"));
            assertTrue(Display.sizes.isEmpty());assertEquals(0,Lease.acquires);
            first.panel.show(false);assertEquals(0,Service.stops);first.panel.show(true);
            saved=first.panel.save();
        }
        try(Host next=new Host(saved)){
            assertSame(session,IdeLinuxConsole.find(request));assertEquals(1,Service.starts);
            assertEquals(1,IdeLinuxConsoleTest.NativeSession.starts);
            assertNotNull(ReflectionHelpers.getField(next.panel,"terminal"));
            assertTrue(Display.sizes.isEmpty());assertEquals(0,Lease.acquires);
        }
    }
    @Test public void completedFastConsolePresentsOnceAndRecreationDoesNotStealFocus()throws Exception {
        String request=UUID.randomUUID().toString();Bundle saved;
        try(Host first=new Host(launch("Console",request,"console"))){
            first.panel.show(false);IdeJobStore store=new IdeJobStore(first.controller.get());Properties state=store.read();
            state.setProperty("linuxProgramStarted","true");state.setProperty("state","succeeded");state.setProperty("exit","0");store.write(state);
            java.io.File job=store.directory(state.getProperty("id"));assertTrue(job.mkdirs());IdeLinuxConsole.save(job,"quick output");
            first.poll();first.poll();
            assertEquals(java.util.Collections.singletonList(IdeRunPresentation.Destination.PROGRAM),first.presentations);
            saved=first.panel.save();
        }
        try(Host next=new Host(saved)){
            assertTrue(next.presentations.isEmpty());assertEquals(1,Service.starts);
            TextView output=ReflectionHelpers.getField(next.panel,"consolePlaceholder");assertTrue(output.getText().toString().contains("quick output"));
            assertTrue(output.isTextSelectable());assertNull(output.getTooltipText());
        }
    }
    @Test public void reopeningUsesRecordedTargetAndRunMode()throws Exception {
        String request=UUID.randomUUID().toString();
        try(Host first=new Host(launch("Console",request,"console"))){
            Context context=first.controller.get();java.io.File root=new java.io.File(context.getFilesDir(),"home/projects/Console");assertTrue(root.mkdirs());
            java.nio.file.Files.write(new java.io.File(root,"CMakeLists.txt").toPath(),new byte[0]);
            Bundle reopened=IdeLinuxRunPanel.prepare(context,"Console","another",false);
            assertEquals(request,reopened.getString("request"));assertEquals("app",reopened.getString("target"));
            assertEquals("console",reopened.getString("linuxRunMode"));assertEquals(1,Service.starts);
        }
    }
    @Test public void finishedConsoleKeepsOutputAndExitWithoutReplay()throws Exception {
        String request=UUID.randomUUID().toString();Bundle saved;
        try(Host first=new Host(launch("Console",request,"console"))){
            IdeLinuxConsole.Session session=IdeLinuxConsoleTest.start(request);first.poll();
            IdeLinuxConsoleTest.finish(session,7,"result\r\n");
            IdeJobStore store=new IdeJobStore(first.controller.get());Properties state=store.read();state.setProperty("state","failed");state.setProperty("exit","7");store.write(state);
            java.io.File job=store.directory(state.getProperty("id"));assertTrue(job.mkdirs());IdeLinuxConsole.save(job,"result\n");
            first.poll();assertNull(ReflectionHelpers.getField(first.panel,"terminal"));saved=first.panel.save();
        }
        try(Host next=new Host(saved)){
            TextView result=ReflectionHelpers.getField(next.panel,"consolePlaceholder");assertTrue(result.getText().toString().contains("result"));
            TextView status=ReflectionHelpers.getField(next.panel,"status");assertTrue(status.getText().toString().contains("7"));
            assertEquals(1,Service.starts);assertEquals(0,Lease.acquires);
        }
    }
    @Test public void graphicsHidesAndShowsWithoutStartingOrStoppingAnotherTask()throws Exception {
        try(Host host=new Host(launch("Example",UUID.randomUUID().toString(),"graphics"))){
            assertEquals(1,Service.starts);int binds=Display.sizes.size();
            for(int i=0;i<20;i++){host.panel.show(false);host.panel.show(true);}
            assertEquals(1,Service.starts);assertEquals(binds,Display.sizes.size());assertEquals(0,Service.stops);
            find(host.panel,host.controller.get().getString(R.string.ide_linux_hide)).performClick();assertEquals(View.GONE,host.panel.getVisibility());
            host.panel.show(true);Button stop=(Button)find(host.panel,host.controller.get().getString(R.string.ide_linux_stop));
            assertTrue(stop.isEnabled());stop.performClick();assertEquals(1,Service.stops);assertFalse(stop.isEnabled());
        }
    }
    @Test public void guestGeometryChangesWithoutRebuildingAndFinishedRequestNeverReplays()throws Exception {
        Bundle saved;
        try(Host host=new Host(launch("Example",UUID.randomUUID().toString(),"graphics"))){
            assertEquals("640x480",Display.size);
            IdeJobStore store=new IdeJobStore(host.controller.get());Properties state=store.read();java.io.File job=store.directory(state.getProperty("id"));assertTrue(job.mkdirs());
            java.nio.file.Files.write(new java.io.File(job,IdeLinuxWindow.GEOMETRY_FILE).toPath(),"900x600\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            host.poll();assertEquals("900x600",Display.size);assertEquals(1,Service.starts);
            state.setProperty("state","succeeded");store.write(state);host.poll();saved=host.panel.save();
            assertFalse((Boolean)ReflectionHelpers.getField(host.panel,"active"));
        }
        try(Host next=new Host(saved)){assertEquals(1,Service.starts);assertFalse(next.panel.isRunning());}
    }
    @Test public void failedBuildDoesNotCreateAnInputSession()throws Exception {
        try(Host host=new Host(launch("Console",UUID.randomUUID().toString(),"console"))){
            IdeJobStore store=new IdeJobStore(host.controller.get());Properties state=store.read();state.setProperty("state","failed");state.setProperty("message","Build failed");store.write(state);host.poll();
            assertNull(ReflectionHelpers.getField(host.panel,"terminal"));assertEquals(0,IdeLinuxConsoleTest.NativeSession.starts);assertEquals(0,Lease.acquires);
        }
    }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk=28)
    public void consoleHistoryStaysPutDuringOutputAndTypingResumesCaretFollowing() throws Exception {
        try(Host host=new Host(launch("Console",UUID.randomUUID().toString(),"console"))) {
            IdeLinuxConsole.Session session=IdeLinuxConsoleTest.start(host.panel.request());host.poll();
            com.termux.view.TerminalView terminal=ReflectionHelpers.getField(host.panel,"terminal");
            terminal.measure(View.MeasureSpec.makeMeasureSpec(640,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(480,View.MeasureSpec.EXACTLY));terminal.layout(0,0,640,480);
            byte[] lines=String.join("",Collections.nCopies(50,"line\r\n")).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            session.terminal.getEmulator().append(lines,lines.length);terminal.setTopRow(-5);
            Runnable update=ReflectionHelpers.getField(host.panel,"consoleChanged");update.run();
            assertEquals(-5,terminal.getTopRow());assertNull(terminal.getTextCursorRect());
            terminal.inputCodePoint(0,'x',false,false);
            assertEquals(0,terminal.getTopRow());assertNotNull(terminal.getTextCursorRect());
            assertNotNull(terminal.getTag(R.id.ide_ime_request));
        }
    }
    @Test public void restoredUnsubmittedPresentationCannotStartANewTask() throws Exception {
        Bundle restored=launch("Console",UUID.randomUUID().toString(),"console");restored.putBoolean("restoreOnly",true);
        try(Host host=new Host(restored)) {assertEquals(0,Service.starts);assertFalse(host.panel.isRunning());}
    }
    @Test public void legacyComponentForwardsIdentityAndFinishesWithoutDispatching() {
        Bundle launch=launch("Example",UUID.randomUUID().toString(),"console");
        Intent intent=new Intent(RuntimeEnvironment.getApplication(),IdeLinuxRunActivity.class).putExtras(launch);
        try(ActivityController<IdeLinuxRunActivity> controller=Robolectric.buildActivity(IdeLinuxRunActivity.class,intent)){
            controller.get().setTheme(R.style.Theme_TermuxLocalGames_LinuxRun);controller.create();
            Intent forwarded=Shadows.shadowOf(controller.get()).getNextStartedActivity();
            assertEquals(IdeWorkspaceActivity.class.getName(),forwarded.getComponent().getClassName());
            assertEquals(launch.getString("request"),forwarded.getBundleExtra("ide.embedded.run").getString("request"));
            assertTrue(controller.get().isFinishing());assertEquals(0,Service.starts);
        }
    }
}
