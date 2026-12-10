package com.termux.ui.ide;

import android.content.Context;
import org.json.JSONObject;

/** Long-running worker owns no editor, Activity or callback. */
public final class IdeNativeCompletionTask implements IdeAutoDiagnostics.Task<JSONObject> {
    private final Context application;
    private final IdeCompletionSnapshot snapshot;
    private final IdeNativeLanguageClient client;
    private final IdeClangdNavigation clangd;
    public IdeNativeCompletionTask(Context context, IdeCompletionSnapshot snapshot) {
        this(context, snapshot, null);
    }
    public IdeNativeCompletionTask(Context context, IdeCompletionSnapshot snapshot, IdeNativeLanguageClient.LanguageSession session) {
        application = context.getApplicationContext(); this.snapshot = snapshot;
        client = snapshot.nativeCode ? null : new IdeNativeLanguageClient(session);
        clangd = snapshot.nativeCode ? new IdeClangdNavigation(session) : null;
    }
    @Override public JSONObject run() throws Exception {
        if (IdeJobStore.active(new IdeJobStore(application).read())) throw new java.io.IOException("Build task is active; automatic completion paused");
        if (clangd != null) return clangd.complete(application, snapshot);
        IdeDiagnosticsSnapshot sources = snapshot.sources;
        return client.request(application, sources.project, sources.file, sources.text, sources.version,
            snapshot.offset, sources.documents(), snapshot.xml ? "xml-complete" : "complete");
    }
    @Override public void cancel() {
        if (clangd != null) clangd.cancel();
        else client.cancel();
    }
    @Override public void supersede() {
        if (clangd != null) clangd.cancel();
        else client.supersede();
    }
}
