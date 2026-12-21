package com.termux.ui.files.network;

import android.content.Context;
import android.util.AtomicFile;

import org.json.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class TransferStore {
    private static final Object LOCK = new Object();
    private final AtomicFile file;

    public TransferStore(Context context) {
        file = new AtomicFile(new File(context.getNoBackupFilesDir(), "network-transfers.json"));
    }

    public List<TransferRecord> list() throws IOException {
        synchronized (LOCK) {
            List<TransferRecord> records = new ArrayList<>();
            if (!file.getBaseFile().exists()
                    && !new File(file.getBaseFile().getPath() + ".bak").exists()) return records;
            try {
                JSONArray a = new JSONArray(new String(file.readFully(), StandardCharsets.UTF_8));
                for (int i = 0; i < a.length(); i++)
                    records.add(TransferRecord.from(a.getJSONObject(i)));
                return records;
            } catch (JSONException e) {
                throw new IOException("task_history_unreadable", e);
            }
        }
    }

    public void save(TransferRecord record) throws IOException {
        synchronized (LOCK) {
            List<TransferRecord> records = list();
            records.removeIf(r -> r.id.equals(record.id));
            records.add(0, record);
            // Never evict queued/running work when limiting terminal history.
            int terminal = 0;
            Iterator<TransferRecord> it = records.iterator();
            while (it.hasNext()) {
                TransferRecord r = it.next();
                if (!r.active() && ++terminal > 100) it.remove();
            }
            FileOutputStream out = null;
            try {
                JSONArray a = new JSONArray();
                for (TransferRecord r : records) a.put(r.json());
                out = file.startWrite();
                out.write(a.toString().getBytes(StandardCharsets.UTF_8));
                file.finishWrite(out);
            } catch (JSONException | IOException e) {
                if (out != null) file.failWrite(out);
                throw new IOException("task_history_write_failed", e);
            }
        }
    }

    public void recover(Set<String> live) throws IOException {
        synchronized (LOCK) {
            for (TransferRecord r : list())
                if (r.active() && !live.contains(r.id)) {
                    r.state = "INTERRUPTED";
                    r.message = "interrupted_check_target";
                    save(r);
                }
        }
    }

    public boolean active(String connectionId) throws IOException {
        for (TransferRecord r : list())
            if (r.connectionId.equals(connectionId) && r.active()) return true;
        return false;
    }
}
