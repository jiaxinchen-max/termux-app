package com.termux.x11.controller.winhandler;

import android.app.Activity;
import com.termux.x11.LorieView;
import com.termux.x11.LorieViewRuntimeApi;
import com.termux.x11.controller.inputcontrols.Binding;
import com.termux.x11.controller.inputcontrols.ControlsProfile;
import com.termux.x11.controller.inputcontrols.ExternalController;
import com.termux.x11.controller.inputcontrols.InputControlsManager;
import com.termux.x11.controller.widget.InputControlsView;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.ArrayList;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

/** Exercises the real layout -> handler -> 64-byte packet path; only UDP/native display are replaced. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, shadows = GamepadLiveActivationTest.NativeDisplay.class)
public class GamepadLiveActivationTest {
    public static class HostActivity extends Activity {
        @Override public void onCreate(android.os.Bundle state) {
            setTheme(android.R.style.Theme_Material_Light_NoActionBar);
            super.onCreate(state);
        }
    }
    @Implements(LorieView.class)
    public static class NativeDisplay extends org.robolectric.shadows.ShadowSurfaceView {
        @Implementation protected static void __staticInitializer__() {}
        @Implementation protected void nativeInit() {}
    }

    static class Handler extends WinHandler {
        final ArrayDeque<Runnable> pending = new ArrayDeque<>();
        final ArrayList<byte[]> packets = new ArrayList<>();
        final ArrayList<Integer> ports = new ArrayList<>();
        Handler(LorieViewRuntimeApi.WinHandlerHost host) { super(host); }
        @Override boolean isInitReceived() { return true; }
        @Override protected void addAction(Runnable action) { pending.add(action); }
        @Override protected boolean sendPacket(int port, int length) {
            assertEquals(64, length);
            packets.add(java.util.Arrays.copyOf(sendData.array(), length)); ports.add(port);
            return true;
        }
        void flush() { while (!pending.isEmpty()) pending.remove().run(); }
        void clear() { flush(); packets.clear(); ports.clear(); }
        void query(int port, boolean xinput, boolean notify) {
            receiveData.clear(); receiveData.put((byte)(xinput ? 1 : 0)).put((byte)(notify ? 1 : 0));
            receiveData.flip(); gamepadHandler.handleGetGamepadRequest(port); flush();
        }
        int lastId() { return read(packets.get(packets.size()-1)).getInt(1); }
    }

    Activity activity;
    InputControlsView view;
    Handler handler;
    GamepadSession session;
    LorieView display;

    @Before public void setUp() {
        activity = Robolectric.buildActivity(HostActivity.class).setup().get();
        view = new InputControlsView(activity);
        display = new LorieView(activity, null);
        view.setXServer(display);
        LorieViewRuntimeApi.WinHandlerHost host = (LorieViewRuntimeApi.WinHandlerHost) Proxy.newProxyInstance(
            getClass().getClassLoader(), new Class<?>[]{LorieViewRuntimeApi.WinHandlerHost.class},
            (proxy, method, args) -> {
                if (method.getName().equals("getActivity")) return activity;
                if (method.getName().equals("getInputControlsView")) return view;
                if (method.getReturnType() == boolean.class) return false;
                return null;
            });
        handler = new Handler(host); display.setWinHandler(handler);
        session = new GamepadSession(); handler.gamepadHandler.setSession(session);
        handler.gamepadHandler.setInteractive(true);
        handler.clear();
    }

    ControlsProfile profile(int id, String binding) throws Exception {
        File file = new File(InputControlsManager.getProfilesDir(activity), "controls-" + id + ".icp");
        // Metadata discovery deliberately precedes any Canvas draw or geometry loading.
        Files.write(file.toPath(), ("{\"elements\":[{\"bindings\":[\"" + binding
            + "\",\"NONE\"]}]}").getBytes(StandardCharsets.UTF_8));
        ControlsProfile profile = new ControlsProfile(activity, id); profile.setName("Pad " + id);
        return profile;
    }
    static ByteBuffer read(byte[] bytes) { return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN); }
    ArrayList<byte[]> states(int port) {
        ArrayList<byte[]> found = new ArrayList<>();
        for (int i=0; i<handler.packets.size(); i++)
            if (handler.ports.get(i)==port && handler.packets.get(i)[0]==9) found.add(handler.packets.get(i));
        return found;
    }

    @Test public void startupOffEnumeratesAndAcquiresOnceThenLiveEnableDeliversPressRelease() throws Exception {
        handler.query(40000, false, false);
        int id = handler.lastId(); assertTrue(id > 0);
        handler.gamepadHandler.handleReleaseGamepadRequest(40000);
        handler.query(7948, false, true); assertEquals(id, handler.lastId());
        view.setProfile(profile(3, "GAMEPAD_BUTTON_A"));
        handler.clear();
        view.handleInputEvent(Binding.GAMEPAD_BUTTON_A, true);
        view.handleInputEvent(Binding.GAMEPAD_BUTTON_A, false);
        handler.flush();
        ArrayList<byte[]> states = states(7948); assertEquals(2, states.size());
        assertEquals(id, read(states.get(0)).getInt(2));
        assertEquals(1, read(states.get(0)).getShort(6));
        assertEquals(0, read(states.get(1)).getShort(6));
    }

    @Test public void switchingLayoutAndTurningItOffRetainsIdentityAndReleasesQueuedInput() throws Exception {
        handler.query(7948, false, true); int id = handler.lastId();
        view.setProfile(profile(3,"GAMEPAD_BUTTON_A")); handler.clear();
        view.handleInputEvent(Binding.GAMEPAD_BUTTON_A, true);
        view.setProfile(profile(17,"GAMEPAD_BUTTON_B"));
        handler.flush();
        for (byte[] packet : states(7948)) {
            assertEquals(id, read(packet).getInt(2)); assertEquals(0, read(packet).getShort(6));
        }
        view.handleInputEvent(Binding.GAMEPAD_BUTTON_B,true); handler.flush();
        view.setProfile(null); handler.flush();
        byte[] last = states(7948).get(states(7948).size()-1);
        assertEquals(1,last[1]); assertEquals(id,read(last).getInt(2));
        assertEquals(0, read(last).getShort(6));
        view.setProfile(profile(3,"GAMEPAD_BUTTON_A")); handler.clear();
        view.handleInputEvent(Binding.GAMEPAD_BUTTON_A,true); handler.flush();
        assertEquals(1, read(states(7948).get(0)).getShort(6));
    }

    @Test public void disabledApiNeverGetsPressedStateAndReenableUsesExistingSubscription() throws Exception {
        handler.query(7948,false,true); handler.query(7949,true,true);
        view.setProfile(profile(3,"GAMEPAD_BUTTON_A")); handler.gamepadHandler.setInputApis(true,false);
        handler.clear(); view.handleInputEvent(Binding.GAMEPAD_BUTTON_A,true); handler.flush();
        assertEquals(0, states(7948).size());
        assertEquals(1,read(states(7949).get(0)).getShort(6));
        handler.gamepadHandler.setInputApis(true,true); handler.clear();
        view.handleInputEvent(Binding.GAMEPAD_BUTTON_A,false); handler.flush();
        assertEquals(0, read(states(7948).get(0)).getShort(6));
        handler.gamepadHandler.setInputApis(false,false); handler.clear();
        handler.query(40001,false,false); assertEquals(0,handler.lastId());
        handler.query(40002,true,false); assertEquals(0,handler.lastId());
    }

    @Test public void recreationRetainsAcquiredClientButFinalCloseClearsIt() throws Exception {
        handler.query(7948,false,true); int id = handler.lastId();
        handler.gamepadHandler.clearInputClients();
        Handler replacement = new Handler(handler.host);
        replacement.gamepadHandler.setSession(session); display.setWinHandler(replacement);
        assertTrue(replacement.gamepadHandler.hasSessionSubscribers());
        handler = replacement;
        view.setProfile(profile(3,"GAMEPAD_BUTTON_A")); handler.clear();
        view.handleInputEvent(Binding.GAMEPAD_BUTTON_A,true); handler.flush();
        assertEquals(id,read(states(7948).get(0)).getInt(2));
        assertEquals(1,read(states(7948).get(0)).getShort(6));
        session.close(); assertFalse(handler.gamepadHandler.hasSessionSubscribers());
    }

    @Test public void rapidApiDisableReenableDoesNotReplayQueuedPress() throws Exception {
        handler.query(7948,false,true);
        view.setProfile(profile(3,"GAMEPAD_BUTTON_A")); handler.clear();
        view.handleInputEvent(Binding.GAMEPAD_BUTTON_A,true);
        view.handleInputEvent(Binding.GAMEPAD_BUTTON_A,false);
        handler.gamepadHandler.setInputApis(true,false);
        handler.gamepadHandler.setInputApis(true,true);
        handler.flush();
        for (byte[] packet : states(7948)) assertEquals(0,read(packet).getShort(6));
    }

    @Test public void stoppedBridgeCannotBeResurrectedByDelayedStart() {
        WinHandler bridge = new WinHandler(handler.host);
        bridge.stop(); bridge.start();
        assertFalse(ReflectionHelpers.getField(bridge,"running"));
        assertNull(ReflectionHelpers.getField(bridge,"socket"));
    }

    @Test public void ordinaryX11DoesNotPreconnectAndKeyboardLayoutStaysOnItsOwnChannel() throws Exception {
        handler.gamepadHandler.setSession(null);
        handler.query(40000,false,false); assertEquals(0,handler.lastId());
        ControlsProfile keyboard = profile(1,"KEY_W");
        assertFalse(keyboard.isVirtualGamepad()); assertFalse(keyboard.isElementsLoaded());
        view.setProfile(keyboard);
        handler.query(40001,false,false); assertEquals(0,handler.lastId());
    }

    @Test public void physicalPadStillFeedsSingleSlotWhenTouchLayoutIsOff() throws Exception {
        ExternalController physical = new ExternalController() {
            @Override public boolean isConnected() { return true; }
            @Override public int getDeviceId() { return 25; }
        };
        ReflectionHelpers.setField(handler.gamepadHandler,"legacyController",physical);
        handler.query(7948,false,true); int id=handler.lastId();
        physical.state.buttons=2; handler.gamepadHandler.sendGamepadState(physical); handler.flush();
        assertEquals(2,read(states(7948).get(states(7948).size()-1)).getShort(6));
        view.setProfile(profile(3,"GAMEPAD_BUTTON_A"));
        view.handleInputEvent(Binding.GAMEPAD_BUTTON_A,true);handler.flush();
        assertEquals(2,physical.state.buttons);
        view.setProfile(null);handler.flush();
        byte[] last=states(7948).get(states(7948).size()-1);
        assertEquals(id,read(last).getInt(2)); assertEquals(2,read(last).getShort(6));
    }
}
