package com.termux.ui.ide;

import android.content.Context;
import org.json.JSONObject;

/** Native signature request shares the existing serialized, cancellable language transport. */
public final class IdeNativeSignatureTask implements IdeAutoDiagnostics.Task<JSONObject> {
    private final Context application;
    private final IdeSignatureSnapshot snapshot;
    private final IdeNativeLanguageClient client;
    public IdeNativeSignatureTask(Context context, IdeSignatureSnapshot snapshot) {
        this(context, snapshot, null);
    }
    public IdeNativeSignatureTask(Context context, IdeSignatureSnapshot snapshot, IdeNativeLanguageClient.LanguageSession session) {
        application = context.getApplicationContext(); this.snapshot = snapshot;
        client = new IdeNativeLanguageClient(session);
    }
    @Override public JSONObject run() throws Exception {
        if (IdeJobStore.active(new IdeJobStore(application).read())) throw new java.io.IOException("Build task is active; parameter hints paused");
        IdeDiagnosticsSnapshot sources = snapshot.sources;
        return client.request(application, sources.project, sources.file, sources.text, sources.version,
            snapshot.offset, sources.documents(), "signature");
    }
    @Override public void cancel() { client.cancel(); }
}
