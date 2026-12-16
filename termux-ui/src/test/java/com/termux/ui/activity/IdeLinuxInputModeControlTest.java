package com.termux.ui.activity;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import androidx.appcompat.view.ContextThemeWrapper;
import com.termux.ui.R;
import com.termux.x11.X11SessionView;
import com.termux.x11.X11TouchInputMode;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadow.api.Shadow;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, shadows=IdeLinuxInputModeControlTest.Display.class)
public class IdeLinuxInputModeControlTest {
    /** Replace native display creation/release only; keep the real view's mode override logic. */
    @Implements(X11SessionView.class)
    public static class Display extends org.robolectric.shadows.ShadowViewGroup {
        @RealObject X11SessionView view;
        int releases;
        boolean fail;
        @Implementation protected void __constructor__(Context context) {}
        @Implementation protected void releaseEmbeddedInput() { releases++; }
        @Implementation protected void setTouchInputModeOverride(X11TouchInputMode mode) {
            if (fail) throw new IllegalStateException("Fixture rejected mode");
            Shadow.directlyOn(view, X11SessionView.class, "setTouchInputModeOverride",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(X11TouchInputMode.class, mode));
        }
    }

    private Context context;
    private SharedPreferences global, local;
    @Before public void setup() {
        context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(),
            R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        global = context.getSharedPreferences(X11SessionView.PREFERENCE_NAMESPACE, 0);
        local = context.getSharedPreferences("ide_linux_gui", 0);
        global.edit().clear().putString("touchMode", "2").commit();
        local.edit().clear().commit();
    }

    @Test public void cyclesRealViewOverrideWithoutChangingSharedPreferences() {
        X11SessionView display = new X11SessionView(context);
        IdeLinuxInputModeControl control = new IdeLinuxInputModeControl(context, display, new Bundle());
        assertFalse(control.button.isEnabled());
        assertEquals(X11TouchInputMode.MOUSE, display.getEffectiveTouchInputMode());
        assertFalse(local.contains("inputMode"));
        control.setAvailable(true);
        for (X11TouchInputMode expected : new X11TouchInputMode[]{
                X11TouchInputMode.TOUCH, X11TouchInputMode.TOUCHPAD, X11TouchInputMode.MOUSE}) {
            control.button.performClick();
            assertEquals(expected, display.getEffectiveTouchInputMode());
            assertEquals(expected.value, local.getString("inputMode", null));
            assertEquals("2", global.getString("touchMode", null));
            assertTrue(control.button.getContentDescription().toString().contains("tap to switch to"));
        }
        assertEquals(4, ((Display) Shadow.extract(display)).releases);
        assertEquals(0, control.button.getText().length());
    }

    @Test public void restoredRunWinsAndLaterRunUsesIdeChoice() {
        X11SessionView display = new X11SessionView(context);
        IdeLinuxInputModeControl first = new IdeLinuxInputModeControl(context, display, new Bundle());
        first.setAvailable(true); first.button.performClick();
        Bundle saved = new Bundle(); first.save(saved);
        local.edit().putString("inputMode", "1").commit();
        X11SessionView restored = new X11SessionView(context);
        new IdeLinuxInputModeControl(context, restored, saved);
        assertEquals(X11TouchInputMode.TOUCH, restored.getEffectiveTouchInputMode());
        X11SessionView later = new X11SessionView(context);
        new IdeLinuxInputModeControl(context, later, new Bundle());
        assertEquals(X11TouchInputMode.TOUCHPAD, later.getEffectiveTouchInputMode());
        assertEquals("2", global.getString("touchMode", null));
    }

    @Test public void corruptStateAndPreferenceFallBackWithoutRepairingGlobalFile() {
        Bundle saved = new Bundle(); saved.putInt("guiInputMode", 99);
        local.edit().putBoolean("inputMode", true).commit();
        global.edit().putString("touchMode", "not-a-mode").commit();
        X11SessionView display = new X11SessionView(context);
        new IdeLinuxInputModeControl(context, display, saved);
        assertEquals(X11TouchInputMode.TOUCHPAD, display.getEffectiveTouchInputMode());
        assertEquals("not-a-mode", global.getString("touchMode", null));
        global.edit().putInt("touchMode", 123).commit();
        display.setTouchInputModeOverride(null);
        assertEquals(X11TouchInputMode.TOUCHPAD, display.getEffectiveTouchInputMode());
    }

    @Test public void failedSwitchKeepsIconDescriptionAndStoredSelection() {
        X11SessionView display = new X11SessionView(context);
        IdeLinuxInputModeControl control = new IdeLinuxInputModeControl(context, display, new Bundle());
        control.setAvailable(true);
        String before = control.button.getContentDescription().toString();
        ((Display) Shadow.extract(display)).fail = true;
        control.button.performClick();
        assertEquals(X11TouchInputMode.MOUSE, display.getEffectiveTouchInputMode());
        assertEquals(before, control.button.getContentDescription().toString());
        assertFalse(local.contains("inputMode"));
    }

    @Test public void clearInstanceOverrideResumesFollowingSharedChoice() {
        X11SessionView display = new X11SessionView(context);
        display.setTouchInputModeOverride(X11TouchInputMode.TOUCH);
        global.edit().putString("touchMode", "1").commit();
        assertEquals(X11TouchInputMode.TOUCH, display.getEffectiveTouchInputMode());
        display.setTouchInputModeOverride(null);
        assertEquals(X11TouchInputMode.TOUCHPAD, display.getEffectiveTouchInputMode());
        X11SessionView other = new X11SessionView(context);
        assertEquals(X11TouchInputMode.TOUCHPAD, other.getEffectiveTouchInputMode());
    }
}
