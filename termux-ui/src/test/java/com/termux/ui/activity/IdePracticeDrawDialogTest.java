package com.termux.ui.activity;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import com.termux.ui.R;
import com.termux.ui.ide.*;
import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.json.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=28) @LooperMode(LooperMode.Mode.PAUSED)
public class IdePracticeDrawDialogTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private ActivityController<Activity> host;
    private IdePracticeDrawDialog dialog;
    private List<IdePracticeHistory.Problem> candidates;
    private final List<Integer> picked=new ArrayList<>(),opened=new ArrayList<>();
    @Before public void setup() throws Exception {
        host=Robolectric.buildActivity(Activity.class);
        // Install the plain test window before applying the real dialog theme.
        host.get().setTheme(android.R.style.Theme_Material_Light_NoActionBar);
        host.setup().visible();
        host.get().setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        IdeWorkspace workspace=new IdeWorkspace(temporary.newFolder());File root=workspace.project("Draw");root.mkdir();
        workspace.write(new File(root,IdeAlgorithmTemplate.MARKER),"{\"version\":2,\"language\":\"cpp\"}");
        JSONArray catalog=new JSONArray();
        for(int id:new int[]{1,3})catalog.put(new JSONObject().put("id",id).put("title","Problem "+id).put("slug","problem-"+id));
        workspace.write(new File(root,"practice/problems.json"),catalog.toString());
        workspace.write(new File(root,".practice/results/p0001.json"),new JSONObject().put("problem",1).put("language","cpp")
            .put("timestamp",1).put("passed",8).put("total",8).put("status","accepted").toString());
        candidates=IdePracticeHistory.read(root).unsolved();assertEquals(1,candidates.size());assertEquals(3,candidates.get(0).id);
    }
    @After public void close(){if(dialog!=null)dialog.dismiss();host.close();}
    private void show() {
        dialog=new IdePracticeDrawDialog(host.get(),candidates,0,p->picked.add(p.id),p->opened.add(p.id));dialog.show();
    }
    @Test public void revealsOnlyTheUnsolvedWinnerAndWaitsForExplicitStart() {
        show(); Button start=dialog.findViewById(R.id.ide_practice_draw_start);
        assertFalse(start.isEnabled());assertEquals(android.view.View.GONE,start.getVisibility());
        assertTrue(picked.isEmpty());assertTrue(opened.isEmpty());
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
        assertEquals(java.util.Arrays.asList(3),picked);assertTrue(opened.isEmpty());assertTrue(start.isEnabled());assertEquals(android.view.View.VISIBLE,start.getVisibility());
        assertEquals(3,((TextView)dialog.findViewById(R.id.ide_practice_draw_result)).getTag());
        start.performClick();start.performClick();assertEquals(java.util.Arrays.asList(3),opened);assertFalse(dialog.isShowing());
    }
    @Test public void dismissalBeforeTheFirstFrameDoesNotSelectOrOpenLater() {
        show();dialog.cancel();
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
        assertTrue(picked.isEmpty());assertTrue(opened.isEmpty());assertFalse(dialog.isShowing());
    }
    @Test public void clickingBrainRedrawsAndStartsOnlyTheLatestUnsolvedWinner() throws Exception {
        IdeWorkspace workspace=new IdeWorkspace(temporary.newFolder());File root=workspace.project("Redraw");assertTrue(root.mkdir());
        workspace.write(new File(root,IdeAlgorithmTemplate.MARKER),"{\"version\":2,\"language\":\"cpp\"}");
        JSONArray catalog=new JSONArray();
        for(int id:new int[]{3,5})catalog.put(new JSONObject().put("id",id).put("title","Problem "+id).put("slug","problem-"+id));
        workspace.write(new File(root,"practice/problems.json"),catalog.toString());
        candidates=IdePracticeHistory.read(root).unsolved();show();
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
        assertEquals(java.util.Arrays.asList(3),picked);
        View brain=dialog.findViewById(R.id.ide_practice_brain);assertTrue(brain.performClick());
        Button start=dialog.findViewById(R.id.ide_practice_draw_start);
        TextView result=dialog.findViewById(R.id.ide_practice_draw_result);
        assertFalse(start.isEnabled());assertEquals(View.GONE,start.getVisibility());
        assertEquals(View.GONE,result.getVisibility());assertNull(result.getTag());
        start.performClick();assertTrue(opened.isEmpty());
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
        assertEquals(java.util.Arrays.asList(3,5),picked);assertEquals(5,result.getTag());
        start.performClick();assertEquals(java.util.Arrays.asList(5),opened);
    }
    @Test public void singleCandidateCanRestartBeforeFirstFrameAndDismissWithoutLateSelection() {
        show();
        assertTrue(picked.isEmpty());
        View brain=dialog.findViewById(R.id.ide_practice_brain);brain.performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
        assertEquals(java.util.Arrays.asList(3),picked);
        brain.performClick();dialog.dismiss();
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(4));
        assertEquals(java.util.Arrays.asList(3),picked);assertTrue(opened.isEmpty());
    }
}
