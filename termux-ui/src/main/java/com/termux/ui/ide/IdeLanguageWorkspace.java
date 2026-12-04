package com.termux.ui.ide;

import java.io.File;
import org.json.JSONObject;

/** IO-only bridge from successful Gradle syncs to project indexing and future language consumers. */
public final class IdeLanguageWorkspace {
    private IdeLanguageWorkspace() { }
    public static IdeProjectIndex index(File filesDirectory, File project, String toolchain) throws Exception {
        IdeProjectModelStore store = new IdeProjectModelStore(filesDirectory);
        JSONObject model = store.readForLanguage(project, toolchain);
        IdeProjectIndex result = IdeProjectIndex.build(new IdeModuleContexts(model));
        // A concurrent sync/configuration edit must not expose an index for a superseded model.
        JSONObject current = store.readForLanguage(project, toolchain);
        if (current.getLong("syncedAt") != model.getLong("syncedAt"))
            throw new IdeProjectModelStore.StaleModelException();
        return result;
    }
}
