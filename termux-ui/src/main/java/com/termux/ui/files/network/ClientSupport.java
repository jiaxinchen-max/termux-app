package com.termux.ui.files.network;

import java.io.*;

abstract class ClientSupport implements RemoteFileClient {
    protected RemoteConnection config;

    protected String checked(String path) throws IOException {
        return RemotePath.scoped(config.root, path);
    }

    public void checkMutable(String path) throws IOException {
        mutable(path);
    }

    protected String mutable(String path) throws IOException {
        String p = checked(path);
        if (p.equals(config.root)) throw new IOException("protected_root");
        return p;
    }

    protected void absent(String path) throws IOException {
        if (stat(path) != null) throw new IOException("destination_exists");
    }

    protected void notLink(String path) throws IOException {
        RemoteEntry e = stat(path);
        if (e == null) throw new IOException("source_missing");
        if (e.link) throw new IOException("link_not_followed");
    }

    static void stream(InputStream in, OutputStream out, Progress progress) throws IOException {
        byte[] bytes = new byte[64 * 1024];
        int count;
        while ((count = in.read(bytes)) != -1) {
            if (Thread.currentThread().isInterrupted())
                throw new java.io.InterruptedIOException("cancelled");
            out.write(bytes, 0, count);
            progress.bytes(count);
        }
        out.flush();
    }

    protected static IOException failure(Exception e) {
        return e instanceof IOException
                ? (IOException) e
                : new IOException("protocol_operation_failed", e);
    }
}
