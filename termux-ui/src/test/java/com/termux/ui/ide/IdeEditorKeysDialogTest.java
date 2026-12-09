package com.termux.ui.ide;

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
public class IdeEditorKeysDialogTest {
    @Test public void nestedLayoutConfirmationIsStillStagedUntilEditorPreferencesAreConfirmed() throws Exception {
        try(ActivityController<Activity> host=Robolectric.buildActivity(Activity.class).setup().visible()) {
            Activity activity=host.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            activity.getSharedPreferences(IdeEditorSettings.PREFERENCES,0).edit().clear().commit();
            int[] applied={0};String custom="[['TAB'],['LEFT','RIGHT']]";
            String original = IdeEditorKeys.codingLayout(activity);
            for(boolean confirm:new boolean[]{false,true}) {
                AlertDialog preferences=IdeEditorSettingsDialog.show(activity,()->applied[0]++);
                preferences.findViewById(R.id.ide_keys_layout).performClick();Shadows.shadowOf(Looper.getMainLooper()).idle();
                AlertDialog layout=(AlertDialog)org.robolectric.shadows.ShadowDialog.getLatestDialog();
                ((EditText)layout.findViewById(R.id.ide_keys_layout)).setText(custom);
                layout.getButton(AlertDialog.BUTTON_POSITIVE).performClick();Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(original,IdeEditorSettings.load(activity).keySchemes().layout(activity));
                preferences.getButton(confirm?AlertDialog.BUTTON_POSITIVE:AlertDialog.BUTTON_NEGATIVE).performClick();
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(confirm?custom:original,IdeEditorSettings.load(activity).keySchemes().layout(activity));
            }
            assertEquals(1,applied[0]);
        }
    }

    @Test public void directKeyboardDialogSavesTheLayoutOnConfirmation() throws Exception {
        try (ActivityController<Activity> host = Robolectric.buildActivity(Activity.class).setup().visible()) {
            Activity activity = host.get();
            activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            android.content.SharedPreferences preferences = activity.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0);
            int[] applied = {0};
            AlertDialog dialog = IdeEditorKeysDialog.show(activity, () -> applied[0]++);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            EditText input = dialog.findViewById(R.id.ide_keys_layout);
            assertEquals(3, IdeEditorKeys.pages(input.getText().toString()).size());
            String custom = "[[['TAB','a','2']],[['BKSP','/']]]";
            input.setText(custom);
            preferences.edit().putInt("fontSize", 19).apply();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();

            IdeEditorSettings saved = IdeEditorSettings.load(activity);
            assertEquals(custom, saved.keySchemes().layout(activity));
            assertEquals(19, saved.fontSize);
            assertEquals(1, applied[0]);
        }
    }
    @Test public void previewIsInertAndInvalidOrCancelledDraftCannotReplaceSavedSettings() throws Exception {
        try(ActivityController<Activity> host=Robolectric.buildActivity(Activity.class).setup().visible()) {
            Activity activity=host.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            IdeEditorKeySchemes[] confirmed={null};
            AlertDialog dialog=IdeEditorKeysDialog.show(activity,new IdeEditorKeySchemes(IdeEditorKeys.DEFAULT,null),value->confirmed[0]=value);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            EditText input=dialog.findViewById(R.id.ide_keys_layout);
            input.setText("[['LEFT'],[{macro:'CTRL z',display:'Undo'}]]");
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
            IdeEditorKeyboardView preview=dialog.findViewById(R.id.ide_keys_preview);
            int height=preview.getLayoutParams().height;
            preview.measure(android.view.View.MeasureSpec.makeMeasureSpec(360,android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(height,android.view.View.MeasureSpec.EXACTLY));
            preview.layout(0,0,360,height);
            ExtraKeysView keys=preview.keys();assertEquals(2,keys.getRowCount());
            assertNull(keys.getExtraKeysViewClient());keys.getChildAt(0).performClick();assertNull(confirmed[0]);
            input.setText("[['DRAWER']]");dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            assertTrue(dialog.isShowing());assertNotNull(input.getError());assertNull(confirmed[0]);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();Shadows.shadowOf(Looper.getMainLooper()).idle();assertNull(confirmed[0]);
            dialog=IdeEditorKeysDialog.show(activity,new IdeEditorKeySchemes("[]",null),value->confirmed[0]=value);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();assertEquals("[]",confirmed[0].layout(activity));
        }
    }
}
