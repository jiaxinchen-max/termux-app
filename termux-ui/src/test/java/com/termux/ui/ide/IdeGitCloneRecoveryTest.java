package com.termux.ui.ide;

import android.content.Context;
import com.termux.ui.R;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 26)
public class IdeGitCloneRecoveryTest {
    @Test public void interruptedCloneCleanupPreservesAlreadyPublishedProjectAndClearsReceipt() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        IdeGitClone.Plan plan = IdeGitClone.begin(workspace, "Recovered", "https://example.test/repo");
        assertTrue(new File(plan.checkout, ".git").mkdirs());
        Files.write(new File(plan.checkout, ".git/HEAD").toPath(), "ref: refs/heads/main\n".getBytes(StandardCharsets.UTF_8));
        plan.publish(); // Simulate process death after publication but before its terminal receipt.
        IdeJobStore jobs = new IdeJobStore(context); Properties state = new Properties();
        state.setProperty("id", UUID.randomUUID().toString()); state.setProperty("state", "running");
        state.setProperty("operation", "clone"); state.setProperty("cloneStage", plan.staging.getName()); jobs.write(state);
        IdeBuildService.recover(context); assertEquals("interrupted", jobs.read().getProperty("state"));
        assertEquals(plan.staging.getName(), jobs.read().getProperty("cloneCleanup"));
        IdeBuildService.cleanupClone(context); assertFalse(plan.staging.exists()); assertTrue(new File(plan.target, ".git/HEAD").isFile());
        assertFalse(jobs.read().containsKey("cloneCleanup"));
    }
    @Test public void explicitCleanupClearsOldWarningAndRefusesArbitraryPaths() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        IdeGitClone.Plan plan = IdeGitClone.begin(workspace, "Cleanup", "https://example.test/repo");
        IdeJobStore jobs = new IdeJobStore(context); Properties state = new Properties();
        state.setProperty("id", UUID.randomUUID().toString()); state.setProperty("state", "failed");
        state.setProperty("operation", "clone"); state.setProperty("cloneCleanup", plan.staging.getName());
        state.setProperty("message", context.getString(R.string.ide_git_cleanup_needed)); jobs.write(state);
        IdeBuildService.cleanupClone(context); assertFalse(plan.staging.exists()); assertFalse(jobs.read().containsKey("message"));
        File keep = workspace.project("Keep"); assertTrue(keep.mkdir());
        state.setProperty("cloneCleanup", "Keep"); jobs.write(state);
        try { IdeBuildService.cleanupClone(context); fail(); } catch (IOException expected) { }
        assertTrue(keep.isDirectory()); assertEquals("Keep", jobs.read().getProperty("cloneCleanup"));
    }
}
