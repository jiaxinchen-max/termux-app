package com.termux.ui.ide;

import java.io.File;
import java.util.Properties;
import org.junit.Test;
import static org.junit.Assert.*;

public class IdeLinuxTargetRefreshTest {
    private final File project=new File("/projects/Example");
    private Properties task() {
        Properties p=new Properties();p.setProperty("id","job-1");p.setProperty("project","Example");
        p.setProperty("operation","linux");p.setProperty("state","needs-target");p.setProperty("finished","123");
        p.setProperty("linuxConfigureResult","succeeded");return p;
    }
    @Test public void completedFastTaskRefreshesOnceWithoutObservingRunning() {
        IdeLinuxTargetRefresh refresh=new IdeLinuxTargetRefresh();Properties p=task();
        assertTrue(refresh.claim(project,p,true));assertFalse(refresh.claim(project,p,true));
        p.setProperty("id","job-2");assertTrue(refresh.claim(project,p,true));
    }
    @Test public void hiddenPaneDefersReceiptUntilShownAndRecreationReadsItAgain() {
        IdeLinuxTargetRefresh refresh=new IdeLinuxTargetRefresh();Properties p=task();
        assertFalse(refresh.claim(project,p,false));assertTrue(refresh.claim(project,p,true));
        assertTrue(new IdeLinuxTargetRefresh().claim(project,p,true));
    }
    @Test public void otherProjectsActiveTasksAndFailedConfigurationsNeverRefresh() {
        Properties p=task();IdeLinuxTargetRefresh refresh=new IdeLinuxTargetRefresh();
        assertFalse(refresh.claim(new File("/projects/Other"),p,true));
        p.setProperty("state","running");assertFalse(refresh.claim(project,p,true));
        p.setProperty("state","failed");p.setProperty("linuxConfigureResult","not_started");assertFalse(refresh.claim(project,p,true));
        p.setProperty("linuxConfigureResult","succeeded");assertTrue(refresh.claim(project,p,true));
    }
    @Test public void switchingProjectResetsOnlyThePresentationReceipt() {
        Properties p=task();IdeLinuxTargetRefresh refresh=new IdeLinuxTargetRefresh();
        assertTrue(refresh.claim(project,p,true));assertFalse(refresh.claim(null,p,true));
        assertTrue(refresh.claim(project,p,true));assertEquals("job-1",p.getProperty("id"));
    }
}
