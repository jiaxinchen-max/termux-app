package com.termux.ui.activity;

import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.view.Menu;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.view.menu.MenuBuilder;

import com.termux.ui.R;
import com.termux.ui.ide.IdeWorkspace;
import com.termux.ui.platform.IdePreference;

import java.io.File;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, qualifiers = "port")
public class IdeWorkspaceActivityTest {
    @Test public void projectOpensInSeparateActivityAndCloseRestoresWelcomeNavigation() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        IdePreference.setEnabled(context, true);
        IdeWorkspace files = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        File project = files.project("IndependentWorkbench");
        assertTrue(project.mkdir());
        try (ActivityController<IdeActivity> welcomeHost = Robolectric.buildActivity(IdeActivity.class)) {
            IdeActivity welcome = welcomeHost.setup().get();
            drain(welcome);
            assertEquals(View.VISIBLE, welcome.findViewById(R.id.local_games_navigation).getVisibility());
            ArrayList<View> rows = new ArrayList<>();
            welcome.findViewById(android.R.id.content).findViewsWithText(
                rows, project.getName(), View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
            rows.removeIf(row -> !project.getName().contentEquals(row.getContentDescription()));
            assertEquals(1, rows.size());
            assertTrue(rows.get(0).performClick());
            Intent launch = Shadows.shadowOf(welcome).getNextStartedActivity();
            assertEquals(IdeWorkspaceActivity.class.getName(), launch.getComponent().getClassName());
            assertEquals(project.getName(), launch.getStringExtra(IdeWorkspaceActivity.EXTRA_PROJECT));
            assertNull(ReflectionHelpers.getField(welcome, "resourceProject"));

            try (ActivityController<IdeWorkspaceActivity> workbench =
                     Robolectric.buildActivity(IdeWorkspaceActivity.class, launch)) {
                IdeWorkspaceActivity activity = workbench.setup().get();
                assertWorkbench(activity, project);
                workbench.recreate();
                activity = workbench.get();
                assertWorkbench(activity, project);
                TextView status = ReflectionHelpers.getField(activity, "status");
                status.performClick();
                assertNotNull(ReflectionHelpers.getField(activity, "logView"));
                assertNull(activity.findViewById(R.id.local_games_navigation));
                drain(activity);

                Menu menu = new MenuBuilder(activity);
                ReflectionHelpers.callInstanceMethod(activity, "addWorkspaceMenuItems",
                    ReflectionHelpers.ClassParameter.from(Menu.class, menu));
                assertTrue(menu.performIdentifierAction(R.string.ide_exit_ide, 0));
                AlertDialog dialog = ReflectionHelpers.getField(activity, "projectCloseDialog");
                assertNotNull(dialog);
                assertTrue(dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick());
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
                while (!activity.isFinishing() && System.nanoTime() < deadline) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle();
                    ReflectionHelpers.callInstanceMethod(activity, "refreshProjectClose");
                    if (!activity.isFinishing()) Thread.sleep(10);
                }
                assertTrue(activity.isFinishing());
                Intent back = Shadows.shadowOf(activity).getNextStartedActivity();
                assertEquals(IdeActivity.class.getName(), back.getComponent().getClassName());
                welcomeHost.newIntent(back);
                drain(welcome);
                assertEquals(View.VISIBLE, welcome.findViewById(R.id.local_games_navigation).getVisibility());
                assertNull(Shadows.shadowOf(welcome).getNextStartedActivity());
            }
        }
    }

    private static void assertWorkbench(IdeWorkspaceActivity activity, File project) {
        assertNull(activity.findViewById(R.id.ui_navigation_content));
        assertNull(activity.findViewById(R.id.local_games_navigation));
        assertEquals(project, ReflectionHelpers.getField(activity, "resourceProject"));
        assertNotNull(ReflectionHelpers.getField(activity, "workspaceToolbar"));
    }

    private static void drain(IdeActivity activity) throws Exception {
        ExecutorService io = ReflectionHelpers.getField(activity, "io");
        for (int i = 0; i < 3; i++) {
            io.submit(() -> {}).get(5, TimeUnit.SECONDS);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
        }
    }
}
