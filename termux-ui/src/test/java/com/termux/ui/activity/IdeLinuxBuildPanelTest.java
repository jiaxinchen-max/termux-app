package com.termux.ui.activity;

import android.app.Activity;
import android.view.*;
import android.widget.*;
import com.termux.ui.R;
import com.termux.ui.ide.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import java.io.File;
import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.util.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=26)
public class IdeLinuxBuildPanelTest {
    @Rule public TemporaryFolder temp=new TemporaryFolder();
    private ActivityController<Activity> host() {
        ActivityController<Activity> host=Robolectric.buildActivity(Activity.class);
        // The framework window inflater on API 26 treats the app color selector as a drawable.
        // Create the test window with a framework theme; individual views use the app theme below.
        host.get().setTheme(android.R.style.Theme_Material_Light_NoActionBar);
        return host.setup();
    }
    IdeLinuxProject project() throws Exception {
        File root=temp.newFolder();Files.write(new File(root,"CMakeLists.txt").toPath(),new byte[0]);return new IdeLinuxProject(root);
    }
    IdeLinuxProject.Target target(String name,IdeLinuxProject project)throws Exception {
        Constructor<IdeLinuxProject.Target> constructor=IdeLinuxProject.Target.class.getDeclaredConstructor(String.class,File.class);
        constructor.setAccessible(true);return constructor.newInstance(name,new File(project.build,name));
    }
    void click(View view,String label) {
        if(view.getContentDescription()!=null && label.contentEquals(view.getContentDescription())) {view.performClick();return;}
        if(view instanceof ViewGroup) for(int i=0;i<((ViewGroup)view).getChildCount();i++)click(((ViewGroup)view).getChildAt(i),label);
    }
    Spinner selector(View view) {
        if(view instanceof Spinner)return (Spinner)view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){Spinner found=selector(((ViewGroup)view).getChildAt(i));if(found!=null)return found;}
        return null;
    }
    @Test public void multipleTargetsRequireSelectionAndPassTheActualTarget()throws Exception {
        try(ActivityController<Activity> controller=host()) {
            Activity activity=controller.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            IdeLinuxProject project=project();List<String> calls=new ArrayList<>();
            IdeLinuxBuildPanel panel=new IdeLinuxBuildPanel(activity,project,Arrays.asList(target("one",project),target("two",project)),
                (action,name)->calls.add(action+":"+name));
            click(panel,activity.getString(R.string.ide_linux_run));assertTrue(calls.isEmpty());
            selector(panel).setSelection(2);Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            click(panel,activity.getString(R.string.ide_linux_run));assertEquals(Arrays.asList("run:two"),calls);
            click(panel,activity.getString(R.string.ide_linux_stop));assertEquals("stop:two",calls.get(1));
        }
    }
    @Test public void projectProfileIsReadOnlyAndDoesNotOfferModeSwitching()throws Exception {
        try(ActivityController<Activity> controller=host()) {
            Activity activity=controller.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            IdeLinuxProject project=project();
            IdeLinuxBuildPanel panel=new IdeLinuxBuildPanel(activity,project,Arrays.asList(target("app",project)),(action,name)->{});
            assertFalse(hasModeControl(panel,activity.getString(R.string.ide_linux_run_mode)));
            assertEquals("console",IdeLinuxRunMode.read(activity,project,"app"));
        }
    }
    private boolean hasModeControl(View view,String label) {
        if(label.contentEquals(view.getContentDescription()==null?"":view.getContentDescription()))return true;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++)if(hasModeControl(((ViewGroup)view).getChildAt(i),label))return true;
        return false;
    }
    @Test public void unconfiguredProjectCanConfigureAndStaleTargetIsNotReused()throws Exception {
        try(ActivityController<Activity> controller=host()) {
            Activity activity=controller.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            IdeLinuxProject project=project();List<String> calls=new ArrayList<>();
            activity.getSharedPreferences("termux_ide",0).edit().putString("linux-target:"+project.root,"removed").commit();
            IdeLinuxBuildPanel panel=new IdeLinuxBuildPanel(activity,project,Collections.emptyList(),(action,name)->calls.add(action+":"+name));
            click(panel,activity.getString(R.string.ide_linux_configure));assertEquals(Arrays.asList("configure:null"),calls);
            assertEquals(0,selector(panel).getSelectedItemPosition());
        }
    }
    @Test public void aFreshSingleTargetIsSelectedAndSavedForToolbarRun()throws Exception {
        try(ActivityController<Activity> controller=host()) {
            Activity activity=controller.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            IdeLinuxProject project=project();List<String> calls=new ArrayList<>();
            IdeLinuxBuildPanel panel=new IdeLinuxBuildPanel(activity,project,Arrays.asList(target("app",project)),
                (action,name)->calls.add(action+":"+name));
            assertEquals(1,selector(panel).getSelectedItemPosition());
            assertEquals("app",activity.getSharedPreferences("termux_ide",0).getString("linux-target:"+project.root,""));
            click(panel,activity.getString(R.string.ide_linux_run));assertEquals(Arrays.asList("run:app"),calls);
        }
    }
    @Test public void missingSavedTargetIsNeverSilentlyReplacedByOnlyRemainingTarget()throws Exception {
        try(ActivityController<Activity> controller=host()) {
            Activity activity=controller.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            IdeLinuxProject project=project();String key="linux-target:"+project.root;List<String> calls=new ArrayList<>();
            activity.getSharedPreferences("termux_ide",0).edit().putString(key,"removed").commit();
            IdeLinuxBuildPanel panel=new IdeLinuxBuildPanel(activity,project,Arrays.asList(target("app",project)),
                (action,name)->calls.add(action+":"+name));
            activity.setContentView(panel);Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertEquals(0,selector(panel).getSelectedItemPosition());assertEquals("removed",activity.getSharedPreferences("termux_ide",0).getString(key,""));
            click(panel,activity.getString(R.string.ide_linux_run));assertTrue(calls.isEmpty());
            selector(panel).setSelection(1);Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            click(panel,activity.getString(R.string.ide_linux_run));assertEquals(Arrays.asList("run:app"),calls);
        }
    }
    @Test public void configuredProjectWithNoExecutablesShowsReasonAndStillAllowsReconfigure()throws Exception {
        try(ActivityController<Activity> controller=host()) {
            Activity activity=controller.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            IdeLinuxProject project=project();List<String> calls=new ArrayList<>();
            File reply=new File(project.build,".cmake/api/v1/reply");assertTrue(reply.mkdirs());
            Files.write(new File(reply,"index-test.json").toPath(),"{}".getBytes("UTF-8"));
            IdeLinuxBuildPanel panel=new IdeLinuxBuildPanel(activity,project,Collections.emptyList(),(action,name)->calls.add(action+":"+name));
            assertEquals(activity.getString(R.string.ide_linux_no_targets),selector(panel).getSelectedItem());
            click(panel,activity.getString(R.string.ide_linux_run));assertTrue(calls.isEmpty());
            click(panel,activity.getString(R.string.ide_linux_configure));assertEquals(Arrays.asList("configure:null"),calls);
        }
    }
    @Test public void invalidModelStillOffersConfigureWithoutPretendingItHasNoTargets()throws Exception {
        try(ActivityController<Activity> controller=host()) {
            Activity activity=controller.get();activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
            IdeLinuxProject project=project();List<String> calls=new ArrayList<>();
            IdeLinuxBuildPanel panel=new IdeLinuxBuildPanel(activity,project,Collections.emptyList(),
                new IdeLinuxProject.TargetException(IdeLinuxProject.TargetProblem.MODEL_INVALID),(action,name)->calls.add(action+":"+name));
            assertEquals(activity.getString(R.string.ide_linux_target_model_invalid),selector(panel).getSelectedItem());
            click(panel,activity.getString(R.string.ide_linux_run));assertTrue(calls.isEmpty());
            click(panel,activity.getString(R.string.ide_linux_configure));assertEquals(Arrays.asList("configure:null"),calls);
        }
    }
}
