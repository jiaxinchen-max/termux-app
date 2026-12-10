package com.termux.ui.activity;

import android.content.Context;
import android.os.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.SeekBar;
import androidx.appcompat.app.AlertDialog;
import com.termux.ui.R;
import com.termux.ui.ide.*;
import com.termux.ui.platform.IdePreference;
import java.io.*;
import java.nio.file.Files;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

/** Real editor events, scheduler and Handler; transport is replaced and background prewarm is isolated. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=30, shadows={IdeCompletionDelayActivityTest.CompletionTransport.class, IdeCompletionDelayActivityTest.NoBackgroundPrewarm.class})
@LooperMode(LooperMode.Mode.PAUSED)
public class IdeCompletionDelayActivityTest {
    // These tests count typing-triggered requests. Prewarm lifecycle has separate real-session coverage.
    @Implements(IdeNativeLanguageClient.LanguageSession.class)
    public static class NoBackgroundPrewarm {
        @Implementation protected void prewarm(Context context, IdeCompletionSnapshot snapshot) { }
    }
    @Implements(IdeNativeLanguageClient.class)
    public static class CompletionTransport {
        static final AtomicInteger calls = new AtomicInteger();
        static CountDownLatch requested;
        static volatile boolean indexPending;
        @Implementation protected JSONObject request(Context context, File project, File file, String text,
                long version, int offset, JSONArray documents, String operation) throws JSONException { return response(); }
        @Implementation protected JSONObject request(Context context, File project, File file, String text,
                long version, int offset, JSONArray documents, String operation, JSONArray fields) throws JSONException { return response(); }
        private static JSONObject response() throws JSONException {
            calls.incrementAndGet(); requested.countDown(); return new JSONObject().put("completions", new JSONArray()).put("completionIndexPending", indexPending);
        }
    }
    private ActivityController<IdeActivity> host;
    private IdeActivity activity;
    private File project;
    private IdeCodeEditor editor;
    @Before public void setup() throws Exception {
        CompletionTransport.calls.set(0); CompletionTransport.requested=new CountDownLatch(1); CompletionTransport.indexPending=false;
        host=Robolectric.buildActivity(IdeActivity.class); activity=host.get();
        activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar); IdePreference.setEnabled(activity,true);
        new IdeEditorSettings().save(activity); setDelay(200);
        host.setup().visible(); drain();
        Handler handler=ReflectionHelpers.getField(activity,"handler"); handler.removeCallbacks(ReflectionHelpers.getField(activity,"poll"));
        IdeWorkspace workspace=ReflectionHelpers.getField(activity,"workspace"); project=workspace.project("DelayExample"); assertTrue(project.mkdir());
        for(String file:Arrays.asList("gradlew","settings.gradle","build.gradle"))Files.write(new File(project,file).toPath(),new byte[0]);
        Files.write(new File(project,IdeLinuxProject.MARKER).toPath(),"{\"version\":2,\"environment\":\"termux-native\",\"type\":\"java-console\"}".getBytes("UTF-8"));
        ReflectionHelpers.setField(activity,"directory",project); call("showDirectory"); drain(); open("Example.java");
    }
    @After public void close() { if(host!=null)host.close(); }
    private void drain() throws Exception {
        ExecutorService io=ReflectionHelpers.getField(activity,"io");
        for(int i=0;i<3;i++){io.submit(()->{}).get(4,TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle();}
    }
    private void open(String name) throws Exception {
        File file=new File(project,name); file.getParentFile().mkdirs();
        String source=name.endsWith(".xml")?"<LinearLayout android:":"class Example { int field; }";
        Files.write(file.toPath(),source.getBytes("UTF-8"));
        ReflectionHelpers.callInstanceMethod(activity,"openFile",ReflectionHelpers.ClassParameter.from(File.class,file),
            ReflectionHelpers.ClassParameter.from(String.class,null),ReflectionHelpers.ClassParameter.from(String.class,null));
        drain(); editor=ReflectionHelpers.getField(activity,"editor");
        for(int i=0;i<200&&!editor.isEditable();i++){Thread.sleep(10);Shadows.shadowOf(Looper.getMainLooper()).idle();}
        assertTrue(editor.isEditable()); editor.setSelection(name.endsWith(".xml")?source.length():source.indexOf("field")+5); editor.requestFocus();
    }
    private void call(String method) { ReflectionHelpers.callInstanceMethod(activity,method); }
    private void setDelay(int value) { IdeEditorSettings settings=IdeEditorSettings.load(activity); settings.completionDelayMillis=value; settings.save(activity); }
    private void input() { editor.commitText("x",false); }
    private void idle(long millis) { Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis)); }
    private IdeAutoDiagnostics<?,?> engine() { return ReflectionHelpers.getField(activity,"automaticCompletion"); }
    private long wakeup() { return ReflectionHelpers.getField(activity,"automaticCompletionWakeupAt"); }
    private void requestArrived() throws Exception {
        assertTrue("Native transport should be requested",CompletionTransport.requested.await(3,TimeUnit.SECONDS));
        assertEquals(1,CompletionTransport.calls.get());
    }
    @Test public void minimumDelayStartsBeforeTheExistingHalfSecondPoll() throws Exception {
        input(); long due=wakeup(); assertEquals(SystemClock.uptimeMillis()+200,due);
        idle(199); assertEquals(0,CompletionTransport.calls.get()); assertEquals(IdeAutoDiagnostics.State.WAITING,engine().state());
        idle(1); requestArrived(); assertEquals(-1,wakeup());
        for (int i = 0; i < 100 && engine().state() != IdeAutoDiagnostics.State.READY; i++) {
            Thread.sleep(5); Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
        assertEquals("Ready notification must arrive without the half-second poll", IdeAutoDiagnostics.State.READY, engine().state());
    }
    private void consumeReady() throws Exception {
        for (int i = 0; i < 200 && engine().state() != IdeAutoDiagnostics.State.READY; i++) {
            Thread.sleep(5); Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
        assertEquals(IdeAutoDiagnostics.State.READY, engine().state());
    }
    @Test public void backgroundIndexRefreshesCurrentInputThenStopsQuerying() throws Exception {
        CompletionTransport.indexPending=true; input(); idle(200); requestArrived(); consumeReady();
        CompletionTransport.indexPending=false; CompletionTransport.requested=new CountDownLatch(1);
        idle(299); assertEquals(1,CompletionTransport.calls.get());
        idle(1); assertEquals(SystemClock.uptimeMillis()+200,wakeup());
        idle(200); assertTrue(CompletionTransport.requested.await(3,TimeUnit.SECONDS)); consumeReady();
        assertEquals(2,CompletionTransport.calls.get()); idle(5000); assertEquals(2,CompletionTransport.calls.get());
    }
    @Test public void editingBeforeIndexRefreshDiscardsTheOldRefreshDeadline() throws Exception {
        CompletionTransport.indexPending=true; input(); idle(200); requestArrived(); consumeReady();
        CompletionTransport.indexPending=false; CompletionTransport.requested=new CountDownLatch(1);
        input(); idle(200); assertTrue(CompletionTransport.requested.await(3,TimeUnit.SECONDS)); consumeReady();
        assertEquals(2,CompletionTransport.calls.get()); idle(5000); assertEquals(2,CompletionTransport.calls.get());
    }
    @Test public void newerInputReplacesDeadlineAndOnlyLatestRequestStarts() throws Exception {
        input(); long first=wakeup(); idle(150); input();
        assertTrue(wakeup() >= first+150); assertEquals(SystemClock.uptimeMillis()+200,wakeup());
        idle(wakeup()-SystemClock.uptimeMillis()-1); assertEquals(0,CompletionTransport.calls.get());
        idle(1); requestArrived(); assertEquals(-1,wakeup());
    }
    @Test public void xmlUsesSharedDelayAndIndependentLanguageSwitch() throws Exception {
        IdeEditorSettings settings=IdeEditorSettings.load(activity);settings.automaticJavaCompletion=false;settings.completionDelayMillis=300;settings.save(activity);
        input(); assertEquals(-1,wakeup()); idle(500); assertEquals(0,CompletionTransport.calls.get());
        open("res/layout/main.xml"); input(); assertEquals(SystemClock.uptimeMillis()+300,wakeup());
        idle(299); assertEquals(0,CompletionTransport.calls.get()); idle(1); requestArrived();
    }
    @Test public void confirmingSettingsCancelsOldInputAndOnlyNewInputUsesNewDelay() throws Exception {
        input(); call("showEditorSettings"); drain();
        AlertDialog dialog=ReflectionHelpers.getField(activity,"settingsDialog"); assertNotNull(dialog);
        ((SeekBar)dialog.findViewById(R.id.ide_completion_delay)).setProgress(48);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(5000,IdeEditorSettings.load(activity).completionDelayMillis); assertEquals(-1,wakeup());
        idle(5000); assertEquals(0,CompletionTransport.calls.get());
        editor.requestFocus();input(); assertEquals(SystemClock.uptimeMillis()+5000,wakeup());
        idle(4999); assertEquals(0,CompletionTransport.calls.get()); idle(1); requestArrived();
    }
    @Test public void resettingSettingsClearsPendingInputAndRestoresFastDefault() throws Exception {
        setDelay(5000); input(); call("showEditorSettings"); drain();
        AlertDialog dialog=ReflectionHelpers.getField(activity,"settingsDialog");
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick(); Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(300,IdeEditorSettings.load(activity).completionDelayMillis); assertEquals(-1,wakeup());
        idle(5000); assertEquals(0,CompletionTransport.calls.get());
        editor.requestFocus(); input(); assertEquals(SystemClock.uptimeMillis()+300,wakeup());
    }
    @Test public void selectionCancelsWakeupAndDoesNotReplayInput() {
        input(); editor.restoreSelection(0,2); assertEquals(-1,wakeup());
        idle(1000); assertEquals(0,CompletionTransport.calls.get());
    }
    @Test public void losingFocusCancelsWakeup() {
        input(); editor.clearFocus(); assertEquals(-1,wakeup());
        idle(1000); assertEquals(0,CompletionTransport.calls.get());
    }
    @Test public void changingFileCancelsOldWakeup() throws Exception {
        input(); open("Other.java"); assertEquals(-1,wakeup());
        idle(1000); assertEquals(0,CompletionTransport.calls.get());
    }
    @Test public void closingProjectClearsDeadlineBeforeResourcesAreReleased() throws Exception {
        input(); IdeWorkspace workspace=ReflectionHelpers.getField(activity,"workspace");
        ReflectionHelpers.callInstanceMethod(activity,"requestWorkspaceClose",
            ReflectionHelpers.ClassParameter.from(File.class,workspace.root),ReflectionHelpers.ClassParameter.from(int.class,0));
        AlertDialog dialog=ReflectionHelpers.getField(activity,"projectCloseDialog");
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick(); Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(-1,wakeup()); idle(1000); assertEquals(0,CompletionTransport.calls.get());
        IdeEditorSession session=ReflectionHelpers.getField(activity,"session");
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(session.projectClose!=null&&System.nanoTime()<deadline) {
            call("refreshProjectClose"); Shadows.shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(5);
        }
        assertNull(session.projectClose); assertNull(ReflectionHelpers.getField(activity,"editor")); assertEquals(-1,wakeup());
    }
    @Test public void pauseAndDestroyRemoveCallbackAndReleaseItWithoutQuery() {
        input(); host.pause(); assertEquals(-1,wakeup()); idle(1000); assertEquals(0,CompletionTransport.calls.get());
        host.stop().destroy(); host=null; assertEquals(-1,wakeup());
        idle(1000); assertEquals(0,CompletionTransport.calls.get());
    }
    @Test public void composingTextWaitsWithoutRepostingAnExpiredDeadline() throws Exception {
        // Exercise the composition guard even for an IME that supplies a composing region.
        editor.getProps().disallowSuggestions=false;
        InputConnection connection=editor.onCreateInputConnection(new EditorInfo());
        connection.setComposingText("x",1); assertTrue(editor.hasComposingText());
        idle(200); assertEquals(0,CompletionTransport.calls.get()); assertEquals(-1,wakeup());
        idle(1000); assertEquals(0,CompletionTransport.calls.get());
        connection.finishComposingText(); call("tickAutomaticCompletion"); requestArrived();
    }
    @Test public void disabledNativeCompletionDoesNotLaunchRequestsOrScheduleWakeups() throws Exception {
        IdeEditorSettings settings=IdeEditorSettings.load(activity); settings.automaticNativeCompletion=false;settings.save(activity);
        open("solutions/p0001.cpp"); input();
        assertEquals(-1,wakeup()); assertEquals(IdeAutoDiagnostics.State.DISABLED,engine().state());
        idle(5000); assertEquals(0,CompletionTransport.calls.get());
    }
    @Test public void manualCompletionIgnoresAutomaticSwitchesAndDelay() throws Exception {
        IdeEditorSettings settings=IdeEditorSettings.load(activity);settings.automaticJavaCompletion=false;
        settings.automaticXmlCompletion=false;settings.completionDelayMillis=5000;settings.save(activity);
        input(); long before=SystemClock.uptimeMillis(); assertEquals(-1,wakeup());
        ReflectionHelpers.callInstanceMethod(activity,"runWorkspaceAction",ReflectionHelpers.ClassParameter.from(IdeWorkspaceToolbar.Action.class,IdeWorkspaceToolbar.Action.JAVA_COMPLETE));
        drain(); requestArrived(); assertTrue(SystemClock.uptimeMillis()-before < 200); assertEquals(-1,wakeup());
    }
}
