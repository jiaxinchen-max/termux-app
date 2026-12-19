package com.termux.x11.controller.winhandler;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArraySet;

/** API selection and per-client identity for the single-controller UDP protocol. */
final class GamepadApiPolicy {
    private volatile byte apiFlags = 0x0c;
    private final ConcurrentHashMap<Integer, Boolean> clients = new ConcurrentHashMap<>();
    // Avoid ConcurrentHashMap.KeySetView factories missing from the app's desugared runtime.
    private final Set<Integer> subscribers = new CopyOnWriteArraySet<>();

    void setEnabled(boolean xinput, boolean dinput) {
        apiFlags = (byte) ((xinput ? 0x04 : 0) | (dinput ? 0x08 : 0));
    }

    boolean register(int port, boolean isXinput) {
        return register(port, isXinput, false);
    }

    boolean register(int port, boolean isXinput, boolean notify) {
        clients.put(port, isXinput);
        // A device query is not an unsubscribe. Only RELEASE or bridge shutdown removes it.
        if (notify) subscribers.add(port);
        return isEnabled(isXinput);
    }

    Iterable<Integer> subscribedPorts() { return subscribers; }

    boolean allows(int port) {
        Boolean api = clients.get(port);
        return api != null && isEnabled(api);
    }

    private boolean isEnabled(boolean isXinput) { return (apiFlags & (isXinput ? 0x04 : 0x08)) != 0; }

    byte flags(byte mapper) {
        return (byte) ((mapper == 1 ? 0x02 : 0x01) | apiFlags);
    }

    void remove(int port) { subscribers.remove(port); clients.remove(port); }
    void clear() { subscribers.clear(); clients.clear(); }
}
