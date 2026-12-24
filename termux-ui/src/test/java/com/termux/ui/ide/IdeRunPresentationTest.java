package com.termux.ui.ide;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class IdeRunPresentationTest {
    private Properties task(String state) {
        Properties p = new Properties();
        p.setProperty("id", "job-1"); p.setProperty("operation", "linux"); p.setProperty("project", "Example");
        p.setProperty("linuxRequest", "request-1"); p.setProperty("linuxAction", "run"); p.setProperty("state", state);
        return p;
    }
    private IdeRunPresentation presentation() { return new IdeRunPresentation("Example", "request-1", null, false); }
    @Test public void fastConsoleExitStillRevealsOutputOnceAndManualSwitchRemains() {
        IdeRunPresentation view = presentation(); List<IdeRunPresentation.Destination> shown = new ArrayList<>();
        Properties p = task("running");
        view.observe(p, false, d -> { fail("Build is not a program"); return true; });
        p.setProperty("linuxProgramStarted", "true"); p.setProperty("state", "succeeded");
        for (int i=0;i<4;i++) view.observe(p, false, d -> { shown.add(d); return true; });
        assertEquals(Collections.singletonList(IdeRunPresentation.Destination.PROGRAM), shown);
        IdeRunPresentation restored = new IdeRunPresentation("Example", "request-1", view.job(), view.consumed());
        restored.observe(p, false, d -> { fail("Recreation must not reveal again"); return true; });
    }
    @Test public void pausedHostDefersDebugPresentationUntilForeground() {
        IdeRunPresentation view = presentation(); Properties p = task("running");
        p.setProperty("linuxAction", "debug"); p.setProperty("linuxPhase", "debugging"); p.setProperty("linuxProgramStarted", "true");
        view.observe(p, false, d -> false); assertFalse(view.consumed());
        view.observe(p, false, d -> { assertEquals(IdeRunPresentation.Destination.PROGRAM, d); return true; });
        assertTrue(view.consumed());
    }
    @Test public void failedBuildAndStartupShowLogsWhileNonzeroProgramExitKeepsOutput() {
        for (String state : Arrays.asList("failed", "cancelled", "interrupted")) {
            presentation().observe(task(state), false, d -> { assertEquals(IdeRunPresentation.Destination.FAILURE, d); return true; });
        }
        Properties p=task("failed");p.setProperty("linuxProgramStarted","true");
        presentation().observe(p,false,d->{assertEquals(IdeRunPresentation.Destination.PROGRAM,d);return true;});
    }
    @Test public void graphicsWindowEvidenceAndIdentityAreRequired() {
        IdeRunPresentation view = presentation(); Properties p=task("running");
        p.setProperty("project","Other"); view.observe(p,true,d->{fail();return true;});
        p.setProperty("project","Example");p.setProperty("linuxRequest","other");view.observe(p,true,d->{fail();return true;});
        p.setProperty("linuxRequest","request-1");view.observe(p,false,d->{fail();return true;});
        p.setProperty("id","replacement");view.observe(p,true,d->{fail();return true;});
        p.setProperty("id","job-1");view.observe(p,true,d->{assertEquals(IdeRunPresentation.Destination.PROGRAM,d);return true;});
        assertTrue(view.consumed());
    }
    @Test public void selectionShowsTargetsOnlyAfterCleanupAndForegroundAcceptance() {
        IdeRunPresentation view=presentation();Properties p=task("cleaning");
        view.observe(p,false,d->{fail("Cleanup is not complete");return true;});
        p.setProperty("state","needs-target");
        view.observe(p,false,d->false);assertFalse(view.consumed());
        view.observe(p,false,d->{assertEquals(IdeRunPresentation.Destination.TARGETS,d);return true;});
        assertTrue(view.consumed());
        view.observe(p,false,d->{fail("Never repeatedly switch the user's panel");return true;});
    }
    @Test public void obsoleteSelectionCannotOpenAnotherProjectsPanel() {
        IdeRunPresentation view=presentation();Properties p=task("needs-target");p.setProperty("linuxRequest","old");
        view.observe(p,false,d->{fail();return true;});assertFalse(view.consumed());
        p.setProperty("linuxRequest","request-1");p.setProperty("project","Other");
        view.observe(p,false,d->{fail();return true;});assertFalse(view.consumed());
    }
}
