package com.termux.ui.files.network;

import com.hierynomus.msdtyp.AccessMask;
import com.hierynomus.mserref.NtStatus;
import com.hierynomus.msfscc.FileAttributes;
import com.hierynomus.msfscc.fileinformation.*;
import com.hierynomus.mssmb2.*;
import com.hierynomus.smbj.*;
import com.hierynomus.smbj.auth.AuthenticationContext;
import com.hierynomus.smbj.connection.Connection;
import com.hierynomus.smbj.session.Session;
import com.hierynomus.smbj.share.*;

import java.io.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

public final class SmbFileClient extends ClientSupport {
    private volatile SMBClient client;
    private volatile Connection connection;
    private volatile Session session;
    private volatile DiskShare share;

    public void connect(RemoteConnection c, Secrets secret, HostKeyCheck keys) throws IOException {
        config = c;
        c.validate();
        try {
            client =
                    new SMBClient(
                            SmbConfig.builder()
                                    .withDialects(
                                            SMB2Dialect.SMB_3_1_1,
                                            SMB2Dialect.SMB_3_0_2,
                                            SMB2Dialect.SMB_3_0,
                                            SMB2Dialect.SMB_2_1,
                                            SMB2Dialect.SMB_2_0_2)
                                    .withDfsEnabled(false)
                                    .withMultiProtocolNegotiate(false)
                                    .withTimeout(30, TimeUnit.SECONDS)
                                    .withSoTimeout(30000)
                                    .build());
            connection = client.connect(c.host, c.port);
            session =
                    connection.authenticate(
                            new AuthenticationContext(c.user, secret.password, c.domain));
            // Direct known-share access does not depend on server share enumeration permission.
            Share opened = session.connectShare(c.share);
            if (!(opened instanceof DiskShare)) {
                opened.close();
                throw new IOException("not_disk_share");
            }
            share = (DiskShare) opened;
            safe(c.root);
            if (!share.folderExists(raw(c.root))) throw new IOException("directory_unavailable");
        } catch (Exception e) {
            close();
            throw failure(e);
        }
    }

    private String raw(String p) throws IOException {
        String normalized = checked(p);
        for (String part : normalized.split("/"))
            if (!part.isEmpty()) {
                if (part.indexOf(':') >= 0
                        || part.endsWith(".")
                        || part.endsWith(" ")
                        || part.indexOf('*') >= 0
                        || part.indexOf('?') >= 0) throw new IOException("invalid_smb_name");
            }
        return normalized.substring(1).replace('/', '\\');
    }

    private boolean reparse(long attributes) {
        return (attributes & FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT.getValue()) != 0;
    }

    private FileAllInformation infoNoFollow(String smbPath) throws IOException {
        try (DiskEntry entry =
                share.open(
                        smbPath,
                        EnumSet.of(AccessMask.FILE_READ_ATTRIBUTES),
                        EnumSet.noneOf(FileAttributes.class),
                        SMB2ShareAccess.ALL,
                        SMB2CreateDisposition.FILE_OPEN,
                        EnumSet.of(SMB2CreateOptions.FILE_OPEN_REPARSE_POINT))) {
            return entry.getFileInformation();
        }
    }

    private void safe(String path) throws IOException {
        raw(path);
        // Check from the share root, including ancestors of configured root. Never follow
        // DFS/reparse points.
        String current = "";
        for (String part : checked(path).substring(1).split("/"))
            if (!part.isEmpty()) {
                current += current.isEmpty() ? part : "\\" + part;
                try {
                    if (reparse(infoNoFollow(current).getBasicInformation().getFileAttributes()))
                        throw new IOException("link_not_followed");
                } catch (SMBApiException e) {
                    if (e.getStatus() == NtStatus.STATUS_OBJECT_NAME_NOT_FOUND
                            || e.getStatus() == NtStatus.STATUS_OBJECT_PATH_NOT_FOUND) break;
                    throw failure(e);
                }
            }
    }

    public List<RemoteEntry> list(String path) throws IOException {
        try {
            safe(path);
            List<RemoteEntry> out = new ArrayList<>();
            for (FileIdBothDirectoryInformation f : share.list(raw(path))) {
                if (f.getFileName().equals(".") || f.getFileName().equals("..")) continue;
                out.add(
                        new RemoteEntry(
                                path,
                                f.getFileName(),
                                (f.getFileAttributes()
                                                & FileAttributes.FILE_ATTRIBUTE_DIRECTORY
                                                        .getValue())
                                        != 0,
                                reparse(f.getFileAttributes()),
                                f.getEndOfFile(),
                                f.getLastWriteTime().toEpochMillis()));
            }
            return out;
        } catch (RuntimeException e) {
            throw failure(e);
        }
    }

