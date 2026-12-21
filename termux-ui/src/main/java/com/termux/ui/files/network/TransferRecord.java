package com.termux.ui.files.network;

import org.json.*;

/** Persisted status contains no connection URLs or authentication material. */
public final class TransferRecord {
    public String id, connectionId, action, state = "QUEUED", message = "";
    public long bytes, updated = System.currentTimeMillis();
    public int completed, total;
    public String localDirectory = "", destination = "", partialPath = "";
    public java.util.List<String> sources = new java.util.ArrayList<>();

    public TransferRecord() {}

    public TransferRecord(TransferJob job) {
        id = job.id;
        connectionId = job.connection.id;
        action = job.action.name();
        total = Math.max(1, job.sources.size());
        destination = job.destination;
        sources = new java.util.ArrayList<>(job.sources);
        if (job.action == TransferJob.Action.DOWNLOAD) localDirectory = job.destination;
    }

    public boolean active() {
        return state.equals("QUEUED") || state.equals("CONNECTING") || state.equals("RUNNING");
    }

    public JSONObject json() throws JSONException {
        return new JSONObject()
                .put("id", id)
                .put("connectionId", connectionId)
                .put("action", action)
                .put("state", state)
                .put("message", message)
                .put("bytes", bytes)
                .put("updated", updated)
                .put("completed", completed)
                .put("total", total)
                .put("localDirectory", localDirectory)
                .put("destination", destination)
                .put("sources", new JSONArray(sources))
                .put("partialPath", partialPath);
    }

    public static TransferRecord from(JSONObject j) throws JSONException {
        TransferRecord r = new TransferRecord();
        r.id = j.getString("id");
        r.connectionId = j.getString("connectionId");
        r.action = j.getString("action");
        r.state = j.getString("state");
        r.message = j.optString("message");
        r.bytes = j.optLong("bytes");
        r.updated = j.optLong("updated");
        r.completed = j.optInt("completed");
        r.total = j.optInt("total");
        r.localDirectory = j.optString("localDirectory");
        r.destination = j.optString("destination");
        r.partialPath = j.optString("partialPath");
        JSONArray a = j.optJSONArray("sources");
        if (a != null) for (int i = 0; i < a.length(); i++) r.sources.add(a.getString(i));
        return r;
    }
}
