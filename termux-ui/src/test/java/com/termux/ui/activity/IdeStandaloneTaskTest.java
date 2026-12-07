package com.termux.ui.activity;

import android.os.Looper;
import android.system.Os;
import android.system.StructStat;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.appcompat.view.menu.MenuBuilder;
import com.termux.ui.R;
import com.termux.ui.ide.IdeJobStore;
import com.termux.ui.ide.IdeWorkspace;
import com.termux.ui.platform.IdePreference;
import java.io.File;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Implementation;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

/** Uses the real Activity page creation and task polling path, without installing tools. */
@RunWith(RobolectricTestRunner.class) @Config(sdk=30, shadows=IdeStandaloneTaskTest.RealFileSize.class) @LooperMode(LooperMode.Mode.PAUSED)
public class IdeStandaloneTaskTest {
    /** Robolectric's default fstat reports zero bytes for these real host log files. */
    @Implements(Os.class) public static class RealFileSize {
        @Implementation protected static StructStat fstat(FileDescriptor fd) throws android.system.ErrnoException {
            try {
                // The RandomAccessFile in IdeJobStore owns this descriptor; do not close it here.
                long size = new FileInputStream(fd).getChannel().size();
                return new StructStat(1, 1, 0, 1, 0, 0, 0, size, 0, 0, 0, 0, 0);
            } catch (java.io.IOException error) { throw new android.system.ErrnoException("fstat", android.system.OsConstants.EIO); }
        }
    }
    private ActivityController<IdeActivity> host;
    private IdeActivity activity;
    private IdeJobStore store;
    @Before public void create() throws Exception {
        host = Robolectric.buildActivity(IdeActivity.class);
        activity = host.get(); activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        IdePreference.setEnabled(activity, true);
        host.setup().visible(); store = new IdeJobStore(activity); drain();
    }
    @After public void destroy() { if (host != null) host.close(); }
    private void drain() throws Exception {
        ExecutorService io = ReflectionHelpers.getField(activity, "io");
        for (int i = 0; i < 3; i++) { io.submit(() -> {}).get(5, TimeUnit.SECONDS); Shadows.shadowOf(Looper.getMainLooper()).idle(); }
    }
    private void show(String method) throws Exception { ReflectionHelpers.callInstanceMethod(activity, method); drain(); }
    private Properties task(String operation, String state) throws Exception {
        Properties task = new Properties(); task.setProperty("id", UUID.randomUUID().toString());
        task.setProperty("operation", operation); task.setProperty("state", state);
        File folder = store.directory(task.getProperty("id")); assertTrue(folder.mkdir());
        Files.write(new File(folder, "output.log").toPath(), "Preparing tools\n".getBytes(StandardCharsets.UTF_8));
        assertEquals("Preparing tools\n", store.log(task));
        store.write(task); assertEquals(task.getProperty("id"), store.read().getProperty("id")); return task;
    }
    private Menu menu(Properties task) {
        Menu menu = new MenuBuilder(activity);
        ReflectionHelpers.callInstanceMethod(activity, "populateTaskMenu", ReflectionHelpers.ClassParameter.from(Menu.class, menu),
            ReflectionHelpers.ClassParameter.from(Properties.class, task));
        return menu;
    }
    private int oldRows(View view) {
        int count = view instanceof HorizontalScrollView ? 1 : 0;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) count += oldRows(((ViewGroup) view).getChildAt(i));
        return count;
    }
    private void drawLog() {
        ScrollView scroll = ReflectionHelpers.getField(activity, "pageScroll");
        // Keep the Activity's real viewport; shrinking it after a rendered frame creates a new scroll range.
        int left = scroll.getLeft(), top = scroll.getTop(), right = scroll.getRight(), bottom = scroll.getBottom();
        scroll.measure(View.MeasureSpec.makeMeasureSpec(right - left, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(bottom - top, View.MeasureSpec.EXACTLY));
        scroll.layout(left, top, right, bottom); scroll.getViewTreeObserver().dispatchOnPreDraw();
    }
    @Test public void welcomeToolsAndTaskDoNotCreateOldActionRowAndBackStillWorks() throws Exception {
        assertEquals(0, oldRows(activity.findViewById(android.R.id.content)));
        show("showPreferences"); assertEquals(0, oldRows(activity.findViewById(android.R.id.content)));
        task("prepare", "running"); show("showTask");
        assertEquals(0, oldRows(activity.findViewById(android.R.id.content)));
        Button more = ReflectionHelpers.getField(activity, "taskMenuButton");
        assertEquals(View.VISIBLE, more.getVisibility()); assertTrue(((TextView) ReflectionHelpers.getField(activity, "status")).getText().toString(), more.isEnabled());
        activity.getOnBackPressedDispatcher().onBackPressed(); drain();
        assertEquals(View.GONE, more.getVisibility()); assertNull(ReflectionHelpers.getField(activity, "taskLogFollower"));
    }
    @Test public void installationMenuUpdatesOnCompletionAndStaleCancelCannotCancelNewJob() throws Exception {
        Properties installing = task("prepare", "running"); show("showTask");
        ReflectionHelpers.callInstanceMethod(activity, "showTaskMenu");
        PopupMenu popup = ReflectionHelpers.getField(activity, "taskMenu"); assertNotNull(popup);
        Menu menu = popup.getMenu(); assertEquals(2, menu.size());
        assertNotNull(menu.findItem(android.R.string.cancel)); assertNotNull(menu.findItem(R.string.ide_export_build_log));
        assertFalse(menu.findItem(R.string.ide_export_build_log).isEnabled());
        MenuItem cancel = menu.findItem(android.R.string.cancel), export = menu.findItem(R.string.ide_export_build_log);
        show("refreshTask"); assertSame(cancel, menu.findItem(android.R.string.cancel)); assertSame(export, menu.findItem(R.string.ide_export_build_log));
        for (int absent : new int[]{R.string.ide_files, R.string.ide_export_apk, R.string.ide_git_open, R.string.ide_git_cleanup}) assertNull(menu.findItem(absent));
        Menu stale = menu(installing);
        installing.setProperty("state", "succeeded"); store.write(installing); show("refreshTask");
        assertNull(((TextView) ReflectionHelpers.getField(activity, "status")).getText().toString(), menu.findItem(android.R.string.cancel)); assertEquals(1, menu.size());
        assertTrue(menu.findItem(R.string.ide_export_build_log).isEnabled());
        task("prepare", "running"); stale.performIdentifierAction(android.R.string.cancel, 0);
        assertNull(Shadows.shadowOf(RuntimeEnvironment.getApplication()).getNextStartedService());
        show("showPreferences"); assertNull(ReflectionHelpers.getField(activity, "taskMenu"));
    }
    @Test public void cloneAndValidApkOperationsRemainAvailableOnlyWhenApplicable() throws Exception {
        Properties clone = task("clone", "succeeded"); clone.setProperty("cloneCleanup", "staging");
        Menu menu = menu(clone); assertNotNull(menu.findItem(R.string.ide_git_open)); assertNotNull(menu.findItem(R.string.ide_git_cleanup));
        clone.setProperty("state", "running"); menu = menu(clone);
        assertNull(menu.findItem(R.string.ide_git_open)); assertNull(menu.findItem(R.string.ide_git_cleanup));
        Properties build = task("build-action", "succeeded");
        File apk = new File(store.directory(build.getProperty("id")), "app.apk"); assertTrue(apk.createNewFile());
        build.setProperty("apk.count", "1"); build.setProperty("apk.0", apk.getPath());
        assertNotNull(menu(build).findItem(R.string.ide_export_apk));
        assertTrue(apk.delete()); assertNull(menu(build).findItem(R.string.ide_export_apk));
    }
    @Test public void realPollingFollowsLogsAndLeavingPageCancelsQueuedScroll() throws Exception {
        Properties installing = task("prepare", "running");
        StringBuilder output = new StringBuilder();
        for (int i = 0; i < 100; i++) output.append("Install package ").append(i).append('\n');
        File log = new File(store.directory(installing.getProperty("id")), "output.log");
        Files.write(log.toPath(), output.toString().getBytes(StandardCharsets.UTF_8));
        show("showTask"); drawLog(); ScrollView scroll = ReflectionHelpers.getField(activity, "pageScroll");
        assertTrue(((TextView) ReflectionHelpers.getField(activity, "status")).getText().toString(), scroll.getScrollY() > 0);
        assertFalse("y=" + scroll.getScrollY() + ", viewport=" + scroll.getHeight() + ", content=" + scroll.getChildAt(0).getBottom(), scroll.canScrollVertically(1));
        TextView text = ReflectionHelpers.getField(activity, "logView"); assertTrue(text.getText().toString().contains("Install package 99"));
        int bottom = scroll.getScrollY();
        Files.write(log.toPath(), (output + "Last package\n").getBytes(StandardCharsets.UTF_8)); show("refreshTask"); drawLog();
        assertTrue(scroll.getScrollY() > bottom); assertFalse(scroll.canScrollVertically(1));
        Files.write(log.toPath(), (output + "Last package\nDone\n").getBytes(StandardCharsets.UTF_8)); show("refreshTask");
        show("showPreferences"); scroll.scrollTo(0, 0); drawLog(); assertEquals(0, scroll.getScrollY());
    }
    @Test public void projectKeepsItsOwnWorkspaceToolbarAfterLegacyRowRemoval() throws Exception {
        IdeWorkspace workspace = ReflectionHelpers.getField(activity, "workspace");
        File project = workspace.project("Example"); assertTrue(project.mkdir());
        ReflectionHelpers.setField(activity, "directory", project); show("showDirectory");
        assertTrue(activity.findViewById(R.id.ide_workspace_toolbar).isShown());
        assertNotNull(activity.findViewById(R.id.ide_workspace_overflow));
        assertEquals(View.GONE, ((Button) ReflectionHelpers.getField(activity, "taskMenuButton")).getVisibility());
    }
}
