package com.termux.ui.ide;

import java.io.File;
import java.util.Properties;

/** Refreshes a visible project's targets once for each completed configuration receipt. */
public final class IdeLinuxTargetRefresh {
    private String projectPath, receipt;

    public boolean claim(File project, Properties task, boolean visible) {
        String path = project == null ? null : project.getPath();
        if (!java.util.Objects.equals(projectPath, path)) { projectPath = path; receipt = null; }
        if (!visible || project == null || IdeJobStore.active(task)
                || !"linux".equals(task.getProperty("operation"))
                || !project.getName().equals(task.getProperty("project"))
                || !"succeeded".equals(task.getProperty("linuxConfigureResult"))
                || !task.containsKey("id") || !task.containsKey("finished")) return false;
        String next = task.getProperty("id") + ":" + task.getProperty("finished");
        if (next.equals(receipt)) return false;
        receipt = next; return true;
    }
}
