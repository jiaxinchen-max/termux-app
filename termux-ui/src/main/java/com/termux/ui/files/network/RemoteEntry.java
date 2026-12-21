package com.termux.ui.files.network;

import java.io.IOException;

public final class RemoteEntry {
    public final String name, path;
    public final boolean directory, link;

    /** -1 means unavailable, never a fabricated zero. */
    public final long size, modified;

    private RemoteEntry(String path) {
        this.name = path;
        this.path = path;
        this.directory = true;
        this.link = false;
        this.size = -1;
        this.modified = -1;
    }

    public static RemoteEntry root(String path) throws IOException {
        return new RemoteEntry(RemotePath.normalize(path));
    }

    public RemoteEntry(
            String parent, String name, boolean directory, boolean link, long size, long modified)
            throws IOException {
        this.name = RemotePath.name(name);
        this.path = RemotePath.child(parent, name);
        this.directory = directory;
        this.link = link;
        this.size = size;
        this.modified = modified;
    }
}
