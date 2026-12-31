package com.termux.ui.activity;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.api.LocalGames;
import com.termux.ui.api.LocalGamesHost;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.ide.IdeBreakpointStore;
import com.termux.ui.ide.IdeBuildService;
import com.termux.ui.ide.IdeDebugSession;
import com.termux.ui.ide.IdeJobStore;
import com.termux.ui.ide.IdeLinuxProfile;
import com.termux.ui.ide.IdeLinuxTemplate;
import com.termux.ui.ide.IdeSupervisor;
import com.termux.ui.ide.IdeWorkspace;
import com.termux.ui.platform.IdePreference;
import com.termux.ui.wine.api.LaunchTasks;
import com.termux.ui.wine.data.FileLaunchTaskRepository;
import com.termux.ui.wine.domain.LaunchTask;
import java.io.File;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Predicate;
import org.junit.Test;
import org.junit.runner.RunWith;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.scrollTo;
import static androidx.test.espresso.matcher.ViewMatchers.isDisplayed;
import static androidx.test.espresso.matcher.ViewMatchers.withContentDescription;
import static org.hamcrest.Matchers.allOf;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeWineDebugUiTest {
    @Test(timeout = 160000) public void windowsTemplateHitsSourceBreakpointAndStepsInWine() throws Exception {
        runWineDebug(false);
    }

    @Test(timeout = 160000) public void stoppingPausedWindowsDebugReapsItsPrivatePrefix() throws Exception {
        runWineDebug(true);
    }

    private void runWineDebug(boolean stop) throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        IdeJobStore jobs = new IdeJobStore(app);
        assertFalse("An existing IDE task must be left alone", IdeJobStore.active(jobs.read()));
        reconcileExitedWineTasks(app);
        IdeWorkspace workspace = new IdeWorkspace(new File(app.getFilesDir(), "home/projects"));
        File project = IdeLinuxTemplate.create(workspace, "Wine Debug " + UUID.randomUUID().toString().substring(0, 8),
            IdeLinuxProfile.WINDOWS.type, app.getAssets()::open);
        File source = new File(project, "main.cpp");
        String code = "#include <windows.h>\n"
            + "int WINAPI wWinMain(HINSTANCE, HINSTANCE, PWSTR, int) {\n"
            + "    volatile int n = 7;\n"
            + "    n += 5;\n"
            + "    return n == 12 ? 0 : 1;\n"
            + "}\n";
        workspace.write(source, code);
        IdeBreakpointStore points = new IdeBreakpointStore(app, project);
        points.toggle(source, 4, code);
        SharedPreferences preferences = app.getSharedPreferences("termux_ide", 0);
        String shortcuts = preferences.getString("workspace_shortcuts", null);
        boolean enabled = IdePreference.isEnabled(app);
        try {
            IdePreference.setEnabled(app, true);
            assertTrue(preferences.edit().putString("workspace_shortcuts", "FILES,BUILD").commit());
            try (ActivityScenario<IdeWorkspaceActivity> scenario =
                     ActivityScenario.launch(IdeWorkspaceActivity.open(app, project.getName()))) {
                onView(allOf(withContentDescription(R.string.ide_build), isDisplayed())).perform(click());
                onView(withContentDescription(R.string.ide_debug_wine)).perform(scrollTo(), click());

                IdeDebugSession session = awaitPause(project, jobs, snapshot -> snapshot.line == 4
                    && variable(snapshot, "n", "0x7"));
                assertEquals(source.getCanonicalFile(), session.sources.resolve(session.snapshot().source));
                assertTrue(session.snapshot().bindings.get(source.getCanonicalPath() + ":4").startsWith("verified"));
                assertTrue(new File(project, "build/windows-x64-debug/Win32App.pdb").isFile());

                long firstPause = session.snapshot().pause;
                clickDebugControl(scenario, app, R.string.ide_debug_over);
                awaitPause(project, jobs, snapshot -> snapshot.pause > firstPause && snapshot.line == 5
                    && variable(snapshot, "n", "0xc"));

                int finishAction = stop ? R.string.ide_debug_stop : R.string.ide_debug_continue;
                clickDebugControl(scenario, app, finishAction);
                Properties task = awaitFinish(project, jobs, session);
                assertEquals(jobs.log(task), stop ? "cancelled" : "succeeded", task.getProperty("state"));
                File job = jobs.directory(task.getProperty("id"));
                assertTrue(IdeSupervisor.complete(job));
                assertFalse(new File(job, "wine-prefix").exists());
                assertFalse(new File(job, "wine-home").exists());
            }
        } finally {
            IdeBuildService.finishWorkspace(app, project.getName());
            for (IdeBreakpointStore.Point point : points.read()) points.remove(point);
            workspace.deleteProject(project);
            preferences.edit().remove("linux-target:" + project.getCanonicalPath())
                .putString("workspace_shortcuts", shortcuts).commit();
            IdePreference.setEnabled(app, enabled);
        }
    }

    private static void clickDebugControl(ActivityScenario<IdeWorkspaceActivity> scenario, Context app, int label) {
        String description = app.getString(label);
        long deadline = SystemClock.elapsedRealtime() + 5000;
        boolean[] clicked = {false};
        while (SystemClock.elapsedRealtime() < deadline && !clicked[0]) {
            scenario.onActivity(activity -> {
                View button = enabledControl(activity.getWindow().getDecorView(), description);
                if (button != null) clicked[0] = button.performClick();
            });
            if (!clicked[0]) SystemClock.sleep(50);
        }
        assertTrue("Debug control unavailable: " + description, clicked[0]);
    }

    private static View enabledControl(View view, String description) {
        CharSequence name = view.getContentDescription();
        if (name != null && description.contentEquals(name) && view.isShown() && view.isEnabled()) return view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                View button = enabledControl(group.getChildAt(i), description);
                if (button != null) return button;
            }
        }
        return null;
    }

    private static void reconcileExitedWineTasks(Context app) throws Exception {
        GameStoragePaths paths = new GameStoragePaths(app.getFilesDir());
        FileLaunchTaskRepository launches = new FileLaunchTaskRepository(paths.getLaunchTasksDirectory());
        boolean reconcile = false;
        for (LaunchTask launch : launches.list()) {
            if (launch.getState().isTerminal()) continue;
            File spec = new File(paths.getLaunchSpecsDirectory(), launch.getTaskId() + ".launchspec");
            assertEquals("An existing Wine session must be left alone",
                LocalGamesHost.LaunchProcessState.GONE,
                LocalGames.requireHost(app).launchProcessState(launch.getPid(), spec.getCanonicalPath()));
            reconcile = true;
        }
        if (!reconcile) return;
        app.startForegroundService(LaunchTasks.command(app, LaunchTasks.ACTION_RECONCILE, null));
        long deadline = SystemClock.elapsedRealtime() + 8000;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (launches.list().stream().allMatch(task -> task.getState().isTerminal())) return;
            SystemClock.sleep(200);
        }
        fail("Wine launch recovery did not finish");
    }

    private static boolean variable(IdeDebugSession.Snapshot snapshot, String name, String value) {
        for (int i = 0; i + 3 < snapshot.variables.size(); i += 4) {
            if (snapshot.variables.get(i).equals(name) && snapshot.variables.get(i + 1).startsWith(value + " ")) return true;
        }
        return false;
    }

    private static IdeDebugSession awaitPause(File project, IdeJobStore jobs, Predicate<IdeDebugSession.Snapshot> expected) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 75000;
        while (SystemClock.elapsedRealtime() < deadline) {
            IdeDebugSession session = IdeDebugSession.current();
            if (session != null && session.belongsTo(project)) {
                IdeDebugSession.Snapshot snapshot = session.snapshot();
                if (snapshot.ready && snapshot.paused && expected.test(snapshot)) return session;
            }
            Properties task = jobs.read();
            if (project.getName().equals(task.getProperty("project")) && !IdeJobStore.active(task)) break;
            SystemClock.sleep(100);
        }
        IdeDebugSession session = IdeDebugSession.current();
        IdeDebugSession.Snapshot snapshot = session != null && session.belongsTo(project) ? session.snapshot() : null;
        Properties task = jobs.read();
        fail((snapshot == null ? "No debug session" : "Debug " + snapshot.phase + " " + snapshot.message + " pause " + snapshot.pause + " "
            + snapshot.source + ":" + snapshot.line + " variables " + snapshot.variables + " bindings " + snapshot.bindings)
            + "\n" + task + "\n" + jobs.log(task));
        return null;
    }

    private static Properties awaitFinish(File project, IdeJobStore jobs, IdeDebugSession session) throws Exception {
        long deadline = SystemClock.elapsedRealtime() + 35000;
        Properties task;
        do {
            task = jobs.read();
            if (project.getName().equals(task.getProperty("project")) && session.request.equals(task.getProperty("linuxRequest"))
                    && !IdeJobStore.active(task)) return task;
            SystemClock.sleep(100);
        } while (SystemClock.elapsedRealtime() < deadline);
        IdeDebugSession.Snapshot snapshot = session.snapshot();
        throw new AssertionError("Wine debug task did not finish: " + snapshot.phase + " " + snapshot.message
            + " " + snapshot.source + ":" + snapshot.line + "\n" + task);
    }
}
