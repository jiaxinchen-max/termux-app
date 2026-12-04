package com.termux.ui.ide;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/** Recent-project registration is independent of the files retained in the workspace. */
public final class IdeRecentProjects {
    public interface Guard { void check() throws IOException; }
    private static final String PREFERENCES = "termux_ide_recent_projects";
    private static final String REMOVED = "removed:";
    private final IdeWorkspace workspace;
    private final SharedPreferences preferences;

    public IdeRecentProjects(Context context, IdeWorkspace workspace) {
        this.workspace = workspace;
        preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }

    /** The chooser includes removed directories so they can be reopened without copying. */
    public List<File> projects(boolean includeRemoved) throws IOException {
        List<File> projects = workspace.projects();
        Map<String, ?> state = preferences.getAll();
        projects.removeIf(project -> !includeRemoved && Boolean.TRUE.equals(state.get(REMOVED + project.getPath())));
        // Stable sort retains creation order for directories that have never been opened.
        projects.sort((a, b) -> Long.compare(openedAt(state, b), openedAt(state, a)));
        return projects;
    }

    private static long openedAt(Map<String, ?> state, File project) {
        Object value = state.get(project.getPath());
        return value instanceof Long ? (Long) value : 0;
    }

    public void opened(File project) throws IOException {
        File target = checkedProject(project);
        preferences.edit().remove(REMOVED + target.getPath())
            .putLong(target.getPath(), System.currentTimeMillis()).apply();
    }

    public void remove(File project) throws IOException {
        File target = checkedProject(project);
        preferences.edit().remove(target.getPath()).putBoolean(REMOVED + target.getPath(), true).apply();
    }

    public void delete(File project, Guard guard) throws IOException {
        File target = checkedProject(project);
        guard.check();
        workspace.deleteProject(target);
        preferences.edit().remove(target.getPath()).remove(REMOVED + target.getPath()).apply();
    }

    private File checkedProject(File project) throws IOException {
        File target = workspace.checked(project);
        if (!target.equals(project.getAbsoluteFile()) || !workspace.root.equals(target.getParentFile())
                || target.getName().startsWith(".") || !target.isDirectory())
            throw new IOException("Not a workspace project");
        return target;
    }
}
