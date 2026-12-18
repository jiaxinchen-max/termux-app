package com.termux.ui.wine.activity;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.SharedPreferences;
import android.view.View;
import com.termux.ui.platform.X11SessionOverrides;
import com.termux.ui.platform.X11SessionOverrides.ControllerOptions;
import com.termux.x11.LorieView;
import com.termux.x11.LorieViewRuntimeApi;
import com.termux.x11.LorieViewRuntimeController;
import com.termux.x11.X11SessionView;
import com.termux.x11.X11SessionView.PointerMode;
import com.termux.x11.controller.inputcontrols.ControlsProfile;
import com.termux.x11.controller.inputcontrols.InputControlsManager;
import com.termux.x11.controller.widget.InputControlsView;
import com.termux.x11.controller.widget.TouchpadView;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, shadows = {GameControllerOptionsTest.NativeDisplay.class,
    GameControllerOptionsTest.NoWinHandler.class})
public class GameControllerOptionsTest {
    private Context context;
    private SharedPreferences preferences;
    private X11SessionOverrides store;

    @Implements(LorieView.class)
    public static class NativeDisplay extends org.robolectric.shadows.ShadowSurfaceView {
        static boolean connected;
        @Implementation protected static void __staticInitializer__() { }
        @Implementation protected void nativeInit() { }
        @Implementation protected static boolean connected() { return connected; }
        @Implementation protected void refreshViewport() { }
    }

