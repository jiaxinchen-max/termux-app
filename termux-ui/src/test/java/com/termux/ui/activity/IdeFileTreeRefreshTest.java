package com.termux.ui.activity;

import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import com.termux.ui.R;
import com.termux.ui.ide.IdeEditorSession;
import com.termux.ui.ide.IdeWorkspace;
import com.termux.ui.platform.IdePreference;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=30,qualifiers="w800dp-h480dp-land")
@LooperMode(LooperMode.Mode.PAUSED)
public class IdeFileTreeRefreshTest {
    private ActivityController<IdeWorkspaceActivity> host;
    private IdeWorkspaceActivity activity;
    private File project;
    @Before public void setup()throws Exception {
        Context context=RuntimeEnvironment.getApplication();IdePreference.setEnabled(context,true);
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));
        project=workspace.project("RefreshProject");assertTrue(project.mkdir());
        Files.write(new File(project,"old.txt").toPath(),"saved".getBytes(StandardCharsets.UTF_8));
        host=Robolectric.buildActivity(IdeWorkspaceActivity.class,new Intent(context,IdeWorkspaceActivity.class).putExtra(IdeWorkspaceActivity.EXTRA_PROJECT,project.getName()));
        activity=host.setup().visible().get();drain();
    }
    @After public void close(){if(host!=null)host.close();}
    private IdeEditorSession session(){return ReflectionHelpers.getField(activity,"session");}
    private LinearLayout rows(){return ReflectionHelpers.getField(activity,"treeRows");}
    private View row(File file){return rows().findViewWithTag(file.getAbsolutePath());}
    private void invoke(String name){ReflectionHelpers.callInstanceMethod(activity,name);}
    private void layout(){
        View root=activity.findViewById(android.R.id.content);
        root.measure(View.MeasureSpec.makeMeasureSpec(1200,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(720,View.MeasureSpec.EXACTLY));
        root.layout(0,0,1200,720);rows().getViewTreeObserver().dispatchOnGlobalLayout();
    }
    private void drain()throws Exception {
        ExecutorService io=ReflectionHelpers.getField(activity,"io");
        for(int i=0;i<3;i++){io.submit(()->{}).get(5,TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle();layout();}
    }
    private void refresh()throws Exception {assertTrue(activity.findViewById(R.id.ide_tree_refresh).performClick());drain();}
    @Test public void refreshFindsExternalCreationDeletionAndRenameWithoutTouchingDirtyDraft()throws Exception {
        File old=new File(project,"old.txt"),created=new File(project,"new.txt"),renamed=new File(project,"renamed.txt");
        assertNotNull(row(old));IdeEditorSession.Document draft=new IdeEditorSession.Document("unsaved","saved");draft.cursor=3;draft.scroll=17;session().documents.put(old.getPath(),draft);
        Files.write(created.toPath(),"created by AI".getBytes(StandardCharsets.UTF_8));assertTrue(old.renameTo(renamed));
        assertNull(row(created));refresh();assertNotNull(row(created));assertNotNull(row(renamed));assertNull(row(old));
        assertSame(draft,session().documents.get(old.getPath()));assertEquals("unsaved",draft.text);assertTrue(draft.dirty());assertEquals(3,draft.cursor);assertEquals(17,draft.scroll);
        assertTrue(created.delete());refresh();assertNull(row(created));
    }
    @Test public void returningFromToolsRefreshesAndFoldedDirectoriesRemainFolded()throws Exception {
        File folder=new File(project,"folder");assertTrue(folder.mkdir());refresh();assertNotNull(row(folder));
        File child=new File(folder,"ai.txt");Files.write(child.toPath(),new byte[]{1});
        // A tools panel can be open while the model is still running; tree refresh does not depend on it.
        java.lang.reflect.Field pane=IdeActivity.class.getDeclaredField("activePane");pane.setAccessible(true);
        Object agent=java.lang.Enum.valueOf((Class)pane.getType(),"AGENT");pane.set(activity,agent);
        invoke("showFileTree");drain();assertNotNull(row(folder));assertNull(row(child));
        assertFalse(session().expanded.contains(folder.getAbsolutePath()));assertTrue(row(folder).performClick());drain();assertNotNull(row(child));
    }
    @Test public void refreshPreservesLoadedRangeAndVisibleFileAfterInsertionBeforeIt()throws Exception {
        for(int i=0;i<120;i++)Files.write(new File(project,String.format("f%03d.txt",i)).toPath(),new byte[]{1});
        ReflectionHelpers.setField(activity,"treeLimit",1000);refresh();
        ScrollView scroll=activity.findViewById(R.id.ide_file_tree);View anchor=row(new File(project,"f060.txt"));assertNotNull(anchor);scroll.scrollTo(0,anchor.getTop()+7);
        int offset=anchor.getTop()-scroll.getScrollY();assertTrue(scroll.getScrollY()>0);
        Files.write(new File(project,"aaa-inserted.txt").toPath(),new byte[]{1});refresh();
        assertEquals(offset,row(new File(project,"f060.txt")).getTop()-scroll.getScrollY());
        assertEquals(1000,(int)ReflectionHelpers.getField(activity,"treeLimit"));
    }
    @Test public void aSupersededTreeRefreshCannotApplyItsViewportRestore()throws Exception {
        for(int i=0;i<80;i++)Files.write(new File(project,String.format("f%03d.txt",i)).toPath(),new byte[]{1});refresh();
        ScrollView scroll=activity.findViewById(R.id.ide_file_tree);scroll.scrollTo(0,300);
        invoke("refreshFileTree");invoke("refreshFileTree");drain();
        assertNotNull(row(new File(project,"f079.txt")));assertTrue(scroll.getScrollY()>0);
        ReflectionHelpers.setField(activity,"inWorkspace",false);invoke("refreshFileTree");assertNotNull(row(new File(project,"f079.txt")));
    }
}
