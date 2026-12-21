package com.termux.ui.files.network;

import com.jcraft.jsch.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class SftpFileClient extends ClientSupport {
    private volatile Session session;
    private volatile ChannelSftp channel;
    private String realRoot;

    public void connect(RemoteConnection c, Secrets secret, HostKeyCheck keys) throws IOException {
        config = c;
        c.validate();
        try {
            JSch jsch = new JSch();
            if (c.privateKey)
                jsch.addIdentity(
                        "network-browser",
                        secret.key,
                        null,
                        new String(secret.passphrase).getBytes(StandardCharsets.UTF_8));
            final IOException[] rejected = new IOException[1];
            jsch.setHostKeyRepository(
                    new HostKeyRepository() {
                        public int check(String host, byte[] key) {
                            String encoded = Base64Compat.encode(key);
                            try {
                                keys.verify(
                                        encoded,
                                        "SHA256:"
                                                + Base64Compat.encode(
                                                                java.security.MessageDigest
                                                                        .getInstance("SHA-256")
                                                                        .digest(key))
                                                        .replace("=", ""));
                                return OK;
                            } catch (Exception e) {
                                rejected[0] = failure(e);
                                return NOT_INCLUDED;
                            }
                        }

                        public void add(HostKey key, UserInfo user) {}

                        public void remove(String h, String t) {}

                        public void remove(String h, String t, byte[] k) {}

                        public String getKnownHostsRepositoryID() {
                            return "network-browser-pinned";
                        }

                        public HostKey[] getHostKey() {
                            return new HostKey[0];
                        }

                        public HostKey[] getHostKey(String h, String t) {
                            return new HostKey[0];
                        }
                    });
            session = jsch.getSession(c.user, c.host, c.port);
            session.setPassword(new String(secret.password));
            session.setConfig("StrictHostKeyChecking", "yes");
            session.setConfig(
                    "PreferredAuthentications",
                    c.privateKey ? "publickey" : "password,keyboard-interactive");
            session.setUserInfo(
                    new UserInfo() {
                        public String getPassphrase() {
                            return null;
                        }

                        public String getPassword() {
                            return new String(secret.password);
                        }

                        public boolean promptPassword(String m) {
                            return true;
                        }

                        public boolean promptPassphrase(String m) {
                            return false;
                        }

                        public boolean promptYesNo(String m) {
                            return false;
                        }

                        public void showMessage(String m) {}
                    });
            session.setTimeout(30000);
            try {
                session.connect(20000);
            } catch (JSchException e) {
                if (rejected[0] != null) throw rejected[0];
                throw e;
            }
            channel = (ChannelSftp) session.openChannel("sftp");
            channel.connect(20000);
            realRoot = RemotePath.normalize(channel.realpath(c.root));
            if (!channel.lstat(c.root).isDir()) throw new IOException("not_directory");
        } catch (JSchException | SftpException e) {
            close();
            throw failure(e);
        } catch (IOException e) {
            close();
            throw e;
        }
    }

    private String safe(String path) throws IOException, SftpException {
        String p = checked(path);
        // Every ancestor is checked so a link returned by a server cannot escape the configured
        // root.
        String at = config.root;
        if (!RemotePath.normalize(channel.realpath(at)).equals(realRoot))
            throw new IOException("root_changed");
        String suffix = p.substring(config.root.equals("/") ? 1 : config.root.length());
        for (String part : suffix.split("/"))
            if (!part.isEmpty()) {
                at = RemotePath.child(at, part);
                try {
                    if (channel.lstat(at).isLink()) throw new IOException("link_not_followed");
                } catch (SftpException e) {
                    if (e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE && at.equals(p)) break;
                    throw e;
                }
            }
        return p;
    }

    private RemoteEntry entry(String path, SftpATTRS a) throws IOException {
        return new RemoteEntry(
                RemotePath.parent(path),
                RemotePath.basename(path),
                a.isDir(),
                a.isLink(),
                a.getSize(),
                (a.getMTime() & 0xffffffffL) * 1000L);
    }

    public List<RemoteEntry> list(String path) throws IOException {
        try {
            String p = safe(path);
            List<RemoteEntry> out = new ArrayList<>();
            for (Object o : channel.ls(p)) {
                ChannelSftp.LsEntry e = (ChannelSftp.LsEntry) o;
                if (e.getFilename().equals(".") || e.getFilename().equals("..")) continue;
                SftpATTRS a = e.getAttrs();
                out.add(
                        new RemoteEntry(
                                p,
                                e.getFilename(),
                                a.isDir(),
                                a.isLink(),
                                a.getSize(),
                                (a.getMTime() & 0xffffffffL) * 1000L));
            }
            return out;
        } catch (SftpException e) {
            throw failure(e);
        }
    }

    public RemoteEntry stat(String path) throws IOException {
        try {
            String p = checked(path);
            safe(
                    RemotePath.parent(p).equals(config.root) || p.equals(config.root)
                            ? config.root
                            : RemotePath.parent(p));
            return p.equals(config.root) ? RemoteEntry.root(p) : entry(p, channel.lstat(p));
        } catch (SftpException e) {
            if (e.id == ChannelSftp.SSH_FX_NO_SUCH_FILE) return null;
            throw failure(e);
        }
    }

    public void download(String path, OutputStream out, Progress progress) throws IOException {
        try {
            notLink(path);
            try (InputStream in = channel.get(safe(path))) {
                stream(in, out, progress);
            }
        } catch (SftpException e) {
            throw failure(e);
        }
    }

    public void upload(String path, InputStream in, boolean allowRace, Progress progress)
            throws IOException {
        if (!allowRace) throw new IOException("publish_confirmation_required");
        try {
            String p = safe(mutable(path));
            absent(p);
            try (OutputStream out = channel.put(p)) {
                stream(in, out, progress);
            }
        } catch (SftpException e) {
            throw failure(e);
        }
    }

    public void mkdir(String path) throws IOException {
        try {
            String p = safe(mutable(path));
            absent(p);
            channel.mkdir(p);
        } catch (SftpException e) {
            throw failure(e);
        }
    }

    public void rename(String from, String to, boolean allowRace) throws IOException {
        if (!allowRace) throw new IOException("publish_confirmation_required");
        try {
            String a = safe(mutable(from)), b = safe(mutable(to));
            absent(b);
            channel.rename(a, b);
        } catch (SftpException e) {
            throw failure(e);
        }
    }

    public void delete(String path, boolean directory) throws IOException {
        try {
            String p = safe(mutable(path));
            if (directory) channel.rmdir(p);
            else channel.rm(p);
        } catch (SftpException e) {
            throw failure(e);
        }
    }

    public boolean exclusivePublish() {
        return false;
    }

    public String status() {
        return "SFTP";
    }

    public void close() {
        ChannelSftp ch = channel;
        if (ch != null) ch.disconnect();
        Session s = session;
        if (s != null) s.disconnect();
    }
}
