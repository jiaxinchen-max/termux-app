package com.termux.x11.controller.winhandler;

import com.termux.x11.controller.inputcontrols.GamepadState;

/** One Games session's logical pad, independent of the currently visible touch layout. */
public final class GamepadSession {
    // Positive and independent of layout ids and Android's physical device ids.
    static final int DEVICE_ID = 0x47504144;
    static final String DEVICE_NAME = "Virtual Gamepad";
    final GamepadApiPolicy inputApis = new GamepadApiPolicy();
    private Object virtualSource;
    private final GamepadState virtualState = new GamepadState();
    private boolean interactive;
    private boolean closed;
    private long generation;

    synchronized void setVirtualSource(Object source) {
        virtualSource = source;
        virtualState.copy(new GamepadState());
        generation++;
    }

    synchronized void updateVirtualState(Object source, GamepadState state) {
        if (!closed && source == virtualSource && source != null && interactive)
            virtualState.copy(state);
    }

    synchronized void setInteractive(boolean interactive) {
        if (this.interactive == interactive) return;
        this.interactive = interactive;
        virtualState.copy(new GamepadState());
        generation++;
    }

    synchronized void releaseInput() {
        virtualState.copy(new GamepadState());
        generation++;
    }

    synchronized void invalidateQueuedInput() {
        generation++;
    }

    synchronized Snapshot snapshot(GamepadState physicalState) {
        GamepadState state = new GamepadState();
        if (interactive && !closed) {
            if (virtualSource != null) state.copy(virtualState);
            else if (physicalState != null) state.copy(physicalState);
        }
        return new Snapshot(!closed, generation, state);
    }

    /** Invalidate queued presses when a layout is replaced, hidden or loses focus. */
    synchronized boolean isCurrent(Snapshot snapshot) {
        return !closed && snapshot.generation == generation;
    }

    /** Called when the owning game Activity really finishes, not for configuration recreation. */
    public synchronized void close() {
        closed = true;
        virtualSource = null;
        releaseInput();
        inputApis.clear();
    }

    static final class Snapshot {
        final boolean connected;
        final long generation;
        final GamepadState state;

        Snapshot(boolean connected, long generation, GamepadState state) {
            this.connected = connected;
            this.generation = generation;
            this.state = state;
        }
    }
}
