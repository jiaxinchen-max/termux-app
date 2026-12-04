package com.termux.ui.ide;

import android.content.Context;
import org.json.JSONObject;

/** Worker-owned native request. Only the application context and immutable sources cross threads. */
public final class IdeJavaDiagnosticsTask implements IdeAutoDiagnostics.Task<JSONObject> {
    private final Context application;
    private final IdeDiagnosticsSnapshot snapshot;
    private final IdeNativeLanguageClient client;
    public IdeJavaDiagnosticsTask(Context context, IdeDiagnosticsSnapshot snapshot) {
        this(context, snapshot, null);
    }
    public IdeJavaDiagnosticsTask(Context context, IdeDiagnosticsSnapshot snapshot, IdeNativeLanguageClient.LanguageSession session) {
        application = context.getApplicationContext(); this.snapshot = snapshot;
        client = new IdeNativeLanguageClient(session);
    }
    @Override public JSONObject run() throws Exception {
        if (IdeJobStore.active(new IdeJobStore(application).read())) throw new java.io.IOException("Build task is active; automatic diagnostics paused");
        return client.request(application, snapshot.project, snapshot.file, snapshot.text, snapshot.version, 0,
            snapshot.documents(), "diagnostics");
    }
    @Override public void cancel() { client.cancel(); }
}
