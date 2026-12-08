package com.termux.ui.activity;

import android.content.Context;
import android.content.Intent;

/** Owns an open project and its editor, tools and terminal sessions. */
public final class IdeWorkspaceActivity extends IdeActivity {
    static final String EXTRA_PROJECT = "ide.workspace.project";

    static Intent open(Context context, String project) {
        return new Intent(context, IdeWorkspaceActivity.class).putExtra(EXTRA_PROJECT, project)
            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    }

    @Override protected boolean isProjectActivity() { return true; }
}
