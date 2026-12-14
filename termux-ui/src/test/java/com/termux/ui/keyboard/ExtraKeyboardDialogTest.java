package com.termux.ui.keyboard;
import com.termux.ui.ide.IdeEditorSettings;
import com.termux.ui.ide.IdeEditorKeys;

import com.termux.ui.keyboard.*;
import android.app.Activity;
import android.os.Looper;
import android.widget.EditText;
import androidx.appcompat.app.AlertDialog;
import com.termux.shared.termux.extrakeys.ExtraKeysView;
import com.termux.ui.R;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30)
public class ExtraKeyboardDialogTest {
    @Test public void directKeyboardDialogSavesTheLayoutOnConfirmation() throws Exception {
        try (ActivityController<Activity> host = Robolectric.buildActivity(Activity.class).setup().visible()) {
            Activity activity = host.get();
            activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            android.content.SharedPreferences preferences = activity.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0);
            int[] applied = {0};
            AlertDialog dialog = ExtraKeyboardDialog.show(activity, () -> applied[0]++);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            EditText input = dialog.findViewById(R.id.ide_keys_layout);
            assertEquals(3, IdeEditorKeys.pages(input.getText().toString()).size());
            String custom = "[[['TAB','a','2']],[['BKSP','/']]]";
            input.setText(custom);
            ((android.widget.CompoundButton)dialog.findViewById(R.id.ide_editor_extra_keys)).setChecked(false);
            preferences.edit().putInt("fontSize", 19).apply();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            IdeEditorSettings saved = IdeEditorSettings.load(activity);
            assertEquals(custom, ExtraKeyboardPreferences.load(activity).keySchemes().layout(activity));
            assertFalse(ExtraKeyboardPreferences.load(activity).visible);
            assertEquals(19, saved.fontSize);
            assertEquals(1, applied[0]);
        }
    }
    @Test public void cancelledVisibilityChangeDoesNotReplaceSavedSetting() throws Exception {
        try(ActivityController<Activity> host=Robolectric.buildActivity(Activity.class).setup().visible()){
            Activity activity=host.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            AlertDialog dialog=ExtraKeyboardDialog.show(activity,()->fail("Cancelled settings applied"));
            ((android.widget.CompoundButton)dialog.findViewById(R.id.ide_editor_extra_keys)).setChecked(false);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();assertTrue(ExtraKeyboardPreferences.load(activity).visible);assertFalse(ExtraKeyboardPreferences.preferences(activity).contains("applied"));
        }
    }
    @Test public void previewIsInertAndInvalidOrCancelledDraftCannotReplaceSavedSettings() throws Exception {
        try(ActivityController<Activity> host=Robolectric.buildActivity(Activity.class).setup().visible()) {
            Activity activity=host.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            ExtraKeyboardSchemes[] confirmed={null};
            AlertDialog dialog=ExtraKeyboardDialog.show(activity,new ExtraKeyboardSchemes(IdeEditorKeys.DEFAULT,null),value->confirmed[0]=value);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            EditText input=dialog.findViewById(R.id.ide_keys_layout);
            input.setText("[['LEFT'],[{macro:'CTRL z',display:'Undo'}]]");
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
            ExtraKeyboardView preview=dialog.findViewById(R.id.ide_keys_preview);
            int height=preview.getLayoutParams().height;
            preview.measure(android.view.View.MeasureSpec.makeMeasureSpec(360,android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(height,android.view.View.MeasureSpec.EXACTLY));
            preview.layout(0,0,360,height);
            ExtraKeysView keys=preview.keys();assertEquals(2,keys.getRowCount());
            assertNull(keys.getExtraKeysViewClient());keys.getChildAt(0).performClick();assertNull(confirmed[0]);
            input.setText("[[]]");dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            assertTrue(dialog.isShowing());assertNotNull(input.getError());assertNull(confirmed[0]);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();Shadows.shadowOf(Looper.getMainLooper()).idle();assertNull(confirmed[0]);
            dialog=ExtraKeyboardDialog.show(activity,new ExtraKeyboardSchemes("[]",null),value->confirmed[0]=value);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();assertEquals("[]",confirmed[0].layout(activity));
        }
    }
    @Test public void terminalPresetSelectionOnlyPersistsOnConfirmation() throws Exception {
        try (ActivityController<Activity> host = Robolectric.buildActivity(Activity.class).setup().visible()) {
            Activity activity = host.get();
            activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            String original = ExtraKeyboardPreferences.load(activity).keySchemes().activeId();
            int[] applied = {0};
            for (boolean confirm : new boolean[]{false, true}) {
                AlertDialog dialog = ExtraKeyboardDialog.show(activity, () -> applied[0]++);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                dialog.findViewById(R.id.ide_keys_scheme).performClick();
                android.widget.PopupMenu menu = org.robolectric.shadows.ShadowPopupMenu.getLatestPopupMenu();
                android.view.MenuItem terminal = menu.getMenu().getItem(2);
                assertEquals(activity.getString(R.string.extra_keyboard_terminal), terminal.getTitle());
                org.robolectric.util.ReflectionHelpers.callInstanceMethod(terminal, "invoke");
                menu.dismiss();
                EditText input = dialog.findViewById(R.id.ide_keys_layout);
                assertEquals(com.termux.shared.termux.settings.properties.TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS,
                    input.getText().toString());
                assertEquals(2, ExtraKeyboardLayouts.pages(input.getText().toString()).get(0).keys.getMatrix().length);
                assertEquals(original, ExtraKeyboardPreferences.load(activity).keySchemes().activeId());
                dialog.getButton(confirm ? AlertDialog.BUTTON_POSITIVE : AlertDialog.BUTTON_NEGATIVE).performClick();
                assertEquals(confirm ? ExtraKeyboardSchemes.TERMINAL : original,
                    ExtraKeyboardPreferences.load(activity).keySchemes().activeId());
            }
            assertEquals(1, applied[0]);
        }
    }
}
