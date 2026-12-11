package com.termux.ui.activity;

import android.os.Looper;
import android.view.*;
import android.widget.*;
import androidx.appcompat.view.menu.MenuBuilder;
import com.termux.ui.R;
import com.termux.ui.ide.*;
import com.termux.ui.platform.IdePreference;
import io.github.rosemoe.sora.widget.component.EditorTextActionWindow;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;
import static com.termux.ui.activity.IdeWorkspaceToolbar.Action;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30) @LooperMode(LooperMode.Mode.PAUSED)
public class IdeWorkbenchInteractionTest {
    private ActivityController<IdeActivity> host;
    private IdeActivity activity;
    private File project;
    @Before public void setup() throws Exception {
        host=Robolectric.buildActivity(IdeActivity.class);activity=host.get();
        activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);IdePreference.setEnabled(activity,true);
        host.setup().visible();drain();
        IdeWorkspace workspace=ReflectionHelpers.getField(activity,"workspace");project=workspace.project("JavaExample");assertTrue(project.mkdir());
        for(String name:Arrays.asList("gradlew","settings.gradle","build.gradle"))Files.write(new File(project,name).toPath(),new byte[0]);
        Files.write(new File(project,IdeLinuxProject.MARKER).toPath(),"{\"version\":2,\"environment\":\"termux-native\",\"type\":\"java-console\"}".getBytes("UTF-8"));
        ReflectionHelpers.setField(activity,"directory",project);ReflectionHelpers.callInstanceMethod(activity,"showDirectory");drain();
    }
    @After public void finish(){if(host!=null)host.close();}
    private void drain()throws Exception {
        ExecutorService io=ReflectionHelpers.getField(activity,"io");
        for(int i=0;i<3;i++){io.submit(()->{}).get(4,TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle();}
    }
    private void click(Action action){ReflectionHelpers.callInstanceMethod(activity,"runWorkspaceAction",ReflectionHelpers.ClassParameter.from(Action.class,action));}
    private boolean selected(Action action){return ReflectionHelpers.callInstanceMethod(activity,"isWorkspaceActionSelected",ReflectionHelpers.ClassParameter.from(Action.class,action));}
    private View described(View view,String description){
        if(description.contentEquals(view.getContentDescription()==null?"":view.getContentDescription()))return view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){View r=described(((ViewGroup)view).getChildAt(i),description);if(r!=null)return r;}
        return null;
    }
    @Test public void projectTreeToolsExpandCollapseAndRevealCurrentFile() throws Exception {
        File nested = new File(project,"src/main/java"); assertTrue(nested.mkdirs());
        File source = new File(nested,"Example.java"); Files.write(source.toPath(),"class Example {}".getBytes("UTF-8"));
        ReflectionHelpers.callInstanceMethod(activity,"openFile",ReflectionHelpers.ClassParameter.from(File.class,source),
            ReflectionHelpers.ClassParameter.from(String.class,null),ReflectionHelpers.ClassParameter.from(String.class,null));
        drain(); click(Action.FILES); drain();
        LinearLayout rows=ReflectionHelpers.getField(activity,"treeRows");
        assertTrue(activity.findViewById(R.id.ide_tree_locate).isEnabled());
        activity.findViewById(R.id.ide_tree_collapse).performClick(); drain();
        assertEquals(1,rows.getChildCount()); assertNull(rows.findViewWithTag(source.getPath()));
        host.recreate();activity=host.get();drain();rows=ReflectionHelpers.getField(activity,"treeRows");
        assertEquals(1,rows.getChildCount());
        activity.findViewById(R.id.ide_tree_locate).performClick(); drain();
        assertNotNull(rows.findViewWithTag(source.getPath()));
        activity.findViewById(R.id.ide_tree_collapse).performClick(); drain();
        activity.findViewById(R.id.ide_tree_expand).performClick(); drain();
        assertNotNull(rows.findViewWithTag(source.getPath()));
        click(Action.TOOLS); drain();
        assertEquals(View.GONE,activity.findViewById(R.id.ide_project_tree_toolbar).getVisibility());
        click(Action.FILES); drain();
        assertEquals(View.VISIBLE,activity.findViewById(R.id.ide_project_tree_toolbar).getVisibility());
    }
    @Test public void projectTreeExpansionPagesAndLocateLoadsPastFirstPage() throws Exception {
        for(int i=0;i<510;i++) Files.write(new File(project,String.format("item%03d.txt",i)).toPath(),new byte[0]);
        File nested=new File(project,"nested/deeper");assertTrue(nested.mkdirs());
        File deep=new File(nested,"Leaf.java");Files.write(deep.toPath(),"class Leaf {}".getBytes("UTF-8"));
        // Symlinks must neither escape the project nor recurse forever.
        Files.createSymbolicLink(new File(project,"cycle").toPath(),project.toPath());
        Files.createSymbolicLink(new File(project,"outside").toPath(),project.getParentFile().toPath());
        activity.findViewById(R.id.ide_tree_expand).performClick();drain();
        LinearLayout rows=ReflectionHelpers.getField(activity,"treeRows");
        assertNotNull(rows.findViewWithTag(deep.getPath()));
        assertNull(rows.findViewWithTag(new File(project,"outside").getPath()));
        assertEquals(501,rows.getChildCount()); rows.getChildAt(500).performClick();drain();
        assertNotNull(rows.findViewWithTag(new File(project,"item509.txt").getPath()));
        editor("zzCurrent.java");
        activity.findViewById(R.id.ide_tree_collapse).performClick();drain();
        assertEquals(1,rows.getChildCount());
        activity.findViewById(R.id.ide_tree_locate).performClick();drain();
        assertNotNull(rows.findViewWithTag(new File(project,"zzCurrent.java").getPath()));
    }
    @Test public void sideToolsToggleKeepRailAndNeverSubmitRunOrDebug()throws Exception {
        for(Action action:new Action[]{Action.PROJECT_SEARCH,Action.OUTLINE,Action.TOOLS,Action.BUILD,Action.GRADLE_TASKS,Action.DEBUG_PANEL,Action.RUN_PANEL}) {
            click(action);drain();assertTrue(action.name(),selected(action));
            click(action);assertFalse(action.name(),selected(action));
            IdeWorkspaceToolbar rail=ReflectionHelpers.getField(activity,"workspaceToolbar");assertEquals(View.VISIBLE,rail.getVisibility());
            click(action);drain();assertTrue(action.name(),selected(action));
        }
        assertNull(ReflectionHelpers.getField(activity,"linuxRunPanel"));
        assertNull(IdeDebugSession.current());assertNull(new IdeJobStore(activity).read().getProperty("id"));
        TextView empty=ReflectionHelpers.getField(activity,"programEmpty");assertEquals(View.VISIBLE,empty.getVisibility());
        assertNull(described(ReflectionHelpers.getField(activity,"workspaceToolbar"),activity.getString(R.string.ide_linux_stop)));
    }
    @Test public void debugLivesBelowTheCodeAndANewPauseOpensItOnlyOnceAcrossRecreation() throws Exception {
        click(Action.DEBUG_PANEL);drain();
        IdeDebugPanel panel=ReflectionHelpers.getField(activity,"debugPanel");
        IdeLogDock dock=ReflectionHelpers.getField(activity,"logDock");
        assertSame(dock.content,panel.getParent());
        assertNull(ReflectionHelpers.getField(activity,"activePane"));
        click(Action.DEBUG_PANEL);assertEquals(View.GONE,panel.getVisibility());
        IdeDebugSession debug=IdeDebugSession.begin(activity,project,"dock-pause-test",true,IdeDebugSources.capture(project));
        try {
            ReflectionHelpers.callInstanceMethod(debug,"ready");
            stopped(debug,"1");ReflectionHelpers.callInstanceMethod(activity,"refreshDebug");assertTrue(selected(Action.DEBUG_PANEL));
            click(Action.DEBUG_PANEL);ReflectionHelpers.callInstanceMethod(activity,"refreshDebug");assertFalse(selected(Action.DEBUG_PANEL));
            host.recreate();activity=host.get();drain();
            assertSame(debug,IdeDebugSession.current());
            ReflectionHelpers.callInstanceMethod(activity,"refreshDebug");assertFalse(selected(Action.DEBUG_PANEL));
            stopped(debug,"2");ReflectionHelpers.callInstanceMethod(activity,"refreshDebug");assertTrue(selected(Action.DEBUG_PANEL));
            assertNull(new IdeJobStore(activity).read().getProperty("id"));
        } finally { debug.finish(null); }
    }
    private void stopped(IdeDebugSession debug,String pause) {
        ReflectionHelpers.callInstanceMethod(debug,"event",ReflectionHelpers.ClassParameter.from(String.class,"stopped"),
            ReflectionHelpers.ClassParameter.from(List.class,Arrays.asList(pause,"1","missing.java","1","breakpoint")));
    }
    @Test public void topHasExecutionAndJavaSyncWithoutOpenFiles() {
        IdeEditorToolbar top=ReflectionHelpers.getField(activity,"editorToolbar");
        for(int label:new int[]{R.string.ide_linux_run,R.string.ide_debug,R.string.ide_sync_project}) {
            View button=described(top,activity.getString(label));assertNotNull(button);assertTrue(button.isEnabled());assertEquals(View.VISIBLE,button.getVisibility());
        }
    }
    @Test @Config(shadows=IdeLinuxRunActivityTest.Service.class)
    public void pendingProgramAttachmentBlocksCommandsAndCompletionReenablesThem()throws Exception {
        android.os.Bundle launch=new android.os.Bundle();launch.putString("project",project.getName());
        launch.putString("request",UUID.randomUUID().toString());launch.putString("linuxRunMode","console");
        launch.putBoolean("restoreOnly",true);
        ReflectionHelpers.callInstanceMethod(activity,"mountLinuxRun",ReflectionHelpers.ClassParameter.from(android.os.Bundle.class,launch));
        assertFalse(ReflectionHelpers.getField(activity,"nativeBuildActive"));
        ReflectionHelpers.callInstanceMethod(activity,"refreshWorkspaceActions");
        IdeEditorToolbar top=ReflectionHelpers.getField(activity,"editorToolbar");
        for(int label:new int[]{R.string.ide_linux_run,R.string.ide_debug,R.string.ide_sync_project})
            assertFalse(described(top,activity.getString(label)).isEnabled());
        IdeLinuxRunPanel panel=ReflectionHelpers.getField(activity,"linuxRunPanel");
        ExecutorService panelIo=ReflectionHelpers.getField(panel,"io");panelIo.submit(()->{}).get(4,TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(panel.isRunning());
        ReflectionHelpers.callInstanceMethod(activity,"refreshTask");drain();
        for(int label:new int[]{R.string.ide_linux_run,R.string.ide_debug,R.string.ide_sync_project})
            assertTrue(described(top,activity.getString(label)).isEnabled());
    }
    @Test public void lateToolResultsStayHiddenAndCannotReplaceTheFileTree()throws Exception {
        click(Action.BUILD);drain();Object pane=ReflectionHelpers.getField(activity,"activePane");
        click(Action.BUILD);assertFalse(selected(Action.BUILD));
        TextView late=new TextView(activity);
        ReflectionHelpers.callInstanceMethod(activity,"showTool",ReflectionHelpers.ClassParameter.from((Class)pane.getClass(),pane),ReflectionHelpers.ClassParameter.from(View.class,late));
        assertFalse(selected(Action.BUILD));assertEquals(View.GONE,((View)ReflectionHelpers.getField(activity,"projectPanel")).getVisibility());
        click(Action.FILES);
        ReflectionHelpers.callInstanceMethod(activity,"showTool",ReflectionHelpers.ClassParameter.from((Class)pane.getClass(),pane),ReflectionHelpers.ClassParameter.from(View.class,new TextView(activity)));
        assertTrue(selected(Action.FILES));assertFalse(selected(Action.BUILD));
    }
    @Test @Config(qualifiers = "w393dp-h780dp-port")
    public void portraitFileTreeCoversEditorAndBottomPane() throws Exception {
        IdeCodeEditor code = editor("Example.java");
        View panel = ReflectionHelpers.getField(activity, "projectPanel");
        View surface = ReflectionHelpers.getField(activity, "portraitWorkspaceSurface");
        View dock = activity.findViewById(R.id.ide_log_dock);
        assertEquals(View.GONE, panel.getVisibility());
        click(Action.BUILD_LOG);
        click(Action.FILES);
        layoutWorkbench(393, 720);
        assertTrue(panel.isShown());
        assertEquals(surface.getWidth(), panel.getWidth());
        assertEquals(surface.getHeight(), panel.getHeight());
        assertFalse(code.isShown());
        assertFalse(dock.isShown());
        activity.getOnBackPressedDispatcher().onBackPressed();
        assertEquals(View.GONE, panel.getVisibility());
        assertTrue(code.isShown());
        assertTrue(dock.isShown());
    }
    @Test @Config(qualifiers = "w780dp-h393dp-land")
    public void landscapeFileTreeRemainsBesideEditor() throws Exception {
        IdeCodeEditor code = editor("Example.java");
        layoutWorkbench(780, 393);
        View panel = ReflectionHelpers.getField(activity, "projectPanel");
        assertTrue(panel.isShown());
        assertTrue(code.isShown());
        assertTrue(panel.getWidth() > 0 && panel.getWidth() < code.getWidth());
    }
    private void layoutWorkbench(int width, int height) {
        View workbench = ReflectionHelpers.getField(activity, "workbench");
        workbench.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        workbench.layout(0, 0, width, height);
    }
    private IdeCodeEditor editor(String name)throws Exception {
        File file=new File(project,name);Files.write(file.toPath(),"class Example { int field; }".getBytes("UTF-8"));
        ReflectionHelpers.callInstanceMethod(activity,"openFile",ReflectionHelpers.ClassParameter.from(File.class,file),ReflectionHelpers.ClassParameter.from(String.class,null),ReflectionHelpers.ClassParameter.from(String.class,null));
        drain();return ReflectionHelpers.getField(activity,"editor");
    }
    @Test public void fileMenuFiltersCodeActionsAndKeepsCaretCompletion()throws Exception {
        editor("Example.java");Menu menu=new MenuBuilder(activity);
        ReflectionHelpers.callInstanceMethod(activity,"addActions",ReflectionHelpers.ClassParameter.from(Menu.class,menu),ReflectionHelpers.ClassParameter.from(boolean.class,false));
        assertNotNull(menu.findItem(Action.JAVA_COMPLETE.ordinal()));assertNotNull(menu.findItem(Action.FORMAT.ordinal()));
        for(Action action:new Action[]{Action.JAVA_DEFINITION,Action.JAVA_REFERENCES,Action.GENERATE_CONSTRUCTOR,Action.COMMENT_LINES,Action.XML_COMPLETE,Action.CUT,Action.JAVA_FORMAT})
            assertNull(action.name(),menu.findItem(action.ordinal()));
        for(int i=0;i<menu.size();i++)assertTrue(menu.getItem(i).getTitle().toString(),menu.getItem(i).isEnabled());
    }
    @Test public void caretContextHasCodeActionsAndRejectsChangedDocument()throws Exception {
        IdeCodeEditor code=editor("Example.java");code.setSelection(0,15);code.requestFocus();
        IdeSelectionActionWindow popup=(IdeSelectionActionWindow)code.getComponent(EditorTextActionWindow.class);popup.displayWindow();
        TextView more=popup.getView().findViewById(R.id.ide_selection_generate);assertEquals(View.VISIBLE,more.getVisibility());
        code.setText("class Changed {}");more.performClick();
        assertNull(ReflectionHelpers.getField(popup,"generationMenu"));
    }
}
