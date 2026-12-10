package com.termux.ui.ide;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.*;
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

@RunWith(RobolectricTestRunner.class) @Config(sdk = 26)
public class IdeCompletionDelaySettingsTest {
    private ActivityController<Activity> host;
    private Activity activity;
    private AlertDialog dialog;
    private int applied;
    @Before public void setup() {
        host = Robolectric.buildActivity(Activity.class).setup().visible(); activity = host.get();
        activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        prefs().edit().clear().commit();
    }
    @After public void close() {
        if (dialog != null) dialog.dismiss(); host.close(); prefs().edit().clear().commit();
    }
    private SharedPreferences prefs() { return activity.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0); }
    private void show() { dialog = IdeEditorSettingsDialog.show(activity, () -> applied++); }
    private SeekBar slider() { return dialog.findViewById(R.id.ide_completion_delay); }
    private CheckBox toggle(int id) { return (CheckBox) text(dialog.getWindow().getDecorView(), activity.getString(id)); }
    private void button(int which) { dialog.getButton(which).performClick(); Shadows.shadowOf(Looper.getMainLooper()).idle(); }
    private static TextView text(View view, String text) {
        if (view instanceof TextView && text.contentEquals(((TextView) view).getText())) return (TextView) view;
        if (view instanceof ViewGroup) for (int i=0; i<((ViewGroup)view).getChildCount(); i++) {
            TextView result = text(((ViewGroup)view).getChildAt(i), text); if (result != null) return result;
        }
        return null;
    }
    @Test public void oldAndMalformedPreferencesKeepLanguageSwitchesAndUseDefaultDelay() {
        prefs().edit().putBoolean("automaticJavaCompletion", false).putBoolean("automaticXmlCompletion", true).commit();
        assertEquals(300, IdeEditorSettings.load(activity).completionDelayMillis);
        for (int invalid : new int[]{-100, 0, 199, 201, 2050, 5001, Integer.MAX_VALUE}) {
            prefs().edit().putInt("completionDelayMillis", invalid).commit(); assertDefaults();
        }
        prefs().edit().putString("completionDelayMillis", "200").commit(); assertDefaults();
        prefs().edit().putLong("completionDelayMillis", 200).commit(); assertDefaults();
        prefs().edit().putBoolean("completionDelayMillis", true).commit(); assertDefaults();
    }
    private void assertDefaults() {
        IdeEditorSettings settings = IdeEditorSettings.load(activity);
        assertEquals(300, settings.completionDelayMillis);
        assertFalse(settings.automaticJavaCompletion); assertTrue(settings.automaticXmlCompletion);
    }
    @Test public void validValuesPersistAndSavingInvalidDelayNormalizesIt() {
        for (int value : new int[]{200, 300, 2000, 4900, 5000}) {
            IdeEditorSettings settings = IdeEditorSettings.load(activity); settings.completionDelayMillis=value; settings.save(activity);
            assertEquals(value, IdeEditorSettings.load(activity).completionDelayMillis);
        }
        IdeEditorSettings settings = IdeEditorSettings.load(activity); settings.completionDelayMillis=299; settings.save(activity);
        assertEquals(300, IdeEditorSettings.load(activity).completionDelayMillis);
    }
    @Test public void sliderTracksMillisecondsButCancelDoesNotSaveOrApply() {
        show(); assertEquals(1, slider().getProgress()); assertEquals(48, slider().getMax());
        slider().setProgress(0); assertEquals(activity.getString(R.string.ide_completion_delay, 200), slider().getContentDescription());
        assertNotNull(text(dialog.getWindow().getDecorView(), activity.getString(R.string.ide_completion_delay, 200)));
        slider().setProgress(48); toggle(R.string.ide_java_completion_enable).performClick();
        button(AlertDialog.BUTTON_NEGATIVE);
        assertEquals(300, IdeEditorSettings.load(activity).completionDelayMillis);
        assertTrue(IdeEditorSettings.load(activity).automaticJavaCompletion); assertEquals(0, applied);
    }
    @Test public void independentSwitchesDisableSliderWithoutLosingValueAndConfirmPersists() {
        show(); slider().setProgress(1);
        CheckBox java = toggle(R.string.ide_java_completion_enable), xml = toggle(R.string.ide_xml_completion_enable);
        java.performClick(); assertTrue(slider().isEnabled());
        xml.performClick(); assertTrue(slider().isEnabled());
        toggle(R.string.ide_native_completion_enable).performClick();
        assertFalse(slider().isEnabled()); assertEquals(1, slider().getProgress());
        xml.performClick(); assertTrue(slider().isEnabled()); assertEquals(1, slider().getProgress());
        button(AlertDialog.BUTTON_POSITIVE); assertEquals(1, applied);
        IdeEditorSettings settings = IdeEditorSettings.load(activity);
        assertEquals(300, settings.completionDelayMillis); assertFalse(settings.automaticJavaCompletion); assertTrue(settings.automaticXmlCompletion);
        show(); assertEquals(1, slider().getProgress()); assertTrue(slider().isEnabled());
        toggle(R.string.ide_xml_completion_enable).performClick(); button(AlertDialog.BUTTON_POSITIVE);
        show(); assertFalse(slider().isEnabled()); assertEquals(1, slider().getProgress());
        toggle(R.string.ide_java_completion_enable).performClick(); assertTrue(slider().isEnabled());
    }
    @Test public void resetRestoresDefaultDelayAndBothSwitchesAndAppliesOnce() {
        IdeEditorSettings settings = new IdeEditorSettings(); settings.completionDelayMillis=5000;
        settings.automaticJavaCompletion=false; settings.automaticXmlCompletion=false; settings.automaticNativeCompletion=false; settings.save(activity);
        show(); slider().setProgress(1); button(AlertDialog.BUTTON_NEUTRAL);
        settings=IdeEditorSettings.load(activity); assertEquals(300, settings.completionDelayMillis);
        assertTrue(settings.automaticJavaCompletion); assertTrue(settings.automaticXmlCompletion); assertTrue(settings.automaticNativeCompletion); assertEquals(1, applied);
    }
    @Test @Config(sdk = 25) public void keyboardAndAccessibleTooltipWorkWithoutChangingSwitchesOrSaving() {
        show(); slider().requestFocus();
        slider().dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT));
        slider().dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT));
        assertEquals(2, slider().getProgress());
        TextView label=text(dialog.getWindow().getDecorView(), activity.getString(R.string.ide_completion_delay, 400));
        assertNotNull(label); assertEquals(slider().getId(), label.getLabelFor());
        assertNull(text(dialog.getWindow().getDecorView(), activity.getString(R.string.ide_completion_delay_help)));
        assertTrue(ViewCompat.performAccessibilityAction(label,
            AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_SHOW_TOOLTIP.getId(), null));
        assertTrue(toggle(R.string.ide_java_completion_enable).isChecked()); assertEquals(0, applied);
        assertEquals(300, IdeEditorSettings.load(activity).completionDelayMillis);
    }
}