    @Implements(LorieViewRuntimeController.class)
    public static class NoWinHandler {
        @Implementation protected void ensureWinHandlerRunning(LorieView view) { }
    }

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
        preferences = context.getSharedPreferences("desktop_session_overrides", Context.MODE_PRIVATE);
        preferences.edit().clear().commit();
        store = new X11SessionOverrides(context);
        NativeDisplay.connected = true;
    }

    public static class HostActivity extends Activity {
        @Override public void onCreate(android.os.Bundle state) {
            setTheme(android.R.style.Theme_Material_Light_NoActionBar);
            super.onCreate(state);
        }
    }

    /** Real session, runtime, profile and input views; only native rendering/WinHandler are replaced. */
    private class Session {
        final Activity activity = Robolectric.buildActivity(HostActivity.class).setup().get();
        final X11SessionView view = new X11SessionView(activity);
        final LorieViewRuntimeController runtime;
        final LorieView display = new LorieView(activity);
        final InputControlsView controls = new InputControlsView(activity);
        final TouchpadView touchpad = new TouchpadView(activity, display);

        Session() {
            LorieViewRuntimeApi.Host host = (LorieViewRuntimeApi.Host) Proxy.newProxyInstance(
                LorieViewRuntimeApi.Host.class.getClassLoader(), new Class<?>[]{LorieViewRuntimeApi.Host.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("getActivity")) return activity;
                    if (method.getReturnType() == boolean.class) return false;
                    return null;
                });
            runtime = new LorieViewRuntimeController(host, "controller-test", true);
            runtime.setManageHostWindow(false);
            display.setId(com.termux.x11.R.id.lorieView);
            activity.setContentView(display);
            ReflectionHelpers.setField(runtime, "xServer", display);
            ReflectionHelpers.setField(runtime, "inputControlsView", controls);
            ReflectionHelpers.setField(runtime, "touchpadView", touchpad);
            ReflectionHelpers.setField(view, "runtime", runtime);
            InputControlsManager manager = new InputControlsManager(activity);
            ArrayList<ControlsProfile> profiles = new ArrayList<>();
            profiles.add(new ControlsProfile(activity, 1));
            profiles.add(new ControlsProfile(activity, 2));
            ReflectionHelpers.setField(manager, "profiles", profiles);
            ReflectionHelpers.setField(manager, "profilesLoaded", true);
            ReflectionHelpers.setField(runtime, "inputControlsManager", manager);
            controls.setTouchpadView(touchpad);
            assertTrue(view.applyInputProfile("xinput:1"));
        }

        void interactive() {
            runtime.onResume();
            runtime.onWindowFocusChanged(true);
        }
        void connection(boolean connected) {
            NativeDisplay.connected = connected;
            ReflectionHelpers.callInstanceMethod(runtime, "updateInputControlsVisibilityForConnection",
                ReflectionHelpers.ClassParameter.from(boolean.class, connected));
        }
    }

    @Test public void choicesSurviveFreshReadersSessionsAndRemainIsolated() {
        for (PointerMode mode : PointerMode.values()) {
            Session first = new Session(); first.interactive();
            GameControllerOptions options = new GameControllerOptions(store, "game-a", first.view);
            assertTrue(options.restore());
            assertTrue(options.setPointerMode(mode));
            assertTrue(options.setShowControls(false));
            Session reopened = new Session(); reopened.interactive();
            assertTrue(new GameControllerOptions(new X11SessionOverrides(context), "game-a", reopened.view).restore());
            assertEquals(mode, reopened.view.getPointerMode());
            assertFalse(reopened.controls.isShowTouchscreenControls());
        }
        ControllerOptions other = store.getGameControllerOptions("game-b");
        assertEquals(PointerMode.TOUCH_SCREEN, other.pointerMode);
        assertTrue(other.showControls);
        assertFalse(preferences.contains("touchMode"));
    }

    @Test public void unknownOrWrongTypedValuesUseDefaultsWithoutChangingUnrelatedPreferences() {
        preferences.edit().putInt("game:a.controllerPointerMode", 7)
            .putString("game:a.controllerShowTouchscreenControls", "broken")
            .putString("game:a.touchMode", "3").putString("desktop.orientation", "keep").commit();
        assertEquals(PointerMode.TOUCH_SCREEN, store.getGameControllerOptions("a").pointerMode);
        assertTrue(store.getGameControllerOptions("a").showControls);
        preferences.edit().putString("game:a.controllerPointerMode", "future-mode").commit();
        assertEquals(PointerMode.TOUCH_SCREEN, store.getGameControllerOptions("a").pointerMode);
        assertTrue(store.setGameControllerOptions("a", new ControllerOptions(PointerMode.TOUCHPAD, false)));
        assertEquals("3", preferences.getString("game:a.touchMode", null));
        assertEquals("keep", preferences.getString("desktop.orientation", null));
        assertEquals("touchpad", preferences.getString("game:a.controllerPointerMode", null));
    }

    @Test public void offTemplateSwitchAndEditorReturnRestoreRealViewsWithoutSavingCleanupDefaults() {
        Session s = new Session(); s.interactive();
        GameControllerOptions options = new GameControllerOptions(store, "a", s.view);
        assertTrue(options.restore());
        assertTrue(options.setPointerMode(PointerMode.TOUCHPAD));
        assertTrue(options.setShowControls(false));
        assertTrue(s.view.applyInputProfile("xinput"));
        assertFalse(options.setPointerMode(PointerMode.TOUCH_SCREEN));
        assertTrue(s.view.applyInputProfile("dinput:2"));
        assertEquals(PointerMode.TOUCHPAD, s.view.getPointerMode());
        assertFalse(s.controls.isShowTouchscreenControls());
        ControlsProfile edited = new ControlsProfile(s.activity, 2);
        edited.setName("Edited controller");
        edited.save();
        s.runtime.openInputControlsEditor();
        assertTrue(s.view.onHostActivityResult(
            com.termux.x11.controller.InputControllerActivity.EDIT_INPUT_CONTROLS_REQUEST_CODE,
            Activity.RESULT_OK, null));
        assertEquals(2, s.view.getActiveInputProfileId());
        assertEquals(PointerMode.TOUCHPAD, s.view.getPointerMode());
        assertFalse(s.controls.isShowTouchscreenControls());
        assertEquals(PointerMode.TOUCHPAD, store.getGameControllerOptions("a").pointerMode);
    }

    @Test public void backgroundFocusDisconnectAndHiddenOverlayReleaseLockButKeepIntent() {
        Session s = new Session(); s.interactive();
        GameControllerOptions options = new GameControllerOptions(store, "a", s.view);
        assertTrue(options.restore());
        assertTrue(options.setPointerMode(PointerMode.LOCKED_CURSOR));
        assertTrue(s.display.cursorLocker.isEnabled());
        s.runtime.onPause();
        assertFalse(s.display.cursorLocker.isEnabled());
        assertEquals(PointerMode.TOUCHPAD, s.view.getPointerMode());
        assertEquals(PointerMode.LOCKED_CURSOR, store.getGameControllerOptions("a").pointerMode);
        assertEquals(PointerMode.LOCKED_CURSOR, s.view.getGameControllerPointerMode());
        s.interactive(); assertTrue(s.display.cursorLocker.isEnabled());
        s.runtime.onWindowFocusChanged(false); assertFalse(s.display.cursorLocker.isEnabled());
        s.runtime.onWindowFocusChanged(true); assertTrue(s.display.cursorLocker.isEnabled());
        s.connection(false); assertFalse(s.display.cursorLocker.isEnabled());
        s.connection(true); assertTrue(s.display.cursorLocker.isEnabled());
        s.view.setInputControlsVisible(false); assertFalse(s.display.cursorLocker.isEnabled());
        assertEquals(View.GONE, s.controls.getVisibility());
        s.view.setInputControlsVisible(true); assertTrue(s.display.cursorLocker.isEnabled());
        s.view.applyInputProfile("xinput"); assertFalse(s.display.cursorLocker.isEnabled());
        s.view.applyInputProfile("xinput:1"); assertTrue(s.display.cursorLocker.isEnabled());
    }

    @Test public void lockWaitsForForegroundAndFailedLiveApplyDoesNotChangeSavedChoice() {
        Session s = new Session();
        assertTrue(store.setGameControllerOptions("a", new ControllerOptions(PointerMode.LOCKED_CURSOR, false)));
        GameControllerOptions options = new GameControllerOptions(store, "a", s.view);
        assertTrue(options.restore());
        assertFalse(s.display.cursorLocker.isEnabled());
        s.runtime.onWindowFocusChanged(true);
        assertFalse(s.display.cursorLocker.isEnabled());
        s.interactive();
        assertTrue(s.display.cursorLocker.isEnabled());
        s.runtime.onPause();
        s.runtime.onWindowFocusChanged(true);
        assertFalse(s.display.cursorLocker.isEnabled());
        ReflectionHelpers.setField(s.runtime, "destroyed", true);
        assertFalse(options.setPointerMode(PointerMode.TOUCH_SCREEN));
        assertEquals(PointerMode.LOCKED_CURSOR, store.getGameControllerOptions("a").pointerMode);
    }

    private com.google.android.material.switchmaterial.SwitchMaterial option(android.widget.LinearLayout page,
                                                                               int label) {
        String expected = context.getString(label);
        for (int i = 0; i < page.getChildCount(); i++) {
            View child = page.getChildAt(i);
            if (!(child instanceof android.widget.LinearLayout)) continue;
            android.widget.LinearLayout row = (android.widget.LinearLayout) child;
            if (row.getChildCount() != 2 || !(row.getChildAt(0) instanceof android.widget.LinearLayout)
                || !(row.getChildAt(1) instanceof com.google.android.material.switchmaterial.SwitchMaterial)) continue;
            android.widget.LinearLayout copy = (android.widget.LinearLayout) row.getChildAt(0);
            if (copy.getChildCount() > 0 && copy.getChildAt(0) instanceof android.widget.TextView
                && expected.contentEquals(((android.widget.TextView) copy.getChildAt(0)).getText()))
                return (com.google.android.material.switchmaterial.SwitchMaterial) row.getChildAt(1);
        }
        throw new AssertionError("Missing option " + expected);
    }

    @Test public void actualPanelSwitchSavesAndFailedSaveShowsInlineNoticeWithoutLosingPreviousValue() {
        for (boolean fail : new boolean[]{false, true}) {
            Session s = new Session(); s.interactive();
            s.activity.setTheme(com.google.android.material.R.style.Theme_MaterialComponents_DayNight_NoActionBar);
            GameControllerOptions options = new GameControllerOptions(
                fail ? new X11SessionOverrides(failingWrites()) : store, "panel-" + fail, s.view);
            assertTrue(options.restore());
            android.widget.LinearLayout page = new android.widget.LinearLayout(s.activity);
            android.widget.TextView notice = new android.widget.TextView(s.activity);
            GameControllerPanel panel = new GameControllerPanel(s.activity, s.view,
                new android.widget.LinearLayout(s.activity), page, notice, "xinput:1", selection -> { },
                new GameControllerPanel.SettingsListener() {
                    @Override public void onMapperSelected(String mapper) { }
                    @Override public void onInputApiSelected(boolean xinput, boolean enabled) { }
                    @Override public boolean onPointerModeSelected(PointerMode mode) { return options.setPointerMode(mode); }
                    @Override public boolean onShowControlsSelected(boolean show) { return options.setShowControls(show); }
                }, () -> { });
            panel.render();
            option(page, com.termux.ui.R.string.local_game_pointer_touch_screen).performClick();
            assertEquals(fail ? PointerMode.TOUCH_SCREEN : PointerMode.TOUCHPAD, s.view.getPointerMode());
            assertEquals(fail, option(page, com.termux.ui.R.string.local_game_pointer_touch_screen).isChecked());
            if (fail) {
                assertEquals(View.VISIBLE, notice.getVisibility());
                assertEquals(context.getString(com.termux.ui.R.string.local_game_pointer_apply_failed), notice.getText().toString());
            } else {
                assertEquals(PointerMode.TOUCHPAD, new X11SessionOverrides(context)
                    .getGameControllerOptions("panel-false").pointerMode);
                option(page, com.termux.ui.R.string.local_game_pointer_show_controls).performClick();
                assertFalse(s.controls.isShowTouchscreenControls());
                assertFalse(store.getGameControllerOptions("panel-false").showControls);
            }
        }
    }

    private Context failingWrites() {
        // Model Android's important failure mode: commit returns false AFTER mutating memory.
        SharedPreferences failing = (SharedPreferences) Proxy.newProxyInstance(
            SharedPreferences.class.getClassLoader(), new Class<?>[]{SharedPreferences.class}, (p, method, args) -> {
                Object result = method.invoke(preferences, args);
                if (!method.getName().equals("edit")) return result;
                SharedPreferences.Editor editor = (SharedPreferences.Editor) result;
                return Proxy.newProxyInstance(SharedPreferences.Editor.class.getClassLoader(),
                    new Class<?>[]{SharedPreferences.Editor.class}, (ep, em, ea) -> {
                        Object edited = em.invoke(editor, ea);
                        if (em.getName().equals("commit")) return false;
                        return edited == editor ? ep : edited;
                    });
            });
        return new ContextWrapper(context) {
            @Override public Context getApplicationContext() { return this; }
            @Override public SharedPreferences getSharedPreferences(String name, int mode) { return failing; }
        };
    }

    @Test public void failedDurableWriteRollsBackBothRealViewsAndPreferenceCache() {
        assertTrue(store.setGameControllerOptions("a", new ControllerOptions(PointerMode.TOUCHPAD, false)));
        Session s = new Session(); s.interactive();
        GameControllerOptions options = new GameControllerOptions(new X11SessionOverrides(failingWrites()), "a", s.view);
        assertTrue(options.restore());
        assertFalse(options.setPointerMode(PointerMode.LOCKED_CURSOR));
        assertEquals(PointerMode.TOUCHPAD, s.view.getPointerMode());
        assertFalse(s.display.cursorLocker.isEnabled());
        assertFalse(s.controls.isShowTouchscreenControls());
        assertEquals("touchpad", preferences.getString("game:a.controllerPointerMode", null));
        assertEquals(PointerMode.TOUCHPAD, new X11SessionOverrides(context).getGameControllerOptions("a").pointerMode);
        assertFalse(options.setShowControls(true));
        assertFalse(s.controls.isShowTouchscreenControls());
        assertFalse(preferences.getBoolean("game:a.controllerShowTouchscreenControls", true));
    }

    @Test public void unboundSessionRejectsChangeWithoutWriting() {
        X11SessionView unbound = new X11SessionView(context);
        GameControllerOptions options = new GameControllerOptions(store, "a", unbound);
        assertFalse(options.restore());
        assertFalse(options.setPointerMode(PointerMode.LOCKED_CURSOR));
        assertFalse(preferences.contains("game:a.controllerPointerMode"));
    }
}