    public RemoteEntry stat(String path) throws IOException {
        try {
            if (path.equals(config.root)) {
                safe(path);
                return RemoteEntry.root(path);
            }
            safe(RemotePath.parent(path));
            FileAllInformation f = infoNoFollow(raw(path));
            return new RemoteEntry(
                    RemotePath.parent(path),
                    RemotePath.basename(path),
                    f.getStandardInformation().isDirectory(),
                    reparse(f.getBasicInformation().getFileAttributes()),
                    f.getStandardInformation().getEndOfFile(),
                    f.getBasicInformation().getLastWriteTime().toEpochMillis());
        } catch (SMBApiException e) {
            if (e.getStatus() == NtStatus.STATUS_OBJECT_NAME_NOT_FOUND
                    || e.getStatus() == NtStatus.STATUS_OBJECT_PATH_NOT_FOUND) return null;
            throw failure(e);
        } catch (RuntimeException e) {
            throw failure(e);
        }
    }

    private DiskEntry open(String path, Set<AccessMask> mask, SMB2CreateDisposition disposition)
            throws IOException {
        safe(path);
        return share.open(
                raw(path),
                mask,
                EnumSet.noneOf(FileAttributes.class),
                SMB2ShareAccess.ALL,
                disposition,
                EnumSet.of(SMB2CreateOptions.FILE_OPEN_REPARSE_POINT));
    }

    public void download(String path, OutputStream out, Progress progress) throws IOException {
        notLink(path);
        try (DiskEntry item =
                open(path, EnumSet.of(AccessMask.GENERIC_READ), SMB2CreateDisposition.FILE_OPEN)) {
            if (!(item instanceof com.hierynomus.smbj.share.File))
                throw new IOException("not_regular_file");
            try (InputStream in = ((com.hierynomus.smbj.share.File) item).getInputStream()) {
                stream(in, out, progress);
            }
        } catch (RuntimeException e) {
            throw failure(e);
        }
    }

    public void upload(String path, InputStream in, boolean race, Progress progress)
            throws IOException {
        mutable(path);
        try (DiskEntry item =
                open(
                        path,
                        EnumSet.of(AccessMask.GENERIC_WRITE),
                        SMB2CreateDisposition.FILE_CREATE)) {
            try (OutputStream out = ((com.hierynomus.smbj.share.File) item).getOutputStream()) {
                stream(in, out, progress);
            }
            item.flush();
        } catch (RuntimeException e) {
            throw failure(e);
        }
    }

    public void mkdir(String path) throws IOException {
        try {
            mutable(path);
            safe(path);
            absent(path);
            share.mkdir(raw(path));
        } catch (RuntimeException e) {
            throw failure(e);
        }
    }

    public void rename(String from, String to, boolean race) throws IOException {
        mutable(from);
        mutable(to);
        safe(to);
        absent(to);
        try (DiskEntry item =
                open(
                        from,
                        EnumSet.of(AccessMask.DELETE, AccessMask.GENERIC_READ),
                        SMB2CreateDisposition.FILE_OPEN)) {
            item.rename(raw(to), false);
        } catch (RuntimeException e) {
            throw failure(e);
        }
    }

    public void delete(String path, boolean directory) throws IOException {
        mutable(path);
        try (DiskEntry entry =
                open(
                        path,
                        EnumSet.of(AccessMask.DELETE, AccessMask.FILE_READ_ATTRIBUTES),
                        SMB2CreateDisposition.FILE_OPEN)) {
            if (reparse(entry.getFileInformation().getBasicInformation().getFileAttributes()))
                throw new IOException("link_not_followed");
            entry
                    .deleteOnClose(); // The server refuses nonempty directories; recursion belongs
                                      // to RemoteTransfers.
        } catch (RuntimeException e) {
            throw failure(e);
        }
    }

    public boolean exclusivePublish() {
        return true;
    }

    public String status() {
        return connection == null
                ? "Samba"
                : connection.getNegotiatedProtocol().getDialect().toString();
    }

    public void close() {
        try {
            if (connection != null) connection.close(true);
        } catch (Exception ignored) {
        }
        if (client != null) client.close();
    }
}
