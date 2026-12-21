package com.termux.ui.files.network;

import java.io.IOException;

public final class RemoteClients {
    private RemoteClients() {}

    public static RemoteFileClient create(RemoteConnection c) {
        switch (c.protocol) {
            case SFTP:
                return new SftpFileClient();
            case FTP:
                return new FtpFileClient();
            case SMB:
                return new SmbFileClient();
            default:
                throw new IllegalArgumentException();
        }
    }

    public static RemoteFileClient.HostKeyCheck pinned(RemoteConnection config) {
        return (key, fingerprint) -> {
            if (config.hostKey.isEmpty() || !config.hostKey.equals(key))
                throw new IOException("host_key_confirmation_required");
        };
    }
}
