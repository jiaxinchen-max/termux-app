package com.termux.ui.ide;

import android.content.Context;
import org.json.JSONObject;

/** Long-running worker owns no editor, Activity or callback. */
public final class IdeNativeCompletionTask implements IdeAutoDiagnostics.Task<JSONObject> {
    private final Context application;
    private final IdeCompletionSnapshot snapshot;
    private final IdeNativeLanguageClient client;
    public IdeNativeCompletionTask(Context context, IdeCompletionSnapshot snapshot) {
        this(context, snapshot, null);
    }
    public IdeNativeCompletionTask(Context context, IdeCompletionSnapshot snapshot, IdeNativeLanguageClient.LanguageSession session) {
        application = context.getApplicationContext(); this.snapshot = snapshot;
        client = new IdeNativeLanguageClient(session);
    }
    @Override public JSONObject run() throws Exception {
        if (IdeJobStore.active(new IdeJobStore(application).read())) throw new java.io.IOException("Build task is active; automatic completion paused");
        IdeDiagnosticsSnapshot sources = snapshot.sources;
        return client.request(application, sources.project, sources.file, sources.text, sources.version,
            snapshot.offset, sources.documents(), snapshot.xml ? "xml-complete" : "complete");
    }
    @Override public void cancel() { client.cancel(); }
    @Override public void supersede() { client.supersede(); }
}
