package com.termux.app;

import android.content.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.ide.*;
import com.termux.ui.platform.IdePreference;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Explicit opt-in public HTTPS check; normal test runs use the deterministic loopback fixture. */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 26)
public class IdeGitHttpsTest {
    @Test(timeout = 180000) public void nativeServiceClonesPublicHttpsWithSystemDnsAndTlsVerification() throws Exception {
        String remote = InstrumentationRegistry.getArguments().getString("gitHttpsRemote"); Assume.assumeNotNull(remote);
        assertTrue(remote.startsWith("https://"));
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        boolean enabled = IdePreference.isEnabled(context); IdePreference.setEnabled(context, true);
        IdeWorkspace workspace = new IdeWorkspace(new File(context.getFilesDir(), "home/projects"));
        String name = "ui-git-https-" + UUID.randomUUID(); File project = workspace.project(name); IdeJobStore jobs = new IdeJobStore(context);
        try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(context, IdeActivity.class))) {
            String previous = jobs.read().getProperty("id"); IdeBuildService.cloneProject(context, name, remote);
            Properties result = IdeGitCloneUiTest.awaitJob(jobs, previous, false);
            assertEquals(result + "\n" + jobs.log(result), "succeeded", result.getProperty("state"));
            String text = new String(Files.readAllBytes(new File(project, "README").toPath()), StandardCharsets.UTF_8);
            assertTrue(text, text.contains("Hello World")); IdeGitCloneUiTest.assertClean(workspace, jobs, result);
        } finally { IdeGitCloneUiTest.cancel(jobs, context); IdePreference.setEnabled(context, enabled); if (project.exists()) workspace.deleteProject(project); }
    }
}
