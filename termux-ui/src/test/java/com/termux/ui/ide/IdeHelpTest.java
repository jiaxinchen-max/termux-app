package com.termux.ui.ide;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import com.termux.ui.R;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk = 30)
public class IdeHelpTest {
    private ActivityController<Activity> host;
    private Activity activity;
    @Before public void open() {
        host = Robolectric.buildActivity(Activity.class).setup().visible();
        activity = host.get();
        activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
    }
    @After public void close() { host.close(); }

    @Test public void nativeHelpPreservesClickAndAccessibleName() { checkButton(); }
    @Test @Config(sdk = 25) public void compatibilityHelpPreservesClick() { checkButton(); }
    private void checkButton() {
        CheckBox option = new CheckBox(activity); option.setText("Option");
        option.setContentDescription("Option"); activity.setContentView(option);
        IdeHelp.bind(option, R.string.ide_gradle_scan_help);
        assertTrue(option.performLongClick()); assertFalse(option.isChecked());
        assertTrue(ViewCompat.performAccessibilityAction(option,
            AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SHOW_TOOLTIP.getId(), new Bundle()));
        assertFalse(option.isChecked()); assertEquals("Option", option.getContentDescription());
        option.performClick(); assertTrue(option.isChecked());
    }

    @Test public void passiveLabelHelpKeepsInputFocusAndLayout() {
        LinearLayout form = new LinearLayout(activity); form.setOrientation(LinearLayout.VERTICAL);
        TextView label = new TextView(activity); label.setText("Project type");
        EditText input = new EditText(activity); input.setText("Draft");
        form.addView(label); form.addView(input); activity.setContentView(form);
        input.requestFocus(); input.setSelection(2);
        IdeHelp.label(label, R.string.ide_linux_java_dependencies);
        label.performClick();
        assertTrue(input.hasFocus()); assertEquals(2, input.getSelectionStart());
        assertEquals(2, form.getChildCount()); assertNull(input.getTooltipText());
        assertEquals(activity.getText(R.string.ide_linux_java_dependencies), label.getTooltipText());
        // The same label can be reached and activated from a hardware keyboard.
        assertTrue(label.requestFocus());
        assertTrue(label.dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_DPAD_CENTER)));
        assertTrue(label.dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_DPAD_CENTER)));
        idle(); assertEquals(2, form.getChildCount()); assertEquals("Draft", input.getText().toString());
        // Native tooltip ownership must end when its anchor leaves the window.
        form.removeView(label); assertFalse(label.isAttachedToWindow());
        assertEquals("Draft", input.getText().toString());
    }

    @Test public void dialogTitleHelpDoesNotCreateAMessageOrAffectTheDecision() {
        int[] accepted = {0};
        AlertDialog dialog = new com.termux.ui.activity.FrostedDialogBuilder(activity,
            R.style.ThemeOverlay_TermuxLocalGames_Dialog).setTitle(R.string.ide_git_clone)
            .setPositiveButton(android.R.string.ok, (d, w) -> accepted[0]++).show();
        IdeHelp.title(dialog, R.string.ide_git_help);
        View title = dialog.findViewById(androidx.appcompat.R.id.alertTitle);
        assertNotNull(title); title.performClick(); assertTrue(dialog.isShowing());
        assertEquals(0, accepted[0]);
        View message = dialog.findViewById(android.R.id.message);
        assertTrue(message == null || message.getVisibility() == View.GONE);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); idle(); assertEquals(1, accepted[0]);
    }

    @Test public void settingHelpCannotToggleOrSaveAndNoSummaryRowsRemain() {
        new IdeEditorSettings().save(activity); int[] applied = {0};
        AlertDialog dialog = IdeEditorSettingsDialog.show(activity, () -> applied[0]++);
        View root = dialog.getWindow().getDecorView();
        CheckBox option = (CheckBox) text(root, activity.getString(R.string.ide_editor_treesitter));
        assertNotNull(option); boolean old = option.isChecked();
        assertNull(text(root, activity.getString(R.string.ide_editor_treesitter_summary)));
        option.performLongClick(); assertEquals(old, option.isChecked()); assertEquals(0, applied[0]);
        option.performClick(); dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick(); idle();
        assertEquals(old, IdeEditorSettings.load(activity).treeSitter);
        dialog = IdeEditorSettingsDialog.show(activity, () -> applied[0]++);
        option = (CheckBox) text(dialog.getWindow().getDecorView(), activity.getString(R.string.ide_editor_treesitter));
        option.performClick(); dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); idle();
        assertEquals(!old, IdeEditorSettings.load(activity).treeSitter); assertEquals(1, applied[0]);
    }

    @Test public void logHelpKeepsOutputVisibleAndInjectionUnchanged() {
        activity.getSharedPreferences(IdeLogInjection.PREFERENCES, 0).edit().clear().commit();
        IdeRunLogPanel panel = new IdeRunLogPanel(activity, new IdeRunLogPanel.State(),
            () -> fail("Help must not launch"), snapshot -> fail("Help must not export"), () -> fail("Help must not hide"));
        activity.setContentView(panel.view());
        try {
            CheckBox inject = panel.view().findViewById(R.id.ide_run_logs_inject);
            boolean previous = inject.isChecked(); inject.performLongClick();
            assertEquals(previous, inject.isChecked()); assertEquals(previous, IdeLogInjection.enabled(activity));
            TextView output = panel.view().findViewById(R.id.ide_run_logs_text);
            output.setText("program output");
            assertEquals(View.VISIBLE, output.getVisibility());
            assertEquals(View.VISIBLE, ((View) output.getParent()).getVisibility());
            assertNull(text(panel.view(), activity.getString(R.string.local_games_help)));
            inject.performClick(); assertEquals(!previous, IdeLogInjection.enabled(activity));
            assertEquals("program output", output.getText().toString());
        } finally { panel.close(); }
    }

    private static void idle() { Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); }

    private static View text(View root, String text) {
        if (root instanceof TextView && text.contentEquals(((TextView) root).getText())) return root;
        if (root instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) root).getChildCount(); i++) {
            View found = text(((ViewGroup) root).getChildAt(i), text); if (found != null) return found;
        }
        return null;
    }
}
