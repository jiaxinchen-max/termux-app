package com.termux.x11.controller.winhandler;

import com.termux.x11.controller.inputcontrols.GamepadState;
import org.junit.Test;
import static org.junit.Assert.*;

public class GamepadSessionTest {
    @Test public void neutralPadExistsBeforeAnyLayoutAndWhileInactive() {
        GamepadSession session = new GamepadSession();
        assertTrue(session.snapshot(null).connected);
        assertEquals(0, session.snapshot(null).state.buttons);
        assertEquals(-1, session.snapshot(null).state.getPovHat());
        session.setInteractive(true);
        assertTrue(session.snapshot(null).connected);
        assertEquals(0, session.snapshot(null).state.triggerL, 0);
    }

    @Test public void switchingAndDisablingLayoutInvalidateQueuedPresses() {
        GamepadSession session = new GamepadSession();
        Object first = new Object(), next = new Object();
        GamepadState pressed = new GamepadState(); pressed.buttons = 1;
        session.setInteractive(true);
        session.setVirtualSource(first);
        session.updateVirtualState(first, pressed);
        GamepadSession.Snapshot old = session.snapshot(null);
        assertEquals(1, old.state.buttons);
        session.setVirtualSource(next);
        assertFalse(session.isCurrent(old));
        session.updateVirtualState(first, pressed);
        assertEquals(0, session.snapshot(null).state.buttons);
        session.updateVirtualState(next, pressed);
        assertEquals(1, session.snapshot(null).state.buttons);
        session.setVirtualSource(null);
        assertEquals(0, session.snapshot(null).state.buttons);
        assertTrue(session.snapshot(null).connected);
    }

    @Test public void snapshotsKeepPressAndReleaseDistinct() {
        GamepadSession session = new GamepadSession();
        Object source = new Object();
        session.setVirtualSource(source); session.setInteractive(true);
        GamepadState state = new GamepadState(); state.buttons = 1;
        session.updateVirtualState(source, state);
        GamepadSession.Snapshot down = session.snapshot(null);
        state.buttons = 0; session.updateVirtualState(source, state);
        assertEquals(1, down.state.buttons);
        assertEquals(0, session.snapshot(null).state.buttons);
    }

    @Test public void virtualInputDoesNotPollutePhysicalInputAndKeepsExistingPriority() {
        GamepadSession session = new GamepadSession(); session.setInteractive(true);
        GamepadState physical = new GamepadState(); physical.buttons = 2;
        assertEquals(2, session.snapshot(physical).state.buttons);
        Object source = new Object(); session.setVirtualSource(source);
        GamepadState virtual = new GamepadState(); virtual.buttons = 1;
        session.updateVirtualState(source, virtual);
        assertEquals(1, session.snapshot(physical).state.buttons);
        assertEquals(2, physical.buttons);
        session.setVirtualSource(null);
        assertEquals(2, session.snapshot(physical).state.buttons);
    }

    @Test public void focusLossReleasesBothSourcesWithoutReplayingOldVirtualState() {
        GamepadSession session = new GamepadSession(); session.setInteractive(true);
        Object source = new Object(); session.setVirtualSource(source);
        GamepadState state = new GamepadState(); state.buttons = 1; state.thumbLX = 1;
        session.updateVirtualState(source, state);
        GamepadSession.Snapshot down = session.snapshot(null);
        session.setInteractive(false);
        assertFalse(session.isCurrent(down));
        assertEquals(0, session.snapshot(state).state.buttons);
        session.updateVirtualState(source, state);
        session.setInteractive(true);
        assertEquals(0, session.snapshot(null).state.buttons);
        assertEquals(0, session.snapshot(null).state.thumbLX, 0);
    }

    @Test public void actualSessionEndClearsSubscriptionsAndNeverLeaksToNextGame() {
        GamepadSession session = new GamepadSession();
        session.inputApis.register(7948, false, true);
        session.close();
        assertFalse(session.snapshot(null).connected);
        assertFalse(session.inputApis.subscribedPorts().iterator().hasNext());
        GamepadSession next = new GamepadSession();
        assertTrue(next.snapshot(null).connected);
        assertFalse(next.inputApis.allows(7948));
    }
}
