package com.termux.ui.files.network;

import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

/** One operation/session owner at a time. close() may also be called to cancel pending I/O. */
public interface RemoteFileClient extends Closeable {
    interface Progress {
        void bytes(long count) throws IOException;
    }

    interface HostKeyCheck {
        void verify(String key, String fingerprint) throws IOException;
    }

    void connect(RemoteConnection config, Secrets secrets, HostKeyCheck keys) throws IOException;

    List<RemoteEntry> list(String path) throws IOException;

    /** null ONLY on an explicit not-found response; access and network failures throw. */
    RemoteEntry stat(String path) throws IOException;

    void download(String path, OutputStream output, Progress progress) throws IOException;

    void upload(String path, InputStream input, boolean allowPublishRace, Progress progress)
            throws IOException;

    void mkdir(String path) throws IOException;

    void rename(String from, String to, boolean allowPublishRace) throws IOException;

    void checkMutable(String path) throws IOException;

    void delete(String path, boolean directory) throws IOException;

    /** SFTP/FTP APIs cannot promise exclusive publish; UI must obtain task-specific consent. */
    boolean exclusivePublish();

    String status();

    @Override
    void close();
}
