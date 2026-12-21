package com.termux.ui.files.network;

import android.content.Context;
import android.util.AtomicFile;

import org.json.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Metadata and host pins are atomic and app-private, independent of IDE Agent configuration. */
public final class ConnectionStore {
    private static final Object LOCK = new Object();
    private final AtomicFile file;

    public ConnectionStore(Context context) {
        file = new AtomicFile(new File(context.getNoBackupFilesDir(), "network-connections.json"));
    }

    public List<RemoteConnection> list() throws IOException {
        synchronized (LOCK) {
            if (!file.getBaseFile().exists()
                    && !new File(file.getBaseFile().getPath() + ".bak").exists())
                return new ArrayList<>();
            try {
                JSONArray array =
                        new JSONArray(new String(file.readFully(), StandardCharsets.UTF_8));
                List<RemoteConnection> out = new ArrayList<>();
                for (int i = 0; i < array.length(); i++)
                    out.add(RemoteConnection.from(array.getJSONObject(i)));
                return out;
            } catch (JSONException e) {
                throw new IOException("connection_config_unreadable", e);
            }
        }
    }

    public RemoteConnection get(String id) throws IOException {
        for (RemoteConnection c : list()) if (c.id.equals(id)) return c;
        throw new IOException("connection_missing");
    }

    public void save(RemoteConnection value) throws IOException {
        synchronized (LOCK) {
            value.validate();
            List<RemoteConnection> all = list();
            all.removeIf(c -> c.id.equals(value.id));
            all.add(value);
            write(all);
        }
    }

    public void delete(String id) throws IOException {
        synchronized (LOCK) {
            List<RemoteConnection> all = list();
            all.removeIf(c -> c.id.equals(id));
            write(all);
        }
    }

    private void write(List<RemoteConnection> all) throws IOException {
        FileOutputStream out = null;
        try {
            JSONArray a = new JSONArray();
            for (RemoteConnection c : all) a.put(c.json());
            out = file.startWrite();
            out.write(a.toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(out);
        } catch (JSONException | IOException e) {
            if (out != null) file.failWrite(out);
            throw new IOException("connection_save_failed", e);
        }
    }
}
