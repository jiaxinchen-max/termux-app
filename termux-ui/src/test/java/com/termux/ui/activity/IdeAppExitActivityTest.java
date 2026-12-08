package com.termux.ui.activity;

import android.os.Bundle;
import android.os.Looper;
import android.view.Menu;
import android.view.MenuItem;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.view.menu.MenuBuilder;
import com.termux.ui.R;
import com.termux.ui.api.LocalGames;
import com.termux.ui.api.LocalGamesHost;
import com.termux.ui.api.LocalGamesHostFactory;
import com.termux.ui.ide.*;
import com.termux.ui.platform.IdePreference;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowSystemClock;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30) @LooperMode(LooperMode.Mode.PAUSED)
public class IdeAppExitActivityTest {
    private ActivityController<IdeActivity> controller;
    private IdeActivity activity;
    private IdeWorkspace workspace;
    private LocalGamesHostFactory previousFactory;
    private int exits;
    private boolean failHost;

    @Before public void setup() throws Exception {
        previousFactory = ReflectionHelpers.getStaticField(LocalGames.class, "hostFactory");
        LocalGames.install(context -> new LocalGamesHost() {
            @Override public boolean isRuntimeAvailable() { return false; }
            @Override public void exitApp() {
                exits++;
                if (failHost) throw new IllegalStateException("host unavailable");
            }
        });
        controller = Robolectric.buildActivity(IdeActivity.class); activity = controller.get();
        activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        IdePreference.setEnabled(activity, true);
        controller.setup().visible(); drain();
        workspace = ReflectionHelpers.getField(activity, "workspace");
    }
    @After public void destroy() {
        if (controller != null) controller.close();
        ReflectionHelpers.setStaticField(LocalGames.class, "hostFactory", previousFactory);
    }
    private void invoke(String method) { ReflectionHelpers.callInstanceMethod(activity, method); }
    private IdeEditorSession session() { return ReflectionHelpers.getField(activity, "session"); }
    private AlertDialog closeDialog() { return ReflectionHelpers.getField(activity, "projectCloseDialog"); }
    private AlertDialog exitDialog() { return ReflectionHelpers.getField(activity, "appExitDialog"); }
    private void idle() { Shadows.shadowOf(Looper.getMainLooper()).idle(); }
    private void drain() throws Exception {
        ExecutorService io = ReflectionHelpers.getField(activity, "io");
        for (int i = 0; i < 3; i++) { io.submit(() -> {}).get(3, TimeUnit.SECONDS); idle(); }
    }
    private void click(AlertDialog dialog, int button) { dialog.getButton(button).performClick(); idle(); }
    private void back() { activity.getOnBackPressedDispatcher().onBackPressed(); idle(); }
    private File openProject() throws Exception {
        File project = workspace.project("ExitExample"); assertTrue(project.mkdir());
        ReflectionHelpers.setField(activity, "directory", project); invoke("showDirectory"); drain();
        return project;
    }
    private File draft(File project) throws Exception {
        File file = new File(project, "note.txt");
        Files.write(file.toPath(), "saved".getBytes(StandardCharsets.UTF_8));
        session().documents.put(file.getPath(), new IdeEditorSession.Document("draft", "saved"));
        return file;
    }
    private String read(File file) throws Exception { return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8); }
    private void settle() throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (session().projectClose != null && System.nanoTime() < until) {
            idle(); invoke("finishDocumentSave"); invoke("refreshProjectClose");
            if (session().projectClose != null && session().projectClose.state == IdeProjectClose.State.FAILED) break;
            Thread.sleep(5);
        }
        drain();
    }

    private void exitIde() {
        Menu menu = new MenuBuilder(activity);
        ReflectionHelpers.callInstanceMethod(activity, "addWorkspaceMenuItems", ReflectionHelpers.ClassParameter.from(Menu.class, menu));
        assertTrue(menu.performIdentifierAction(R.string.ide_exit_ide, 0));
    }
    private void assertWelcome() {
        assertEquals(workspace.root, ReflectionHelpers.getField(activity, "directory"));
        assertNull(ReflectionHelpers.getField(activity, "resourceProject"));
        assertNull(session().projectClose);
        assertEquals(0, exits);
    }

    @Test public void moreMenuEndsWithSeparateExitItemAndRunningDoorIcon() throws Exception {
        openProject(); Menu menu = new MenuBuilder(activity);
        ReflectionHelpers.callInstanceMethod(activity, "addWorkspaceMenuItems", ReflectionHelpers.ClassParameter.from(Menu.class, menu));
        MenuItem item = menu.getItem(menu.size() - 1);
        assertEquals(R.string.ide_exit_ide, item.getItemId()); assertEquals(2, item.getGroupId());
        assertEquals(activity.getString(R.string.ide_exit_ide), item.getTitle()); assertNotNull(item.getIcon());
        assertEquals(24, Math.round(item.getIcon().getIntrinsicWidth() / activity.getResources().getDisplayMetrics().density));
        assertTrue(menu.performIdentifierAction(R.string.ide_exit_ide, 0)); assertNotNull(closeDialog()); assertEquals(0, exits);
        Menu fileMenu = new MenuBuilder(activity);
        ReflectionHelpers.callInstanceMethod(activity, "addActions", ReflectionHelpers.ClassParameter.from(Menu.class, fileMenu), ReflectionHelpers.ClassParameter.from(boolean.class, false));
        assertNull(fileMenu.findItem(R.string.ide_exit_ide));
    }
    @Test public void cleanProjectConfirmationCanBeCancelled() throws Exception {
        File project = openProject(); exitIde();
        assertEquals(workspace.root, session().projectClose.directory);
        assertEquals(activity.getString(R.string.ide_project_close), closeDialog().getButton(AlertDialog.BUTTON_POSITIVE).getText());
        assertEquals(0, exits); closeDialog().cancel(); idle();
        assertNull(session().projectClose); assertEquals(project, ReflectionHelpers.getField(activity, "resourceProject")); assertEquals(0, exits);
    }
    @Test public void dirtyCancelAndOutsideCancellationPreserveDraftAndDisk() throws Exception {
        File project = openProject(), file = draft(project);
        exitIde();
        assertEquals(activity.getString(R.string.ide_save_and_close), closeDialog().getButton(AlertDialog.BUTTON_POSITIVE).getText());
        assertEquals(activity.getString(R.string.ide_discard_and_close), closeDialog().getButton(AlertDialog.BUTTON_NEUTRAL).getText());
        click(closeDialog(), AlertDialog.BUTTON_NEGATIVE);
        exitIde(); closeDialog().cancel(); idle();
        assertEquals("saved", read(file)); assertEquals("draft", session().documents.get(file.getPath()).text); assertEquals(0, exits);
    }
    @Test public void saveAndExitIdeWritesDraftAndReturnsToWelcome() throws Exception {
        File file = draft(openProject()); exitIde(); click(closeDialog(), AlertDialog.BUTTON_POSITIVE); settle();
        assertEquals("draft", read(file)); assertTrue(session().documents.isEmpty()); assertWelcome();
    }
    @Test public void discardAndExitLeavesFileAndToolchainInPlace() throws Exception {
        File project = openProject(), file = draft(project);
        exitIde(); click(closeDialog(), AlertDialog.BUTTON_NEUTRAL); settle();
        assertEquals("saved", read(file)); assertTrue(project.isDirectory()); assertTrue(session().documents.isEmpty()); assertWelcome();
    }
    @Test public void saveFailurePreventsCleanupAndExit() throws Exception {
        File project = openProject(), folder = new File(project, "folder"); assertTrue(folder.mkdir()); assertTrue(new File(folder, "keep").createNewFile());
        session().documents.put(folder.getPath(), new IdeEditorSession.Document("draft", "saved"));
        int[] cleanup = {0}; session().pendingCloseResources.add(deadline -> cleanup[0]++);
        exitIde(); click(closeDialog(), AlertDialog.BUTTON_POSITIVE); settle();
        assertEquals(0, exits); assertEquals(0, cleanup[0]); assertNull(session().projectClose);
        assertEquals(project, ReflectionHelpers.getField(activity, "resourceProject")); assertEquals("draft", session().documents.get(folder.getPath()).text);
    }
    @Test public void rotationKeepsExitIdeWaitingForProjectCleanup() throws Exception {
        openProject(); CountDownLatch release = new CountDownLatch(1), waiting = new CountDownLatch(1);
        session().pendingCloseResources.add(deadline -> { waiting.countDown(); if (!release.await(4, TimeUnit.SECONDS)) throw new TimeoutException(); });
        try {
            exitIde(); click(closeDialog(), AlertDialog.BUTTON_POSITIVE); drain();
            assertTrue(waiting.await(2, TimeUnit.SECONDS)); assertEquals(0, exits);
            IdeProjectClose receipt = session().projectClose;
            exitIde(); back(); assertSame(receipt, session().projectClose);
            controller.recreate(); activity = controller.get(); drain();
            assertSame(receipt, session().projectClose); assertEquals(0, exits);
            release.countDown(); settle(); assertWelcome();
        } finally { release.countDown(); }
    }
    @Test public void cleanupFailureCanRetryWithoutAnotherConfirmation() throws Exception {
        openProject(); int[] attempts = {0};
        session().pendingCloseResources.add(deadline -> { if (attempts[0]++ == 0) throw new IOException("pending cleanup"); });
        exitIde(); click(closeDialog(), AlertDialog.BUTTON_POSITIVE); settle();
        assertEquals(IdeProjectClose.State.FAILED, session().projectClose.state); assertEquals(0, exits);
        click(closeDialog(), AlertDialog.BUTTON_POSITIVE); settle(); assertWelcome(); assertEquals(2, attempts[0]);
    }
    @Test public void returnAfterCleanupFailureKeepsProjectOpen() throws Exception {
        File project = openProject(); int[] attempts = {0};
        session().pendingCloseResources.add(deadline -> { if (attempts[0]++ == 0) throw new IOException("pending cleanup"); });
        exitIde(); click(closeDialog(), AlertDialog.BUTTON_POSITIVE); settle(); click(closeDialog(), AlertDialog.BUTTON_NEGATIVE);
        assertNull(session().projectClose); assertEquals(project, ReflectionHelpers.getField(activity, "resourceProject"));
        ReflectionHelpers.callInstanceMethod(activity, "requestWorkspaceClose", ReflectionHelpers.ClassParameter.from(File.class, workspace.root), ReflectionHelpers.ClassParameter.from(int.class, 0));
        assertEquals(workspace.root, session().projectClose.directory);
        click(closeDialog(), AlertDialog.BUTTON_POSITIVE); settle(); assertEquals(0, exits); assertEquals(2, attempts[0]);
    }
    @Test public void coldRestorationRequiresExplicitRecoveryBeforeExit() throws Exception {
        openProject(); exitIde(); Bundle state = new Bundle(); controller.saveInstanceState(state);
        controller.pause().stop().destroy(); controller = null;
        controller = Robolectric.buildActivity(IdeActivity.class); activity = controller.get();
        activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        controller.create(state).start().resume().visible(); drain();
        assertEquals(IdeProjectClose.State.FAILED, session().projectClose.state);
        assertEquals(workspace.root, session().projectClose.directory); assertEquals(0, exits);
        click(closeDialog(), AlertDialog.BUTTON_NEGATIVE); drain(); assertEquals(0, exits); assertNull(session().projectClose);
    }
    @Test public void welcomeBackShowsToastThenExitsWithoutADialog() {
        back(); assertEquals(0, exits); assertNotNull(ReflectionHelpers.getField(activity, "exitToast"));
        assertNull(exitDialog());
        back(); assertEquals(1, exits); assertNull(exitDialog());
        assertNull(ReflectionHelpers.getField(activity, "exitToast"));
        back(); assertEquals(1, exits);
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }
    @Test public void rootBackTimeoutRequiresAnotherPress() {
        back(); ShadowSystemClock.advanceBy(Duration.ofMillis(2000)); back(); assertEquals(0, exits);
        back(); assertEquals(1, exits);
    }
    @Test public void backgroundingResetsBackWindow() throws Exception {
        back(); controller.pause().resume(); drain(); back(); assertEquals(0, exits);
        back(); assertEquals(1, exits);
    }
    @Test public void rotationResetsBackWindow() throws Exception {
        back(); controller.recreate(); activity = controller.get(); drain(); back(); assertEquals(0, exits);
        back(); assertEquals(1, exits);
    }
    @Test public void returningFromPreferencesDoesNotCountAsFirstExitBack() throws Exception {
        back(); invoke("showPreferences"); back(); drain(); assertEquals(0, exits);
        back(); assertEquals(0, exits); back(); assertEquals(1, exits);
    }
    @Test public void leavingProjectDoesNotCountAsFirstRootBack() throws Exception {
        openProject(); exitIde(); click(closeDialog(), AlertDialog.BUTTON_POSITIVE); settle(); assertWelcome();
        back(); assertEquals(0, exits); back(); assertEquals(1, exits);
    }
    @Test public void hostDispatchFailureCanReturnWithoutAutoExitAfterRotation() throws Exception {
        failHost = true; back(); back();
        assertEquals(1, exits); assertNotNull("retain dispatch failure", session().appExitFailure); assertNotNull("keep failure dialog owned", exitDialog());
        controller.recreate(); activity = controller.get(); drain(); assertEquals(1, exits); assertNotNull(exitDialog());
        click(exitDialog(), AlertDialog.BUTTON_NEGATIVE); drain(); assertNull(session().appExitFailure);
        assertFalse(ReflectionHelpers.getField(activity, "busy")); assertEquals(1, exits);
        failHost = false; back(); assertEquals(1, exits); back(); assertEquals(2, exits);
    }
    @Test @Config(qualifiers = "w780dp-h393dp-land")
    public void editorFullscreenAndToolPanelBackKeepTheirNavigationPriority() throws Exception {
        File file = draft(openProject());
        ReflectionHelpers.callInstanceMethod(activity, "openFile", ReflectionHelpers.ClassParameter.from(File.class, file),
            ReflectionHelpers.ClassParameter.from(String.class, null), ReflectionHelpers.ClassParameter.from(String.class, null));
        drain(); invoke("toggleEditorFullscreen");
        assertTrue(ReflectionHelpers.getField(activity, "editorFullscreen"));
        back(); assertFalse(ReflectionHelpers.getField(activity, "editorFullscreen")); assertNull(session().projectClose);
        invoke("showPreferences"); assertNotNull(ReflectionHelpers.getField(activity, "activePane"));
        back(); assertNull(ReflectionHelpers.getField(activity, "activePane")); assertNull(session().projectClose); assertEquals(0, exits);
    }
    @Test public void dirtyExitConfirmationSurvivesRotationWithoutImplicitApproval() throws Exception {
        File file = draft(openProject()); exitIde(); IdeProjectClose receipt = session().projectClose;
        controller.recreate(); activity = controller.get(); drain();
        assertSame(receipt, session().projectClose); assertEquals(workspace.root, receipt.directory); assertEquals(0, exits);
        click(closeDialog(), AlertDialog.BUTTON_NEGATIVE); assertEquals("saved", read(file)); assertEquals(0, exits);
        assertEquals("draft", session().documents.get(file.getPath()).text);
    }
    @Test public void coldRestorationCanReturnToWelcomeAfterExplicitRecoveryRetry() throws Exception {
        openProject(); exitIde(); Bundle state = new Bundle(); controller.saveInstanceState(state);
        controller.pause().stop().destroy(); controller = null;
        controller = Robolectric.buildActivity(IdeActivity.class); activity = controller.get();
        activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        controller.create(state).start().resume().visible(); drain();
        assertEquals(0, exits); assertEquals(IdeProjectClose.State.FAILED, session().projectClose.state);
        click(closeDialog(), AlertDialog.BUTTON_POSITIVE); settle(); assertWelcome();
    }
    @Test @Config(sdk=21) public void legacyAndroidExitIdeReturnsToWelcome() throws Exception {
        openProject(); exitIde(); click(closeDialog(), AlertDialog.BUTTON_POSITIVE); settle(); assertWelcome();
    }
}
