package com.termux.ui.files.network;

import org.apache.commons.net.ftp.*;

import java.io.*;
import java.time.Duration;
import java.util.*;

/** Passive FTP. Completion reply, not EOF alone, determines successful transfer. */
public final class FtpFileClient extends ClientSupport {
    private final FTPClient ftp = new FTPClient();

    public void connect(RemoteConnection c, Secrets secret, HostKeyCheck keys) throws IOException {
        config = c;
        c.validate();
        try {
            ftp.setControlEncoding(c.charset);
            ftp.setConnectTimeout(20000);
            ftp.setDefaultTimeout(30000);
            ftp.setDataTimeout(Duration.ofSeconds(30));
            ftp.setListHiddenFiles(true);
            ftp.connect(c.host, c.port);
            if (!FTPReply.isPositiveCompletion(ftp.getReplyCode())
                    || !ftp.login(
                            c.anonymous ? "anonymous" : c.user,
                            c.anonymous ? "anonymous@" : new String(secret.password)))
                throw new IOException("authentication_failed");
            ftp.enterLocalPassiveMode();
            ftp.setUseEPSVwithIPv4(true);
            if (!ftp.setFileType(FTP.BINARY_FILE_TYPE)) throw new IOException("binary_mode_failed");
            if (!ftp.changeWorkingDirectory(c.root)) throw new IOException("directory_unavailable");
            // Pin the effective root as reported by the server. Never CWD outside this boundary.
            String actual = ftp.printWorkingDirectory();
            if (actual == null) throw new IOException("directory_unavailable");
            realRoot = RemotePath.normalize(actual);
        } catch (IOException e) {
            close();
            throw e;
        }
    }

    private String realRoot;

    private void enter(String path) throws IOException {
        String p = checked(path);
        if (!ftp.changeWorkingDirectory(config.root))
            throw new IOException("directory_unavailable");
        if (!realRoot.equals(ftp.printWorkingDirectory())) throw new IOException("root_changed");
        String at = config.root;
        for (String part :
                p.substring(config.root.equals("/") ? 1 : config.root.length()).split("/"))
            if (!part.isEmpty()) {
                RemoteEntry item = find(at, part);
                if (item == null || !item.directory || item.link)
                    throw new IOException("directory_unavailable_or_link");
                if (!ftp.changeWorkingDirectory(part))
                    throw new IOException("directory_unavailable");
                at = RemotePath.child(at, part);
                String pwd = ftp.printWorkingDirectory();
                if (pwd == null || !RemotePath.within(realRoot, RemotePath.normalize(pwd)))
                    throw new IOException("outside_root");
            }
    }

    private List<RemoteEntry> listing(String path) throws IOException {
        FTPFile[] files;
        // A failed listing is never interpreted as an empty directory.
        if (ftp.hasFeature("MLST")) files = ftp.mlistDir();
        else files = ftp.listFiles();
        if (!FTPReply.isPositiveCompletion(ftp.getReplyCode()))
            throw new IOException("directory_unavailable");
        List<RemoteEntry> out = new ArrayList<>();
        for (FTPFile f : files) {
            String n = f.getName();
            if (n.equals(".") || n.equals("..")) continue;
            out.add(
                    new RemoteEntry(
                            path,
                            n,
                            f.isDirectory(),
                            f.isSymbolicLink() || f.isUnknown(),
                            f.isFile() ? f.getSize() : -1,
                            f.getTimestamp() == null ? -1 : f.getTimestamp().getTimeInMillis()));
        }
        return out;
    }

    private RemoteEntry find(String parent, String name) throws IOException {
        for (RemoteEntry e : listing(parent)) if (e.name.equals(name)) return e;
        return null;
    }

    public List<RemoteEntry> list(String path) throws IOException {
        enter(path);
        return listing(path);
    }

    public RemoteEntry stat(String path) throws IOException {
        String p = checked(path);
        if (p.equals(config.root)) {
            enter(p);
            return RemoteEntry.root(p);
        }
        String parent = RemotePath.parent(p);
        enter(parent);
        return find(parent, RemotePath.basename(p));
    }

    public void download(String path, OutputStream out, Progress progress) throws IOException {
        notLink(path);
        enter(RemotePath.parent(path));
        InputStream in = ftp.retrieveFileStream(RemotePath.basename(path));
        if (in == null) throw new IOException("read_failed");
        try (InputStream owned = in) {
            stream(owned, out, progress);
        }
        if (!ftp.completePendingCommand()) throw new IOException("transfer_not_confirmed");
    }

    public void upload(String path, InputStream in, boolean allowRace, Progress progress)
            throws IOException {
        if (!allowRace) throw new IOException("publish_confirmation_required");
        String p = mutable(path);
        absent(p);
        enter(RemotePath.parent(p));
        OutputStream out = ftp.storeFileStream(RemotePath.basename(p));
        if (out == null) throw new IOException("write_failed");
        try (OutputStream owned = out) {
            stream(in, owned, progress);
        }
        if (!ftp.completePendingCommand()) throw new IOException("transfer_not_confirmed");
    }

    public void mkdir(String path) throws IOException {
        String p = mutable(path);
        absent(p);
        enter(RemotePath.parent(p));
        if (!ftp.makeDirectory(RemotePath.basename(p))) throw new IOException("create_failed");
    }

    public void rename(String from, String to, boolean allowRace) throws IOException {
        if (!allowRace) throw new IOException("publish_confirmation_required");
        mutable(from);
        mutable(to);
        notLink(from);
        absent(to);
        enter(RemotePath.parent(to));
        enter(RemotePath.parent(from));
        if (!ftp.rename(from, to)) throw new IOException("rename_failed_result_unknown");
    }

    public void delete(String path, boolean directory) throws IOException {
        mutable(path);
        enter(RemotePath.parent(path));
        if (!(directory
                ? ftp.removeDirectory(RemotePath.basename(path))
                : ftp.deleteFile(RemotePath.basename(path))))
            throw new IOException("delete_failed_result_unknown");
    }

    public boolean exclusivePublish() {
        return false;
    }

    public String status() {
        return "FTP";
    }

    public void close() {
        try {
            if (ftp.isConnected()) ftp.disconnect();
        } catch (IOException ignored) {
        }
    }
}
