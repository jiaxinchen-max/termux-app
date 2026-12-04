package com.termux.ui.ide;

import java.io.*;

/** Retained IO receipt; no Activity, View or UI Handler is retained by the worker. */
public final class IdeFileMutation {
    public interface Guard { void check() throws IOException; }
    public final IdeFileActions.Plan plan;
    public final File directory;
    public final String newName;
    public volatile boolean done;
    public IdeFileActions.Result result;
    public Exception failure;
    public IdeFileMutation(IdeFileActions.Plan plan, File directory, String newName) {
        this.plan = plan; this.directory = directory; this.newName = newName;
    }
    public void execute(IdeWorkspace workspace, Guard guard) {
        execute(workspace,guard,null);
    }
    public void execute(IdeWorkspace workspace, Guard guard,File filesDirectory) {
        try {
            guard.check();
            if(plan.projectRoot) {
                if(filesDirectory==null||newName==null)throw new IOException("Project rename requires model invalidation");
                result=new IdeProjectModelStore(filesDirectory).renameProject(plan,newName,guard);
            } else result = newName == null ? IdeFileActions.delete(workspace, plan) : IdeFileActions.rename(plan, newName);
        } catch (Exception e) { failure = e; }
        finally { done = true; }
    }
}
