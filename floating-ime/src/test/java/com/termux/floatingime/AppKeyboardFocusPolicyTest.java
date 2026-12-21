package com.termux.floatingime;

import static org.junit.Assert.*;

import android.app.Activity;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.FrameLayout;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

/** Isolated from decoder content tests: this checks the synchronous first-focus boundary. */
@RunWith(org.robolectric.RobolectricTestRunner.class)
@Config(sdk = {30, 34})
@LooperMode(LooperMode.Mode.PAUSED)
public class AppKeyboardFocusPolicyTest {
    @Test public void customTargetIsSuppressedBeforeItReceivesFocus() {
        ActivityController<Activity> lifecycle = Robolectric.buildActivity(Activity.class).setup().visible();
        Activity activity = lifecycle.get();
        FrameLayout root = new FrameLayout(activity);
        View previous = new View(activity), custom = new View(activity);
        previous.setFocusableInTouchMode(true);
        custom.setFocusableInTouchMode(true);
        root.addView(previous, new FrameLayout.LayoutParams(400, 200));
        root.addView(custom, new FrameLayout.LayoutParams(400, 200));
        activity.setContentView(root);
        previous.requestFocus();
        boolean[] systemAllowed = {true}, focused = {false};
        AppKeyboard.bind(custom, new AppKeyboard.Provider() {
            public InputConnection connect(EditorInfo info) { return new BaseInputConnection(custom, true); }
            public void systemInput(boolean enabled) { systemAllowed[0] = enabled; }
        });
        custom.setOnFocusChangeListener((view, hasFocus) -> {
            if (hasFocus) {
                focused[0] = true;
                assertFalse("Suppress system input before requesting focus", systemAllowed[0]);
            }
        });
        try {
            assertTrue(AppKeyboard.show(custom));
            assertTrue(focused[0]);
            assertTrue(AppKeyboard.showing(activity));
        } finally {
            AppKeyboard.unregister(activity.getWindow());
            lifecycle.pause().stop().destroy();
        }
    }
}
