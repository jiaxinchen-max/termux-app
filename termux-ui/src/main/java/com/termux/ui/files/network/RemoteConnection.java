package com.termux.ui.files.network;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.Charset;
import java.util.UUID;

/** Only non-sensitive metadata belongs here. Authentication material lives in SecretStore. */
public final class RemoteConnection {
    public enum Protocol {
        SFTP(22, "SFTP"),
        FTP(21, "FTP"),
        SMB(445, "Samba");
        public final int port;
        public final String title;

        Protocol(int port, String title) {
            this.port = port;
            this.title = title;
        }
    }

    public String id = UUID.randomUUID().toString();
    public Protocol protocol = Protocol.SFTP;
    public String label = "",
            host = "",
            user = "",
            root = "/",
            share = "",
            domain = "",
            charset = "UTF-8";
    public int port = 22;
    public boolean anonymous, privateKey, remember;
    public String hostKey = "";

    public void validate() throws IOException {
        try {
            UUID.fromString(id);
        } catch (RuntimeException e) {
            throw new IOException("invalid_id");
        }
        if (host.trim().isEmpty() || !host.equals(host.trim()) || port < 1 || port > 65535)
            throw new IOException("invalid_host_port");
        for (int i = 0; i < host.length(); i++)
            if (Character.isWhitespace(host.charAt(i))
                    || Character.isISOControl(host.charAt(i))
                    || "/\\@?#".indexOf(host.charAt(i)) >= 0)
                throw new IOException("invalid_host_port");
        if (user.indexOf('\n') >= 0 || user.indexOf('\r') >= 0)
            throw new IOException("invalid_user");
        root = RemotePath.normalize(root);
        if (protocol == Protocol.SMB) {
            RemotePath.name(share);
            if (share.indexOf(':') >= 0) throw new IOException("invalid_share");
        }
        if (protocol == Protocol.FTP) {
            try {
                Charset.forName(charset);
            } catch (RuntimeException e) {
                throw new IOException("invalid_charset");
            }
        }
    }

    public String address() {
        return host + ":" + port + (protocol == Protocol.SMB ? "/" + share : "");
    }

    public JSONObject json() throws JSONException {
        return new JSONObject()
                .put("id", id)
                .put("protocol", protocol.name())
                .put("label", label)
                .put("host", host)
                .put("port", port)
                .put("user", user)
                .put("root", root)
                .put("share", share)
                .put("domain", domain)
                .put("charset", charset)
                .put("anonymous", anonymous)
                .put("privateKey", privateKey)
                .put("remember", remember)
                .put("hostKey", hostKey);
    }

    public static RemoteConnection from(JSONObject j) throws JSONException, IOException {
        RemoteConnection c = new RemoteConnection();
        c.id = j.getString("id");
        try {
            c.protocol = Protocol.valueOf(j.getString("protocol"));
        } catch (RuntimeException e) {
            throw new IOException("invalid_protocol");
        }
        c.label = j.optString("label");
        c.host = j.getString("host");
        c.port = j.getInt("port");
        c.user = j.optString("user");
        c.root = j.optString("root", "/");
        c.share = j.optString("share");
        c.domain = j.optString("domain");
        c.charset = j.optString("charset", "UTF-8");
        c.anonymous = j.optBoolean("anonymous");
        c.privateKey = j.optBoolean("privateKey");
        c.remember = j.optBoolean("remember");
        c.hostKey = j.optString("hostKey");
        c.validate();
        return c;
    }

    public RemoteConnection copy() throws IOException {
        try {
            return from(json());
        } catch (JSONException e) {
            throw new IOException("invalid_connection", e);
        }
    }
}
