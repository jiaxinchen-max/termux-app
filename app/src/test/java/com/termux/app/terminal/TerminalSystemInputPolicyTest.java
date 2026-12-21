package com.termux.app.terminal;

import static org.junit.Assert.*;

import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Looper;
import android.view.View;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.FrameLayout;

import com.termux.app.TermuxActivity;
import com.termux.floatingime.AppKeyboard;
import com.termux.floatingime.KeyboardMode;
import com.termux.shared.termux.settings.preferences.TermuxAppSharedPreferences;
import com.termux.shared.termux.settings.properties.TermuxAppSharedProperties;
import com.termux.shared.termux.settings.properties.TermuxPropertyConstants;
import com.termux.shared.termux.terminal.TermuxTerminalViewClientBase;
import com.termux.shared.termux.terminal.TermuxTerminalSessionClientBase;
import com.termux.terminal.TerminalEmulator;
import com.termux.terminal.TerminalOutput;
import com.termux.terminal.TerminalSession;
import com.termux.view.TerminalView;

import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/** Exercises the real terminal editor/connection gates before focus, without starting a shell. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {30, 34}, application = Application.class,
    shadows = TerminalSystemInputPolicyTest.TerminalOutputShadow.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class TerminalSystemInputPolicyTest {
    public static class Host extends TermuxActivity {
        TerminalView terminal;
        TermuxAppSharedPreferences preferences;
        TermuxAppSharedProperties properties;
        int builtInRequests;

        @Override public TerminalView getTerminalView() { return terminal; }
        @Override public TermuxAppSharedPreferences getPreferences() { return preferences; }
        @Override public TermuxAppSharedProperties getProperties() { return properties; }
        @Override public boolean isBuiltInKeyboardShowing() { return false; }
        @Override public void showAppKeyboard() { builtInRequests++; }
    }

    /** Only the OS/process output boundary is captured; InputConnection conversion stays real. */
    @Implements(TerminalView.class)
    public static class TerminalOutputShadow extends org.robolectric.shadows.ShadowView {
        final StringBuilder text = new StringBuilder();
        @Implementation protected void inputCodePoint(int source, int point, boolean ctrl, boolean alt) {
            text.appendCodePoint(point);
        }
    }

    private Host host;
    private TermuxTerminalViewClient client;
    private FrameLayout root;
    private Button other;

    @Before public void setup() {
        ActivityController<Host> controller = Robolectric.buildActivity(Host.class);
        host = controller.get();
        host.setTheme(androidx.appcompat.R.style.Theme_AppCompat_Light_NoActionBar);
        host.getSharedPreferences("keyboard_mode", 0).edit().clear().commit();
        host.preferences = TermuxAppSharedPreferences.build(host, true);
        host.preferences.setSoftKeyboardEnabled(true);
        host.preferences.setSoftKeyboardEnabledOnlyIfNoHardware(false);
        host.properties = TermuxAppSharedProperties.init(host);
        setHiddenOnStartup(false);
        root = new FrameLayout(host);
        other = new Button(host);
        other.setFocusableInTouchMode(true);
        root.addView(other, new FrameLayout.LayoutParams(100, 80));
        host.terminal = new TerminalView(host, null);
        host.terminal.setFocusableInTouchMode(true);
        host.terminal.setTextSize(14);
        root.addView(host.terminal, new FrameLayout.LayoutParams(600, 400));
        host.terminal.setId(com.termux.R.id.terminal_view);
        host.setContentView(root);
        ReflectionHelpers.setField(host, "mIntegratedX11Enabled", false);
        ReflectionHelpers.callInstanceMethod(host, "setTermuxTerminalViewAndClients");
        client = host.getTermuxTerminalViewClient();
        controller.visible().windowFocusChanged(true);
        other.requestFocus();
    }

    private void setHiddenOnStartup(boolean hidden) {
        Object shared = ReflectionHelpers.getField(host.properties, "mSharedProperties");
        Map<String, Object> values = new HashMap<>();
        values.put(TermuxPropertyConstants.KEY_HIDE_SOFT_KEYBOARD_ON_STARTUP, hidden);
        ReflectionHelpers.setField(shared, "mMap", values);
    }

    @After public void cleanup() {
        AppKeyboard.unregister(host.getWindow());
    }

    private void idle() {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1));
    }

    private void attachEmulator() {
        host.terminal.mEmulator = new TerminalEmulator(new TerminalOutput() {
            public void write(byte[] data, int offset, int count) { }
            public void titleChanged(String oldTitle, String newTitle) { }
            public void onCopyTextToClipboard(String text) { }
            public void onPasteTextFromClipboard() { }
            public void onBell() { }
            public void onColorsChanged() { }
        }, 80, 24, 100, new TermuxTerminalSessionClientBase());
    }

    @Test public void firstFocusCannotExposeASystemEditorOrConnection() {
        boolean[] observed = {false};
        host.terminal.setOnFocusChangeListener((view, focused) -> {
            if (focused) {
                observed[0] = true;
                assertFalse(view.onCheckIsTextEditor());
                assertNull(view.onCreateInputConnection(new EditorInfo()));
            }
        });
        assertTrue(host.terminal.requestFocus());
        assertTrue(observed[0]);
        assertEquals(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN,
            host.getWindow().getAttributes().softInputMode & WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE);
    }

    @Test public void builtInConnectionStillDeliversUnicodeWhileSystemConnectionIsAbsent() {
        attachEmulator();
        host.terminal.requestFocus();
        assertNull(host.terminal.onCreateInputConnection(new EditorInfo()));
        InputConnection connection = host.terminal.createTerminalInputConnection(new EditorInfo());
        assertNotNull(connection);
        assertTrue(connection.commitText("中文🙂", 1));
        assertEquals("中文🙂", ((TerminalOutputShadow) Shadow.extract(host.terminal)).text.toString());
    }

    @Test public void hardwareControlKeyStillReachesTheTerminalWithSystemImeDisabled() {
        attachEmulator();
        KeyEvent[] received = {null};
        TermuxTerminalViewClient hardwareClient = new TermuxTerminalViewClient(host, null) {
            @Override public boolean onKeyDown(int keyCode, KeyEvent event, TerminalSession session) {
                received[0] = event;
                return true;
            }
        };
        host.terminal.setTerminalViewClient(hardwareClient);
        assertFalse(host.terminal.onCheckIsTextEditor());
        KeyEvent controlC = new KeyEvent(1, 2, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_C, 0, KeyEvent.META_CTRL_ON);
        assertTrue(host.terminal.onKeyDown(controlC.getKeyCode(), controlC));
        assertSame(controlC, received[0]);
        assertTrue(received[0].isCtrlPressed());
    }

    @Test public void hostRestorationCannotReenableSystemInputInBuiltInMode() {
        client.setSystemInputEnabled(false);
        client.setSystemInputEnabled(true);
        assertFalse(host.terminal.onCheckIsTextEditor());
        assertNull(host.terminal.onCreateInputConnection(new EditorInfo()));
        KeyboardMode.setBuiltIn(host, false);
        client.applyKeyboardMode();
        assertTrue(host.terminal.onCheckIsTextEditor());
        assertNotNull(host.terminal.onCreateInputConnection(new EditorInfo()));
        client.setSystemInputEnabled(false);
        assertNull(host.terminal.onCreateInputConnection(new EditorInfo()));
        client.setSystemInputEnabled(true);
        assertNotNull(host.terminal.onCreateInputConnection(new EditorInfo()));
        assertEquals(WindowManager.LayoutParams.SOFT_INPUT_STATE_UNSPECIFIED,
            host.getWindow().getAttributes().softInputMode & WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE);
        KeyboardMode.setBuiltIn(host, true);
        // The global mode gates the editor even before a lifecycle refresh can run.
        assertFalse(host.terminal.onCheckIsTextEditor());
        client.applyKeyboardMode();
        assertNull(host.terminal.onCreateInputConnection(new EditorInfo()));
    }

    @Test public void startupUsesBuiltInRouteWithoutShowingSystemIme() {
        client.setSoftKeyboardState(true, false);
        idle();
        assertTrue(host.builtInRequests > 0);
        InputMethodManager input = (InputMethodManager) host.getSystemService(Context.INPUT_METHOD_SERVICE);
        assertFalse(Shadows.shadowOf(input).isSoftInputVisible());
        assertNull(host.terminal.onCreateInputConnection(new EditorInfo()));
    }

    @Test public void systemModeStillOpensTheSystemImeAtStartup() {
        KeyboardMode.setBuiltIn(host, false);
        client.setSoftKeyboardState(true, false);
        idle();
        InputMethodManager input = (InputMethodManager) host.getSystemService(Context.INPUT_METHOD_SERVICE);
        assertTrue(Shadows.shadowOf(input).isSoftInputVisible());
        assertEquals(0, host.builtInRequests);
        assertNotNull(host.terminal.onCreateInputConnection(new EditorInfo()));
    }

    @Test public void defaultTerminalHostsKeepSystemInputCompatibility() {
        host.terminal.setTerminalViewClient(new TermuxTerminalViewClientBase());
        assertTrue(host.terminal.onCheckIsTextEditor());
        assertNotNull(host.terminal.onCreateInputConnection(new EditorInfo()));
    }

    @Test public void startupHiddenAndDisabledKeyboardRemainHidden() {
        setHiddenOnStartup(true);
        client.setSoftKeyboardState(true, false);
        idle();
        assertEquals(0, host.builtInRequests);
        assertFalse(host.terminal.onCheckIsTextEditor());
        setHiddenOnStartup(false);
        host.preferences.setSoftKeyboardEnabled(false);
        client.setSoftKeyboardState(true, false);
        idle();
        assertEquals(0, host.builtInRequests);
    }

    @Test public void connectedHardwareKeyboardStillPreventsAutomaticSoftKeyboard() {
        Configuration configuration = host.getResources().getConfiguration();
        configuration.keyboard = Configuration.KEYBOARD_QWERTY;
        configuration.hardKeyboardHidden = Configuration.HARDKEYBOARDHIDDEN_NO;
        host.preferences.setSoftKeyboardEnabledOnlyIfNoHardware(true);
        client.setSoftKeyboardState(true, false);
        idle();
        assertEquals(0, host.builtInRequests);
        assertTrue(host.terminal.hasFocus());
    }

    @Test public void leavingSurfaceOrStoppingCancelsTheDelayedOpen() {
        client.setSoftKeyboardState(true, false);
        root.setVisibility(View.GONE);
        idle();
        assertEquals(0, host.builtInRequests);
        root.setVisibility(View.VISIBLE);
        client.setSoftKeyboardState(true, false);
        client.onStop();
        idle();
        assertEquals(0, host.builtInRequests);
    }
}
