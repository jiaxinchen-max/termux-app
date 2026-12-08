package com.termux.app;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.SystemClock;

import androidx.test.core.app.ActivityScenario;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;

import com.termux.ui.activity.IdeActivity;
import com.termux.ui.activity.IdeWorkspaceActivity;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/** Follows the workbench opened by the welcome page in the scenario's task. */
final class IdeActivityScenario implements AutoCloseable {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final ActivityScenario<IdeActivity> welcome;
    private int taskId;

    private IdeActivityScenario(Intent intent) {
        welcome = ActivityScenario.launch(intent);
        welcome.onActivity(activity -> taskId = activity.getTaskId());
    }

    static IdeActivityScenario launch(Intent intent) {
        return new IdeActivityScenario(intent);
    }

    void onActivity(ActivityScenario.ActivityAction<IdeActivity> action) {
        instrumentation.waitForIdleSync();
        AtomicBoolean handled = new AtomicBoolean();
        instrumentation.runOnMainSync(() -> {
            IdeWorkspaceActivity workbench = workbench();
            if (workbench != null) {
                action.perform(workbench);
                handled.set(true);
            }
        });
        if (!handled.get()) welcome.onActivity(action);
    }

    void recreate() {
        instrumentation.waitForIdleSync();
        AtomicReference<IdeWorkspaceActivity> previous = new AtomicReference<>();
        instrumentation.runOnMainSync(() -> {
            IdeWorkspaceActivity workbench = workbench();
            previous.set(workbench);
            if (workbench != null) workbench.recreate();
        });
        if (previous.get() == null) {
            welcome.recreate();
            return;
        }
        long deadline = SystemClock.uptimeMillis() + 10_000;
        AtomicReference<IdeWorkspaceActivity> resumed = new AtomicReference<>();
        while (SystemClock.uptimeMillis() < deadline) {
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() -> resumed.set(workbenchIn(Stage.RESUMED)));
            if (resumed.get() != null && resumed.get() != previous.get()) return;
            SystemClock.sleep(20);
        }
        throw new AssertionError("Recreated IDE workbench did not resume");
    }

    @Override public void close() {
        instrumentation.waitForIdleSync();
        instrumentation.runOnMainSync(() -> {
            IdeWorkspaceActivity workbench = workbench();
            if (workbench != null) workbench.finish();
        });
        welcome.close();
    }

    private IdeWorkspaceActivity workbench() {
        for (Stage stage : new Stage[]{Stage.RESUMED, Stage.PAUSED, Stage.STARTED, Stage.STOPPED, Stage.CREATED}) {
            IdeWorkspaceActivity activity = workbenchIn(stage);
            if (activity != null) return activity;
        }
        return null;
    }

    private IdeWorkspaceActivity workbenchIn(Stage stage) {
        for (android.app.Activity activity : ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(stage)) {
            if (activity instanceof IdeWorkspaceActivity && activity.getTaskId() == taskId && !activity.isFinishing())
                return (IdeWorkspaceActivity) activity;
        }
        return null;
    }
}
