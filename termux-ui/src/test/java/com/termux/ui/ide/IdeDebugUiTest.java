package com.termux.ui.ide;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import com.termux.ui.R;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import java.io.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=26)
public class IdeDebugUiTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    @After public void finish(){IdeDebugSession s=IdeDebugSession.current();if(s!=null&&s.isActive())s.finish(null);}
    private List<Button> buttons(View view){List<Button> result=new ArrayList<>();if(view instanceof Button)result.add((Button)view);if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)result.addAll(buttons(((ViewGroup)view).getChildAt(i)));return result;}
    @Test public void compactAccessibleControlsFollowLiveSessionAcrossViewRecreation()throws Exception {
        File root=temporary.newFolder();
        try(ActivityController<Activity> controller=Robolectric.buildActivity(Activity.class).setup()) {
            Activity activity=controller.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            AtomicInteger launches=new AtomicInteger();
            IdeDebugPanel first=new IdeDebugPanel(activity,root,launches::incrementAndGet,()->{},(p,l)->{},p->{});activity.setContentView(first);
            List<Button> controls=buttons(first);assertEquals(7,controls.size());assertTrue(controls.get(0).isEnabled());assertFalse(controls.get(1).isEnabled());
            for(Button b:controls){assertTrue(b.getText().length()==0);assertTrue(b.getContentDescription().length()>0);assertTrue(b.getLayoutParams().width<=48*activity.getResources().getDisplayMetrics().density);}
            IdeDebugSession session=IdeDebugSession.begin(activity,root,"view-recreation",true,IdeDebugSources.capture(root));
            session.ready();session.event("stopped",Arrays.asList("1","1","Main.java","3","breakpoint"));first.refresh();assertFalse(controls.get(0).isEnabled());assertFalse(controls.get(1).isEnabled());for(int i=2;i<7;i++)assertTrue(controls.get(i).isEnabled());
            IdeDebugPanel recreated=new IdeDebugPanel(activity,root,launches::incrementAndGet,()->{},(p,l)->{},p->{});activity.setContentView(recreated);
            assertSame(session,IdeDebugSession.current());assertTrue(session.snapshot().paused);assertEquals(0,launches.get());
            session.event("running",Collections.emptyList());recreated.refresh();controls=buttons(recreated);assertTrue(controls.get(1).isEnabled());for(int i=2;i<6;i++)assertFalse(controls.get(i).isEnabled());
        }
    }
    @Test public void closingAnEditedViewFlushesBreakpointAnchorsForTheNextEditor()throws Exception {
        File root=temporary.newFolder(),source=new File(root,"Main.java");String original="class Main {\n int value=7;\n}\n";Files.write(source.toPath(),original.getBytes("UTF-8"));
        IdeBreakpointStore store=new IdeBreakpointStore(RuntimeEnvironment.getApplication(),root);store.toggle(source,2,original);
        IdeCodeEditor editor=new IdeCodeEditor(RuntimeEnvironment.getApplication(),"Main.java");editor.setText(original);
        List<Exception> failures=new ArrayList<>();IdeDebugEditorBinding binding=new IdeDebugEditorBinding(editor,root,source,failures::add);
        editor.getText().insert(0,0,"// inserted\n");binding.close();IdeDebugEditorBinding.awaitPending();
        List<IdeBreakpointStore.Point> points=new IdeBreakpointStore(RuntimeEnvironment.getApplication(),root).read();assertEquals(3,points.get(0).line);assertEquals(IdeBreakpointStore.hash(editor.getText().toString()),points.get(0).hash);assertTrue(failures.isEmpty());editor.release();
    }
}
