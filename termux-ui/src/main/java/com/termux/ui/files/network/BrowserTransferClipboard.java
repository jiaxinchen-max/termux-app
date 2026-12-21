package com.termux.ui.files.network;

import java.util.*;

/** Paths only, process-local. Remote paths never masquerade as local File values. */
public final class BrowserTransferClipboard {
    public final String connectionId;
    public final List<String> paths;
    public final boolean cut;
    private static BrowserTransferClipboard current;

    private BrowserTransferClipboard(String id, List<String> paths, boolean cut) {
        this.connectionId = id;
        this.paths = Collections.unmodifiableList(new ArrayList<>(paths));
        this.cut = cut;
    }

    public static synchronized void set(String id, List<String> paths, boolean cut) {
        current = new BrowserTransferClipboard(id, paths, cut);
    }

    public static synchronized BrowserTransferClipboard get() {
        return current;
    }

    public static synchronized void clear() {
        current = null;
    }

    public boolean remote() {
        return connectionId != null;
    }
}
