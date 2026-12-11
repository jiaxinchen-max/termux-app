package com.termux.app;

import android.content.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.ide.*;
import com.termux.ui.platform.IdePreference;
import java.io.*;
import java.lang.reflect.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class) @SdkSuppress(minSdkVersion=26)
public class IdeProjectTreeUiTest {
    @Test(timeout=90000) public void treeToolbarRevealsExpandsAndCollapsesWithoutLeavingProject() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertFalse(IdeJobStore.active(new IdeJobStore(context).read()));
        Map<SharedPreferences,Map<String,?>> saved=new LinkedHashMap<>();
        for(String name:new String[]{IdeEditorSettings.PREFERENCES,"termux_ide","termux_ide_recent_projects"}) {
            SharedPreferences prefs=context.getSharedPreferences(name,0);saved.put(prefs,new HashMap<>(prefs.getAll()));
        }
        boolean enabled=IdePreference.isEnabled(context);
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=null;
        try {
            IdePreference.setEnabled(context,true);IdeProjectStartup.save(context,false,false);
            IdeEditorSettings settings=new IdeEditorSettings();settings.automaticJavaDiagnostics=false;
            settings.automaticJavaCompletion=false;settings.automaticNativeCompletion=false;settings.save(context);
            context.getSharedPreferences("termux_ide",0).edit().putBoolean("workspace_sidebar_pinned",true).commit();
            project=workspace.project("ui-tree-"+UUID.randomUUID());assertTrue(project.mkdir());
            for(String name:new String[]{"gradlew","settings.gradle","build.gradle"})Files.write(new File(project,name).toPath(),new byte[0]);
            Files.write(new File(project,IdeLinuxProject.MARKER).toPath(),"{\"version\":2,\"environment\":\"termux-native\",\"type\":\"java-console\"}".getBytes("UTF-8"));
            for(int i=0;i<50;i++)Files.write(new File(project,String.format("item%02d.txt",i)).toPath(),new byte[0]);
            File nested=new File(project,"src/main/java");assertTrue(nested.mkdirs());
            File leaf=new File(nested,"Nested.java");Files.write(leaf.toPath(),"class Nested {}".getBytes("UTF-8"));
            File source=new File(project,"zzCurrent.java");Files.write(source.toPath(),"class Current {}".getBytes("UTF-8"));
            final File root=project;
            try(IdeActivityScenario scenario=IdeActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                await(scenario,a->!field(a,"busy",Boolean.class));
                scenario.onActivity(a->invoke(a,"openProject",new Class<?>[]{File.class},root));
                await(scenario,a->a.findViewById(R.id.ide_tree_expand)!=null&&!field(a,"busy",Boolean.class));
                scenario.onActivity(a->invoke(a,"openFile",new Class<?>[]{File.class,String.class,String.class},source,null,null));
                await(scenario,a->source.equals(field(a,"editing",File.class))&&!field(a,"busy",Boolean.class));
                scenario.onActivity(a->{invoke(a,"showFileTree",new Class<?>[0]);a.findViewById(R.id.ide_tree_collapse).performClick();});
                await(scenario,a->rows(a).getChildCount()==1);
                scenario.onActivity(a->{
                    for(int id:new int[]{R.id.ide_tree_locate,R.id.ide_tree_expand,R.id.ide_tree_collapse}) {
                        View button=a.findViewById(id);assertTrue(button.isShown());assertNotNull(button.getTooltipText());
                    }
                    a.findViewById(R.id.ide_tree_locate).performClick();
                });
                await(scenario,a->rows(a).findViewWithTag(source.getPath())!=null&&((ScrollView)a.findViewById(R.id.ide_file_tree)).getScrollY()>0);
                scenario.onActivity(a->assertEquals(source,field(a,"editing",File.class)));
                scenario.onActivity(a->a.findViewById(R.id.ide_tree_expand).performClick());
                await(scenario,a->rows(a).findViewWithTag(leaf.getPath())!=null);
                scenario.onActivity(a->((ScrollView)a.findViewById(R.id.ide_file_tree)).scrollTo(0,0));
                android.graphics.Bitmap image=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
                try(OutputStream out=new FileOutputStream(new File(context.getExternalFilesDir(null),"ide-project-tree-tools.png"))) {
                    assertNotNull(image);image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);
                } finally {if(image!=null)image.recycle();}
                scenario.onActivity(a->a.findViewById(R.id.ide_tree_collapse).performClick());
                await(scenario,a->rows(a).getChildCount()==1);
                scenario.recreate();
                await(scenario,a->a.findViewById(R.id.ide_project_tree_toolbar)!=null&&rows(a).getChildCount()==1);
            }
        } finally {
            for(Map.Entry<SharedPreferences,Map<String,?>> entry:saved.entrySet())restore(entry.getKey(),entry.getValue());
            IdePreference.setEnabled(context,enabled);
            if(project!=null&&project.isDirectory())workspace.deleteProject(project);
        }
    }
    private interface Condition {boolean matches(IdeActivity activity);}
    private static void await(IdeActivityScenario scenario,Condition condition) {
        long deadline=SystemClock.uptimeMillis()+15000;
        while(SystemClock.uptimeMillis()<deadline) {
            AtomicBoolean ready=new AtomicBoolean();scenario.onActivity(a->ready.set(condition.matches(a)));
            if(ready.get())return;SystemClock.sleep(100);
        }
        fail("Project tree did not settle");
    }
    private static LinearLayout rows(IdeActivity activity){return field(activity,"treeRows",LinearLayout.class);}
    private static <T>T field(IdeActivity activity,String name,Class<T> type) {
        try {Field field=IdeActivity.class.getDeclaredField(name);field.setAccessible(true);return type.cast(field.get(activity));}
        catch(Exception error){throw new AssertionError(error);}
    }
    private static void invoke(IdeActivity activity,String name,Class<?>[] types,Object...args) {
        try {Method method=IdeActivity.class.getDeclaredMethod(name,types);method.setAccessible(true);method.invoke(activity,args);}
        catch(Exception error){throw new AssertionError(error);}
    }
    @SuppressWarnings("unchecked") private static void restore(SharedPreferences prefs,Map<String,?> values) {
        SharedPreferences.Editor edit=prefs.edit().clear();
        for(Map.Entry<String,?> entry:values.entrySet()) {
            String key=entry.getKey();Object value=entry.getValue();
            if(value instanceof String)edit.putString(key,(String)value);
            else if(value instanceof Boolean)edit.putBoolean(key,(Boolean)value);
            else if(value instanceof Integer)edit.putInt(key,(Integer)value);
            else if(value instanceof Long)edit.putLong(key,(Long)value);
            else if(value instanceof Float)edit.putFloat(key,(Float)value);
            else if(value instanceof Set)edit.putStringSet(key,(Set<String>)value);
        }
        edit.commit();
    }
}
