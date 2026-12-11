package com.termux.ui.ide;

import java.io.File;
import java.util.Arrays;
import java.util.Random;
import org.json.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28)
public class IdePracticeHistoryTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private IdeWorkspace workspace;
    private File project;
    @Before public void setup() throws Exception {
        workspace = new IdeWorkspace(temporary.newFolder()); project = workspace.project("Practice"); project.mkdir();
        workspace.write(new File(project, IdeAlgorithmTemplate.MARKER), "{\"version\":2,\"language\":\"java\"}");
        JSONArray catalog = new JSONArray();
        for (int id : new int[]{1, 2, 3}) {
            catalog.put(new JSONObject().put("id",id).put("title","Problem "+id).put("slug","problem-"+id));
            workspace.write(new File(project,String.format("problems/%04d-problem-%d.md",id,id)),"Problem");
        }
        workspace.write(new File(project,"practice/problems.json"),catalog.toString());
    }
    private JSONObject result(int id, boolean accepted, long time) throws Exception {
        return new JSONObject().put("problem",id).put("language","java").put("timestamp",time)
            .put("passed",accepted?8:3).put("total",8).put("status",accepted?"accepted":"failed");
    }
    private void event(int id, boolean accepted, int order) throws Exception {
        String attempt=String.format("%032x",order);
        JSONObject value=result(id,accepted,100).put("version",1).put("attempt",attempt).put("finishedNs",order);
        workspace.write(new File(project,String.format(".practice/history/p%04d/%s.json",id,attempt)),value.toString());
    }
    @Test public void countsSuccessRoundsAndDoesNotForgetAcceptanceAfterLaterFailure() throws Exception {
        boolean[] accepted={false,false,true,false,true,false};
        for(int i=0;i<accepted.length;i++)event(1,accepted[i],i+1);
        // A stale latest report must not add another attempt.
        workspace.write(new File(project,".practice/results/p0001.json"),result(1,true,50).toString());
        IdePracticeHistory history=IdePracticeHistory.read(project);
        IdePracticeHistory.Problem p=history.problems.get(0);
        assertTrue(p.solved());assertEquals(6,p.attempts);assertEquals(4,p.failures);
        assertEquals(Arrays.asList(3,2),p.successAttempts);assertEquals(1,p.pendingAttempts);
        assertEquals(37.5,p.lastPassRate,0);assertEquals(1,history.solved);
        assertEquals(2,history.unsolved().size());
        for(int i=0;i<100;i++)assertNotEquals(1,history.draw(new Random(i)).id);
        assertEquals(6,IdePracticeHistory.read(project).attempts);
    }
    @Test public void freshAndExhaustedPoolsAndTheLastUnsolvedProblem() throws Exception {
        assertEquals(3,IdePracticeHistory.read(project).unsolved().size());
        event(1,true,1);event(2,true,2);
        for(int i=0;i<100;i++)assertEquals(3,IdePracticeHistory.read(project).draw(new Random(i)).id);
        event(3,true,3);
        assertNull(IdePracticeHistory.read(project).draw(new Random()));
    }
    @Test public void restoresOnlyKnownLegacyResultAndKeepsProjectsIndependent() throws Exception {
        workspace.write(new File(project,".practice/results/p0002.json"),result(2,true,5).toString());
        IdePracticeHistory.Problem p=IdePracticeHistory.read(project).problems.get(1);
        assertTrue(p.imported);assertTrue(p.solved());assertEquals(1,p.attempts);
        assertEquals(Arrays.asList(1),p.successAttempts);
        workspace.write(new File(project,".practice/history/p0001/.unfinished"),"{");
        assertEquals(1,IdePracticeHistory.read(project).attempts);
        event(1,false,1);assertEquals(1,IdePracticeHistory.read(project).solved);
    }
    @Test public void rejectsMismatchedOrCorruptHistoryInsteadOfRedrawingSolvedProblems() throws Exception {
        String attempt=String.format("%032x",1);
        workspace.write(new File(project,".practice/history/p0001/"+attempt+".json"),
            result(2,true,1).put("version",1).put("attempt",attempt).toString());
        assertThrows(java.io.IOException.class,()->IdePracticeHistory.read(project));
    }
}
