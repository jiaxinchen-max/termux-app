package com.termux.ui.activity;

import android.os.Looper;
import android.view.*;
import android.widget.Spinner;
import com.termux.ui.R;
import com.termux.ui.ide.*;
import com.termux.ui.platform.IdePreference;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30) @LooperMode(LooperMode.Mode.PAUSED)
public class IdeCmakeTargetRefreshTest {
    private ActivityController<IdeActivity> host;
    private IdeActivity activity;
    private File root;
    private IdeLinuxProject project;
    @Before public void setup() throws Exception {
        host=Robolectric.buildActivity(IdeActivity.class);activity=host.get();
        activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);IdePreference.setEnabled(activity,true);
        host.setup().visible();drain();
        IdeWorkspace workspace=ReflectionHelpers.getField(activity,"workspace");root=workspace.project("ImportedCmake");assertTrue(root.mkdir());
        write(new File(root,"CMakeLists.txt"),"cmake_minimum_required(VERSION 3.20)\nproject(Imported LANGUAGES C)\n");
        project=new IdeLinuxProject(root);
        ReflectionHelpers.setField(activity,"directory",root);ReflectionHelpers.callInstanceMethod(activity,"showDirectory");drain();
        build();
    }
    @After public void finish() { if(host!=null)host.close(); }
    private void drain() throws Exception {
        ExecutorService io=ReflectionHelpers.getField(activity,"io");
        for(int i=0;i<4;i++){io.submit(()->{}).get(4,TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle();}
    }
    private void build() throws Exception {
        ReflectionHelpers.callInstanceMethod(activity,"runWorkspaceAction",ReflectionHelpers.ClassParameter.from(IdeWorkspaceToolbar.Action.class,IdeWorkspaceToolbar.Action.BUILD));drain();
    }
    private Spinner spinner(View view) {
        if(view instanceof Spinner)return (Spinner)view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){
            Spinner found=spinner(((ViewGroup)view).getChildAt(i));if(found!=null)return found;
        }
        return null;
    }
    private Spinner selector() {
        Map<?,View> panes=ReflectionHelpers.getField(activity,"projectPanes");
        for(View pane:panes.values())if(pane instanceof IdeLinuxBuildPanel)return spinner(pane);
        throw new AssertionError("No CMake build panel");
    }
    private void write(File file,String value) throws Exception {
        file.getParentFile().mkdirs();Files.write(file.toPath(),value.getBytes(StandardCharsets.UTF_8));
    }
    private void targets(String... names) throws Exception {
        File reply=new File(project.build,".cmake/api/v1/reply");JSONArray refs=new JSONArray();
        for(String name:names){
            refs.put(new JSONObject().put("jsonFile",name+".json"));
            write(new File(reply,name+".json"),new JSONObject().put("name",name).put("type","EXECUTABLE")
                .put("artifacts",new JSONArray().put(new JSONObject().put("path",name))).toString());
        }
        write(new File(reply,"model.json"),new JSONObject().put("paths",new JSONObject().put("source",root.getCanonicalPath()).put("build",project.build.getPath()))
            .put("configurations",new JSONArray().put(new JSONObject().put("targets",refs))).toString());
        write(new File(reply,"index-test.json"),new JSONObject().put("objects",new JSONArray().put(new JSONObject()
            .put("kind","codemodel").put("version",new JSONObject().put("major",2)).put("jsonFile","model.json"))).toString());
    }
    @Test public void fastConfigureRefreshesVisibleOriginalPanelWithoutStartingProgram() throws Exception {
        assertEquals(1,selector().getCount());targets("app","test_app");
        Properties state=new Properties();state.setProperty("id",UUID.randomUUID().toString());
        state.setProperty("project",root.getName());state.setProperty("operation","linux");state.setProperty("linuxAction","configure");
        state.setProperty("state","succeeded");state.setProperty("finished","123");state.setProperty("linuxConfigureResult","succeeded");
        new IdeJobStore(activity).write(state);
        ReflectionHelpers.callInstanceMethod(activity,"refreshTask");drain();
        assertEquals(3,selector().getCount());assertEquals("app",selector().getItemAtPosition(1));
        assertEquals(0,selector().getSelectedItemPosition());assertNull(ReflectionHelpers.getField(activity,"linuxRunPanel"));
        assertEquals("succeeded",new IdeJobStore(activity).read().getProperty("state"));
    }
    @Test public void reopeningBuildPanelReadsCurrentModelInsteadOfCachedUnconfiguredPanel() throws Exception {
        assertEquals(1,selector().getCount());build();targets("app");build();
        assertEquals(2,selector().getCount());assertEquals("app",selector().getSelectedItem());
        assertEquals("app",activity.getSharedPreferences("termux_ide",0).getString("linux-target:"+root.getCanonicalPath(),""));
        assertNull(ReflectionHelpers.getField(activity,"linuxRunPanel"));
        assertNull(new IdeJobStore(activity).read().getProperty("id"));
    }
}
