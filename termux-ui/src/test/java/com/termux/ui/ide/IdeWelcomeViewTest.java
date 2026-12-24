package com.termux.ui.ide;

import android.app.Activity;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.TextView;
import com.termux.ui.R;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowApplication;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 26)
public class IdeWelcomeViewTest {
    @Test @Config(qualifiers = "w320dp-h640dp-notnight")
    public void narrowLayoutKeepsLongNameAndProjectMenuIndependent() {
        checkProjectActions(320);
    }

    @Test @Config(qualifiers = "w1000dp-h700dp-night")
    public void wideNightLayoutKeepsLongNameAndProjectMenuIndependent() {
        checkProjectActions(1000);
    }

    private void checkProjectActions(int widthDp) {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class)) {
            Activity activity = controller.get();
            // Keep the view's real palette; a plain host avoids Robolectric 26's color-selector window drawable bug.
            activity.setTheme(android.R.style.Theme_Material_Light_NoActionBar);
            controller.setup().visible();
            List<File> opened = new ArrayList<>(), targets = new ArrayList<>();
            List<Integer> commands = new ArrayList<>();
            IdeWelcomeView welcome = new IdeWelcomeView(new androidx.appcompat.view.ContextThemeWrapper(activity,
                R.style.Theme_TermuxLocalGames_DayNight_NoActionBar), new IdeWelcomeView.Actions() {
                @Override public void onAction(int label) { fail("Unexpected welcome action"); }
                @Override public void onProject(File project) { opened.add(project); }
                @Override public void onProjectAction(File project, int label) { targets.add(project); commands.add(label); }
            });
            File project = new File("/projects/A very long project name that must leave room for its actions menu");
            welcome.setProjects(Collections.singletonList(project));
            activity.setContentView(welcome);
            int width = Math.round(widthDp * activity.getResources().getDisplayMetrics().density);
            welcome.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            welcome.layout(0, 0, width, welcome.getMeasuredHeight());

            TextView name = text(welcome, project.getName());
            View more = described(welcome, activity.getString(R.string.ide_project_actions, project.getName()));
            assertNotNull(name); assertNotNull(more);
            assertTrue(name.getWidth() > 0);
            assertTrue(more.getWidth() >= Math.round(48 * activity.getResources().getDisplayMetrics().density));
            assertTrue(name.getRight() <= more.getLeft());
            assertEquals(1, name.getMaxLines());
            assertSame(name.getParent(), more.getParent());
            View row = (View) name.getParent();
            assertTrue(row.getBackground() instanceof android.graphics.drawable.RippleDrawable);
            assertNull(name.getBackground());
            assertFalse(name.isClickable());
            assertEquals(0, ((ViewGroup.MarginLayoutParams) more.getLayoutParams()).getMarginStart());
            row.performClick(); assertEquals(Collections.singletonList(project), opened); opened.clear();

            for (int index = 0; index < 3; index++) {
                more.performClick();
                assertTrue(opened.isEmpty()); assertEquals(index, commands.size());
                PopupWindow popup = ShadowApplication.getInstance().getLatestPopupWindow();
                assertNotNull(popup); assertTrue(popup.isShowing());
                ListView menu = list(popup.getContentView()); assertNotNull(menu);
                assertEquals(3, menu.getAdapter().getCount());
                assertEquals(activity.getString(R.string.ide_export_project),
                    ((MenuItem) menu.getAdapter().getItem(0)).getTitle().toString());
                assertEquals(activity.getString(R.string.ide_remove_from_workspace),
                    ((MenuItem) menu.getAdapter().getItem(1)).getTitle().toString());
                assertEquals(activity.getString(R.string.ide_file_delete),
                    ((MenuItem) menu.getAdapter().getItem(2)).getTitle().toString());
                menu.performItemClick(menu.getChildAt(index), index, menu.getAdapter().getItemId(index));
                popup.dismiss();
            }
            assertTrue(opened.isEmpty());
            assertEquals(Arrays.asList(project, project, project), targets);
            assertEquals(Arrays.asList(R.string.ide_export_project, R.string.ide_remove_from_workspace, R.string.ide_delete_project), commands);
        }
    }

    private static TextView text(View root, String value) {
        if (root instanceof TextView && value.contentEquals(((TextView) root).getText())) return (TextView) root;
        if (root instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) root).getChildCount(); i++) {
            TextView found = text(((ViewGroup) root).getChildAt(i), value); if (found != null) return found;
        }
        return null;
    }
    private static View described(View root, String value) {
        if (android.text.TextUtils.equals(value, root.getContentDescription())) return root;
        if (root instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) root).getChildCount(); i++) {
            View found = described(((ViewGroup) root).getChildAt(i), value); if (found != null) return found;
        }
        return null;
    }
    private static ListView list(View root) {
        if (root instanceof ListView) return (ListView) root;
        if (root instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) root).getChildCount(); i++) {
            ListView found = list(((ViewGroup) root).getChildAt(i)); if (found != null) return found;
        }
        return null;
    }
}
