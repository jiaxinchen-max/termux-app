package com.termux.app;

import android.content.*;
import android.os.SystemClock;
import android.view.*;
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
public class IdeEditorFoldingUiTest {
    @Test(timeout=90000) public void realGutterFoldsJavaAndNativeWithoutChangingSourceAndNavigationRevealsBody()throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertFalse(IdeJobStore.active(new IdeJobStore(context).read()));
        Map<SharedPreferences,Map<String,?>> saved=new LinkedHashMap<>();
        for(String name:new String[]{IdeEditorSettings.PREFERENCES,"termux_ide","termux_ide_recent_projects"}) {
            SharedPreferences prefs=context.getSharedPreferences(name,0);saved.put(prefs,new HashMap<>(prefs.getAll()));
        }
        boolean enabled=IdePreference.isEnabled(context);
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=null;
        String source="/* Challenge description\n * Input: nums = [4,8,2], target = 6\n * Expected: [0,2], because 4 + 2 = 6\n */\nclass Demo {\n  void run() {\n    int value = 1;\n    value++;\n  }\n};\n";
        try {
            IdePreference.setEnabled(context,true);IdeProjectStartup.save(context,false,false);
            IdeEditorSettings settings=new IdeEditorSettings();settings.automaticJavaDiagnostics=false;settings.automaticJavaCompletion=false;
            settings.automaticNativeCompletion=false;settings.save(context);
            project=workspace.project("ui-folding-"+UUID.randomUUID());assertTrue(project.mkdir());
            for(String name:new String[]{"gradlew","settings.gradle","build.gradle"})Files.write(new File(project,name).toPath(),new byte[0]);
            Files.write(new File(project,IdeLinuxProject.MARKER).toPath(),"{\"version\":2,\"environment\":\"termux-native\",\"type\":\"java-console\"}".getBytes("UTF-8"));
            final File root=project;
            try(IdeActivityScenario scenario=IdeActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                await(scenario,a->!field(a,"busy",Boolean.class));
                scenario.onActivity(a->invoke(a,"openProject",new Class<?>[]{File.class},root));
                await(scenario,a->a.findViewById(R.id.ide_editor_toolbar)!=null&&!field(a,"busy",Boolean.class));
                for(String name:new String[]{"Demo.java","native.cpp"}) {
                    File file=new File(root,name);Files.write(file.toPath(),source.getBytes("UTF-8"));
                    scenario.onActivity(a->invoke(a,"openFile",new Class<?>[]{File.class,String.class,String.class},file,null,null));
                    await(scenario,a->{IdeCodeEditor e=a.findViewById(R.id.ide_workspace_editor);return file.equals(field(a,"editing",File.class))&&e!=null&&e.isLayoutReady()&&e.isLineFolded(1);});
                    scenario.onActivity(a->{assertEquals(source,editor(a).getText().toString());assertFalse(editor(a).canUndo());});
                    tapFold(scenario,5);
                    await(scenario,a->editor(a).isLineFolded(6));
                    scenario.onActivity(a->{
                        IdeCodeEditor e=editor(a);assertEquals(source,e.getText().toString());
                        e.setSelection(6,8);assertFalse(e.isLineFolded(6));assertTrue(e.isLineFolded(1));
                    });
                    if(name.endsWith(".java")) {
                        scenario.onActivity(a->{IdeCodeEditor e=editor(a);e.setSelection(5,2);assertTrue(e.toggleFold(5));});
                        screenshot(context,"ide-editor-folding.png");
                    }
                    scenario.onActivity(a->{
                        IdeEditorSettings options=IdeEditorSettings.load(a);options.wordwrap=true;options.save(a);editor(a).reloadSettings();
                    });
                    await(scenario,a->editor(a).isLayoutReady());
                    scenario.onActivity(a->{
                        IdeCodeEditor e=editor(a);e.setSelection(6,8);assertFalse(e.isLineFolded(6));
                        e.getText().insert(6,0,"// inserted\n");e.undo();
                    });
                    await(scenario,a->editor(a).isLayoutReady()&&source.equals(editor(a).getText().toString()));
                    assertEquals(source,new String(Files.readAllBytes(file.toPath()),"UTF-8"));
                }
            }
        } finally {
            for(Map.Entry<SharedPreferences,Map<String,?>> entry:saved.entrySet())restore(entry.getKey(),entry.getValue());
            IdePreference.setEnabled(context,enabled);if(project!=null&&project.isDirectory())workspace.deleteProject(project);
        }
    }
    private static IdeCodeEditor editor(IdeActivity activity){return activity.findViewById(R.id.ide_workspace_editor);}
    private static void tapFold(IdeActivityScenario scenario,int line)throws Exception {
        float[] position=new float[2];
        scenario.onActivity(a->{try{
            IdeCodeEditor e=editor(a);int[] screen=new int[2];e.getLocationOnScreen(screen);
            Method method=IdeCodeEditor.class.getDeclaredMethod("foldingGutterStart");method.setAccessible(true);
            position[0]=screen[0]+(Float)method.invoke(e)+9*e.getResources().getDisplayMetrics().density;
            position[1]=screen[1]+e.getCharOffsetY(line,0)-e.getRowHeight()/2f;
        }catch(Exception error){throw new AssertionError(error);}});
        long now=SystemClock.uptimeMillis();
        for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}) {
            MotionEvent event=MotionEvent.obtain(now,SystemClock.uptimeMillis(),action,position[0],position[1],0);
            InstrumentationRegistry.getInstrumentation().sendPointerSync(event);event.recycle();
        }
    }
    private static void screenshot(Context context,String name)throws Exception {
        android.graphics.Bitmap image=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();assertNotNull(image);
        try(OutputStream out=new FileOutputStream(new File(context.getExternalFilesDir(null),name))){image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);}finally{image.recycle();}
    }
    private interface Condition{boolean matches(IdeActivity activity);}
    private static void await(IdeActivityScenario scenario,Condition condition){
        long deadline=SystemClock.uptimeMillis()+15000;
        while(SystemClock.uptimeMillis()<deadline){AtomicBoolean ready=new AtomicBoolean();scenario.onActivity(a->ready.set(condition.matches(a)));if(ready.get())return;SystemClock.sleep(100);}
        fail("Editor folding did not settle");
    }
    private static <T>T field(IdeActivity a,String name,Class<T> type){try{Field f=IdeActivity.class.getDeclaredField(name);f.setAccessible(true);return type.cast(f.get(a));}catch(Exception error){throw new AssertionError(error);}}
    private static void invoke(IdeActivity a,String name,Class<?>[] types,Object...args){try{Method m=IdeActivity.class.getDeclaredMethod(name,types);m.setAccessible(true);m.invoke(a,args);}catch(Exception error){throw new AssertionError(error);}}
    @SuppressWarnings("unchecked")private static void restore(SharedPreferences prefs,Map<String,?> values){SharedPreferences.Editor e=prefs.edit().clear();for(Map.Entry<String,?> x:values.entrySet()){Object v=x.getValue();String k=x.getKey();if(v instanceof String)e.putString(k,(String)v);else if(v instanceof Boolean)e.putBoolean(k,(Boolean)v);else if(v instanceof Integer)e.putInt(k,(Integer)v);else if(v instanceof Long)e.putLong(k,(Long)v);else if(v instanceof Float)e.putFloat(k,(Float)v);else if(v instanceof Set)e.putStringSet(k,(Set<String>)v);}e.commit();}
}
