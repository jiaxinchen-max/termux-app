package com.termux.ui.activity;

import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import androidx.appcompat.app.AlertDialog;
import com.termux.ui.R;
import com.termux.ui.ide.*;
import com.termux.ui.platform.IdePreference;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30) @LooperMode(LooperMode.Mode.PAUSED)
public class IdeProjectCloseActivityTest {
    private ActivityController<IdeActivity> host;
    private IdeActivity activity;
    private IdeWorkspace workspace;
    private File project;
    @Before public void setup() throws Exception {
        host=Robolectric.buildActivity(IdeActivity.class); activity=host.get();
        activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar); IdePreference.setEnabled(activity,true);
        host.setup().visible(); drain(); workspace=ReflectionHelpers.getField(activity,"workspace");
        project=workspace.project("CloseExample"); assertTrue(project.mkdir());
        ReflectionHelpers.setField(activity,"directory",project); invoke("showDirectory"); drain();
    }
    @After public void destroy() { if(host!=null)host.close(); }
    private void invoke(String name) { ReflectionHelpers.callInstanceMethod(activity,name); }
    private IdeEditorSession session() { return ReflectionHelpers.getField(activity,"session"); }
    private AlertDialog dialog() { return ReflectionHelpers.getField(activity,"projectCloseDialog"); }
    private void drain() throws Exception {
        ExecutorService io=ReflectionHelpers.getField(activity,"io");
        for(int i=0;i<3;i++){io.submit(()->{}).get(3,TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle();}
    }
    private void request() {
        ReflectionHelpers.callInstanceMethod(activity,"requestWorkspaceClose",
            ReflectionHelpers.ClassParameter.from(File.class,workspace.root),ReflectionHelpers.ClassParameter.from(int.class,0));
    }
    private void settle() throws Exception {
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while(session().projectClose!=null && System.nanoTime()<until) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();invoke("finishDocumentSave");invoke("refreshProjectClose");Thread.sleep(5);
            if(session().projectClose!=null && session().projectClose.state==IdeProjectClose.State.FAILED){invoke("refreshProjectClose");break;}
        }
        drain();
    }
    private void click(int button) {
        assertEquals(View.VISIBLE,dialog().getButton(button).getVisibility()); dialog().getButton(button).performClick(); Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    private boolean hasSpinner(View view) {
        if(view instanceof ProgressBar)return true;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)if(hasSpinner(((ViewGroup)view).getChildAt(i)))return true;
        return false;
    }
    @Test public void cancelHasNoSideEffectsAndCrossProjectIdentityCommitsOnlyAfterClose() throws Exception {
        File next=workspace.project("Next");assertTrue(next.mkdir());
        ReflectionHelpers.setField(activity,"directory",next);invoke("showDirectory");
        assertEquals(project,ReflectionHelpers.getField(activity,"directory"));assertEquals(project,ReflectionHelpers.getField(activity,"resourceProject"));
        assertTrue(dialog().isShowing());click(AlertDialog.BUTTON_NEGATIVE);
        assertNull(session().projectClose);assertFalse(ReflectionHelpers.getField(activity,"busy"));
        ReflectionHelpers.setField(activity,"directory",next);invoke("showDirectory");click(AlertDialog.BUTTON_POSITIVE);settle();
        assertNull(session().projectClose);assertEquals(next,ReflectionHelpers.getField(activity,"resourceProject"));
        assertEquals(next,ReflectionHelpers.getField(activity,"directory"));
    }
    @Test public void sameProjectNavigationDoesNotCloseAndDirtyConfirmationIsSingleDialog() throws Exception {
        invoke("showDirectory");assertNull(dialog());
        File source=new File(project,"note.txt");session().documents.put(source.getPath(),new IdeEditorSession.Document("draft","saved"));
        request();assertEquals(activity.getString(R.string.ide_save_and_close),dialog().getButton(AlertDialog.BUTTON_POSITIVE).getText());
        assertEquals(activity.getString(R.string.ide_discard_and_close),dialog().getButton(AlertDialog.BUTTON_NEUTRAL).getText());
        dialog().cancel();Shadows.shadowOf(Looper.getMainLooper()).idle();assertEquals("draft",session().documents.get(source.getPath()).text);assertNull(session().projectClose);
    }
    @Test public void discardClosesOnlyAfterCleanupAndDoesNotWriteDraft() throws Exception {
        File source=new File(project,"note.txt");Files.write(source.toPath(),"saved".getBytes(StandardCharsets.UTF_8));
        session().documents.put(source.getPath(),new IdeEditorSession.Document("draft","saved"));
        request();click(AlertDialog.BUTTON_NEUTRAL);settle();
        assertNull(session().projectClose);assertTrue(session().documents.isEmpty());
        assertEquals("saved",new String(Files.readAllBytes(source.toPath()),StandardCharsets.UTF_8));
    }
    @Test public void saveThenCloseWritesAllDrafts() throws Exception {
        File source=new File(project,"note.txt");Files.write(source.toPath(),"saved".getBytes(StandardCharsets.UTF_8));
        session().documents.put(source.getPath(),new IdeEditorSession.Document("draft","saved"));
        request();click(AlertDialog.BUTTON_POSITIVE);settle();
        assertNull(session().projectClose);assertEquals("draft",new String(Files.readAllBytes(source.toPath()),StandardCharsets.UTF_8));
    }
    @Test public void failedSaveKeepsProjectAndDraftAndDoesNotBeginCleanup() throws Exception {
        File source=new File(project,"folder");assertTrue(source.mkdir());assertTrue(new File(source,"keep").createNewFile());
        session().documents.put(source.getPath(),new IdeEditorSession.Document("draft","saved"));
        request();click(AlertDialog.BUTTON_POSITIVE);settle();
        assertNull(session().projectClose);assertEquals(project,ReflectionHelpers.getField(activity,"resourceProject"));
        assertEquals("draft",session().documents.get(source.getPath()).text);assertFalse(ReflectionHelpers.getField(activity,"busy"));
    }
    @Test public void rotationKeepsOneCloseReceiptAndBlocksNavigationUntilItFinishes() throws Exception {
        CountDownLatch release=new CountDownLatch(1);
        IdeProjectClose close=new IdeProjectClose(project,workspace.root,0);
        close.start(deadline->{if(!release.await(4,TimeUnit.SECONDS))throw new TimeoutException();});
        session().projectClose=close;invoke("refreshProjectClose");
        assertTrue(hasSpinner(dialog().getWindow().getDecorView())); assertFalse(Shadows.shadowOf(dialog()).isCancelable());
        activity.getOnBackPressedDispatcher().onBackPressed();assertSame(close,session().projectClose);
        host.recreate();activity=host.get();drain();
        assertSame(close,session().projectClose);assertEquals(project,ReflectionHelpers.getField(activity,"directory"));
        assertTrue(hasSpinner(dialog().getWindow().getDecorView()));release.countDown();settle();
        assertNull(session().projectClose);assertEquals(workspace.root,ReflectionHelpers.getField(activity,"directory"));
    }
    @Test public void failedCloseKeepsDraftAndCanRetryWithoutNewRequest() throws Exception {
        File source=new File(project,"note.txt");session().documents.put(source.getPath(),new IdeEditorSession.Document("draft","saved"));
        int[] attempts={0};IdeProjectClose close=new IdeProjectClose(project,workspace.root,0);
        close.start(deadline->{if(attempts[0]++==0)throw new IOException("cleanup pending");});session().projectClose=close;
        settle();assertEquals(IdeProjectClose.State.FAILED,close.state);assertEquals(project,ReflectionHelpers.getField(activity,"resourceProject"));
        assertEquals("draft",session().documents.get(source.getPath()).text);
        click(AlertDialog.BUTTON_POSITIVE);settle();assertNull("state="+close.state+" attempts="+attempts[0]+" failure="+close.failure,session().projectClose);assertEquals(2,attempts[0]);
    }
    @Test public void confirmationSurvivesRotationAndCancelRestoresEditingState() throws Exception {
        request(); IdeProjectClose close=session().projectClose;
        host.recreate();activity=host.get();drain();
        assertSame(close,session().projectClose);assertTrue(dialog().isShowing());
        click(AlertDialog.BUTTON_NEGATIVE);assertNull(session().projectClose);
        assertFalse(ReflectionHelpers.getField(activity,"busy"));assertEquals(project,ReflectionHelpers.getField(activity,"resourceProject"));
    }
    @Test public void returningAfterFailureKeepsResourcesOwnedForNextClose() throws Exception {
        int[] attempts={0};IdeProjectClose close=new IdeProjectClose(project,workspace.root,0);
        close.start(deadline->{if(attempts[0]++==0)throw new IOException("pending");});session().projectClose=close;
        settle();click(AlertDialog.BUTTON_NEGATIVE);
        assertNull(session().projectClose);assertEquals(1,session().pendingCloseResources.size());assertFalse(ReflectionHelpers.getField(activity,"busy"));
        request();click(AlertDialog.BUTTON_POSITIVE);settle();
        assertNull(session().projectClose);assertEquals(2,attempts[0]);assertTrue(session().pendingCloseResources.isEmpty());
    }
    @Test public void existingDeleteConfirmationClosesBeforeDeletingWithoutSecondConfirmation() throws Exception {
        assertTrue(new File(project,"keep.txt").createNewFile());
        ReflectionHelpers.callInstanceMethod(activity,"deleteProject",ReflectionHelpers.ClassParameter.from(File.class,project));
        AlertDialog deletion=ReflectionHelpers.getField(activity,"deleteProjectDialog");
        deletion.getButton(AlertDialog.BUTTON_POSITIVE).performClick();Shadows.shadowOf(Looper.getMainLooper()).idle();
        settle();assertFalse(project.exists());assertNull(session().projectClose);
        assertNull(ReflectionHelpers.getField(activity,"resourceProject"));assertEquals(workspace.root,ReflectionHelpers.getField(activity,"directory"));
    }
    @Test @Config(sdk=21) public void legacyEditorCanCancelAndCloseWithoutNativeProcesses() throws Exception {
        request();click(AlertDialog.BUTTON_NEGATIVE);assertNull(session().projectClose);
        assertEquals(project,ReflectionHelpers.getField(activity,"resourceProject"));
        request();click(AlertDialog.BUTTON_POSITIVE);settle();
        assertNull(session().projectClose);assertEquals(workspace.root,ReflectionHelpers.getField(activity,"directory"));
    }
    @Test public void leavingIdeClearsClosedWorkspaceBeforeNavigationAndReturning() throws Exception {
        ReflectionHelpers.callInstanceMethod(activity,"requestWorkspaceClose",
            ReflectionHelpers.ClassParameter.from(File.class,project),
            ReflectionHelpers.ClassParameter.from(int.class,R.id.local_games_navigation_library));
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        click(AlertDialog.BUTTON_POSITIVE);settle();
        assertNull(session().projectClose);assertEquals(workspace.root,ReflectionHelpers.getField(activity,"directory"));
        assertNull(ReflectionHelpers.getField(activity,"resourceProject"));assertFalse(ReflectionHelpers.getField(activity,"inWorkspace"));
        assertNotNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }
    @Test public void processRestoredCloseRequiresRetryAndDoesNotResumeOldRun() throws Exception {
        request();android.os.Bundle state=new android.os.Bundle();host.saveInstanceState(state);
        host.pause().stop().destroy();host=null;
        host=Robolectric.buildActivity(IdeActivity.class);activity=host.get();
        activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        host.create(state).start().resume().visible();drain();
        assertNotNull(session().projectClose);assertEquals(IdeProjectClose.State.FAILED,session().projectClose.state);
        assertEquals(project,ReflectionHelpers.getField(activity,"directory"));
        assertNull(Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService());
        click(AlertDialog.BUTTON_POSITIVE);settle();
        assertNull(session().projectClose);assertEquals(workspace.root,ReflectionHelpers.getField(activity,"directory"));
    }

}
