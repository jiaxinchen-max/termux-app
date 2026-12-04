package com.termux.ui.activity;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.widget.*;
import com.termux.ui.R;
import com.termux.ui.ide.IdeGradleBuildPlan;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=26)
public class IdeBuildActionsPanelTest {
    private IdeGradleBuildPlan targets(boolean unsupportedFirst) throws Exception {
        JSONArray modules = new JSONArray();
        for (String path : Arrays.asList(":app", ":lib:nested")) {
            JSONArray tasks = new JSONArray();
            if (!unsupportedFirst || !path.equals(":app")) for (String name : Arrays.asList("clean", "assemble", "build"))
                tasks.put(new JSONObject().put("path", path + ":" + name));
            modules.put(new JSONObject().put("metadata", new JSONObject().put("projectPath", path))
                .put("type", "Java").put("tasks", tasks));
        }
        return new IdeGradleBuildPlan(new JSONObject().put("syncedAt", 1).put("modules", modules));
    }
    private void layout(View panel) {
        panel.measure(View.MeasureSpec.makeMeasureSpec(480, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        panel.layout(0, 0, 480, 800); Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    @Test public void eightActionsDispatchWithSelectedModuleAndWithoutExecutingOnCreation() throws Exception {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup().visible()) {
            Activity activity = controller.get(); activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            List<IdeGradleBuildPlan.Plan> calls = new ArrayList<>();
            IdeBuildActionsPanel panel = new IdeBuildActionsPanel(activity, targets(false), calls::add);
            activity.setContentView(panel); layout(panel); assertTrue(calls.isEmpty());
            int[] project = {R.id.ide_clean_project, R.id.ide_make_project, R.id.ide_build_project, R.id.ide_rebuild_project};
            int[] module = {R.id.ide_clean_module, R.id.ide_make_module, R.id.ide_build_module, R.id.ide_rebuild_module};
            for (int id : project) { assertTrue(panel.findViewById(id).isEnabled()); panel.findViewById(id).performClick(); }
            Spinner selector = panel.findViewById(R.id.ide_build_module_selector);
            selector.setSelection(1); layout(panel);
            for (int id : module) { assertTrue(panel.findViewById(id).isEnabled()); panel.findViewById(id).performClick(); }
            assertEquals(8, calls.size());
            for (int i = 0; i < 4; i++) {
                assertEquals(IdeGradleBuildPlan.Action.values()[i], calls.get(i).action); assertNull(calls.get(i).module);
                assertEquals(IdeGradleBuildPlan.Action.values()[i], calls.get(i + 4).action); assertEquals(":lib:nested", calls.get(i + 4).module);
            }
        }
    }
    @Test public void unsupportedModuleActionsAreDisabledUntilSelectingSupportedModule() throws Exception {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup().visible()) {
            Activity activity = controller.get(); activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            List<IdeGradleBuildPlan.Plan> calls = new ArrayList<>();
            IdeBuildActionsPanel panel = new IdeBuildActionsPanel(activity, targets(true), calls::add);
            activity.setContentView(panel); layout(panel);
            assertFalse(panel.findViewById(R.id.ide_build_module).isEnabled());
            assertTrue(panel.findViewById(R.id.ide_build_project).isEnabled());
            ((Spinner) panel.findViewById(R.id.ide_build_module_selector)).setSelection(1); layout(panel);
            panel.findViewById(R.id.ide_rebuild_module).performClick();
            assertEquals(1, calls.size()); assertEquals(":lib:nested", calls.get(0).module);
        }
    }
    @Test public void clearOutputRemainsAvailableForBuildAndRuntimeLogs() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup().visible()) {
            Activity activity = controller.get(); activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            LinearLayout body = new LinearLayout(activity); body.setOrientation(LinearLayout.VERTICAL);
            View workspace = new View(activity); body.addView(workspace, new LinearLayout.LayoutParams(-1, 0, 1));
            AtomicInteger clears = new AtomicInteger();
            IdeLogDock dock = new IdeLogDock(activity, workspace, () -> {}, clears::incrementAndGet);
            body.addView(dock, new LinearLayout.LayoutParams(-1, 0, 1)); activity.setContentView(body);
            dock.show(true, false, true, false); assertEquals(View.VISIBLE, dock.clear.getVisibility()); dock.clear.performClick();
            dock.show(true, true, true, false); assertEquals(View.VISIBLE, dock.clear.getVisibility()); dock.clear.performClick();
            assertEquals(2, clears.get());
            dock.show(true, false, false, true); assertEquals(View.GONE, dock.clear.getVisibility());
        }
    }
}
