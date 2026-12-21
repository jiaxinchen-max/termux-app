package com.termux.ui.files.network;

import java.util.*;

/** In-memory command. No secrets or command payload are sent in an Intent. */
public final class TransferJob {
    public enum Action {
        UPLOAD,
        DOWNLOAD,
        DELETE,
        MOVE,
        MKDIR,
        CREATE,
        RENAME
    }

    public final String id = UUID.randomUUID().toString();
    public final RemoteConnection connection;
    public final Action action;
    public final List<String> sources;
    public final String destination;
    public final boolean publishConsent;

    public TransferJob(
            RemoteConnection connection,
            Action action,
            List<String> sources,
            String destination,
            boolean publishConsent) {
        this.connection = connection;
        this.action = action;
        this.sources = Collections.unmodifiableList(new ArrayList<>(sources));
        this.destination = destination;
        this.publishConsent = publishConsent;
    }
}
