package com.termux.floatingime;
import android.widget.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=30)
@LooperMode(LooperMode.Mode.PAUSED)
public class KeyboardSettingsActivityTest {
    @Test public void nestedLayoutSettingsDoNotDuplicateOrResetGlobalMode(){
        android.content.Context context=RuntimeEnvironment.getApplication();KeyboardMode.setBuiltIn(context,false);
        android.content.Intent intent=new android.content.Intent(context,KeyboardSettingsActivity.class).putExtra(KeyboardSettingsActivity.EXTRA_LAYOUT_ONLY,true);
        try(org.robolectric.android.controller.ActivityController<KeyboardSettingsActivity> lifecycle=Robolectric.buildActivity(KeyboardSettingsActivity.class,intent).setup().visible()){
            KeyboardSettingsActivity activity=lifecycle.get();android.view.View root=activity.getWindow().getDecorView();
            assertNotNull(FloatingKeyboardControllerTest.findText(root,activity.getString(R.string.fime_builtin_settings)));
            assertNull(FloatingKeyboardControllerTest.findText(root,activity.getString(R.string.fime_mode)));
            FloatingKeyboardControllerTest.findText(root,activity.getString(R.string.fime_reset_layout)).performClick();
            assertFalse(KeyboardMode.builtIn(activity));AppKeyboard.unregister(activity.getWindow());
        }
    }
    @Test public void settingsRadioIsGlobalAndResetCannotChangeMode(){
        try(org.robolectric.android.controller.ActivityController<KeyboardSettingsActivity> lifecycle=Robolectric.buildActivity(KeyboardSettingsActivity.class).setup().visible()){
            KeyboardSettingsActivity activity=lifecycle.get();android.view.View root=activity.getWindow().getDecorView();
            TextView system=FloatingKeyboardControllerTest.findText(root,activity.getString(R.string.fime_mode_system));assertTrue(system instanceof RadioButton);
            system.performClick();assertFalse(KeyboardMode.builtIn(activity));
            FloatingKeyboardControllerTest.findText(root,activity.getString(R.string.fime_reset_layout)).performClick();assertFalse(KeyboardMode.builtIn(activity));
            assertNull(FloatingKeyboardControllerTest.findText(root,activity.getString(R.string.fime_switch_input_method)));
            AppKeyboard.unregister(activity.getWindow());
        }
    }
}
