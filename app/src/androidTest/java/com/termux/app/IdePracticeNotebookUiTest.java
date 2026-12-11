package com.termux.app;

import android.content.*;
import android.app.Dialog;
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
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Real IDE builds and judge receipts, including a compile failure and a fixed one-question draw. */
@RunWith(AndroidJUnit4.class) @SdkSuppress(minSdkVersion=26)
public class IdePracticeNotebookUiTest {
    @Test(timeout=300000) public void completedJudgementsPersistAndDrawExcludesSolvedProblems() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        assertFalse(IdeJobStore.active(new IdeJobStore(context).read()));
        SharedPreferences options=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0);
        SharedPreferences general=context.getSharedPreferences("termux_ide",0);
        SharedPreferences recent=context.getSharedPreferences("termux_ide_recent_projects",0);
        SharedPreferences gradle=context.getSharedPreferences("termux_ide_gradle",0);
        Map<String,?> beforeGradle=new HashMap<>(gradle.getAll());
        Map<String,?> beforeOptions=new HashMap<>(options.getAll()), beforeGeneral=new HashMap<>(general.getAll()), beforeRecent=new HashMap<>(recent.getAll());
        boolean enabled=IdePreference.isEnabled(context);
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));
        String language=InstrumentationRegistry.getArguments().getString("practiceLanguage","cpp");
        assertTrue(language.equals("java")||language.equals("cpp"));
        File project=null;
        try {
            IdePreference.setEnabled(context,true); IdeProjectStartup.save(context,false,false);
            gradle.edit().putBoolean("OFFLINE",true).putBoolean("INFO",true).putBoolean("SCAN",false).commit();
            IdeEditorSettings settings=new IdeEditorSettings();settings.automaticJavaDiagnostics=false;settings.automaticJavaCompletion=false;settings.automaticJavaSignature=false;settings.automaticNativeCompletion=false;settings.save(context);
            project=IdeAlgorithmTemplate.create(workspace,"ui-practice-notebook-"+UUID.randomUUID(),"algorithm-"+language,path->context.getAssets().open(path));
            final File root=project;
            JSONArray all=new JSONArray(new String(java.nio.file.Files.readAllBytes(new File(root,"practice/problems.json").toPath()),java.nio.charset.StandardCharsets.UTF_8));
            JSONArray catalog=new JSONArray();
            for(int i=0;i<all.length();i++) {
                JSONObject p=all.getJSONObject(i);int id=p.getInt("id");
                if(id==1||id==2||id==3)catalog.put(p);
            }
            workspace.write(new File(root,"practice/problems.json"),catalog.toString());
            for(int id:new int[]{2,3})seed(workspace,root,id,language);
            File source=IdePractice.start(workspace,root,new File(root,"problems/0001-two-sum.md"));
            try(IdeActivityScenario scenario=IdeActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                await(scenario,a->!field(a,"busy",Boolean.class),20000);
                scenario.onActivity(a->invoke(a,"openProject",new Class<?>[]{File.class},root));
                await(scenario,a->a.findViewById(R.id.ide_editor_toolbar)!=null,20000);
                scenario.onActivity(a->invoke(a,"openFile",new Class<?>[]{File.class,String.class,String.class},source,null,null));
                await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&!field(a,"busy",Boolean.class),20000);
                run(scenario,context,"this does not compile\n");
                assertEquals(0,IdePracticeHistory.read(root).problems.get(0).attempts);
                run(scenario,context,language.equals("java")
                    ? "package challenges.p0001; class Solution { public int[] twoSum(int[] nums,int target){return new int[0];} }\n"
                    : "#include \"types.hpp\"\nclass Solution { public: vector<int> twoSum(vector<int>& nums,int target){return {};} };\n");
                IdePracticeHistory.Problem failed=IdePracticeHistory.read(root).problems.get(0);
                assertEquals(1,failed.attempts);assertEquals(1,failed.failures);assertFalse(failed.solved());
                openNotebook(scenario,context);
                await(scenario,a->{Button b=a.findViewById(R.id.ide_practice_spin);return b!=null&&b.isEnabled();},10000);
                scenario.onActivity(a->{
                    ListView rows=a.findViewById(R.id.ide_practice_rows);assertEquals(1,rows.getCount());
                    assertEquals(1,((IdePracticeHistory.Problem)rows.getAdapter().getItem(0)).id);
                });
                screenshot(context,"ide-practice-records.png");
                scenario.onActivity(a->a.findViewById(R.id.ide_practice_spin).performClick());
                await(scenario,a->{TextView selected=a.findViewById(R.id.ide_practice_selection);return selected!=null&&selected.getText().toString().contains("1.")&&!field(a,"busy",Boolean.class);},15000);
                await(scenario,a->{Dialog d=drawDialog(a);return d!=null&&((Button)d.findViewById(R.id.ide_practice_draw_start)).isEnabled();},10000);
                scenario.onActivity(a->drawDialog(a).findViewById(R.id.ide_practice_draw_start).performClick());
                assertEquals("p0001",IdePractice.active(root));
                await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&!field(a,"busy",Boolean.class),10000);
                assertEquals(1,IdePracticeHistory.read(root).problems.get(0).attempts);
                run(scenario,context,language.equals("java")
                    ? "package challenges.p0001; import java.util.*; class Solution { public int[] twoSum(int[] nums,int target){ Map<Integer,Integer> seen=new HashMap<>(); for(int i=0;i<nums.length;i++){Integer j=seen.get(target-nums[i]);if(j!=null)return new int[]{j,i};seen.put(nums[i],i);}return new int[0];} }\n"
                    : "#include \"types.hpp\"\nclass Solution { public: vector<int> twoSum(vector<int>& nums,int target){unordered_map<int,int> seen;for(int i=0;i<(int)nums.size();i++){auto j=seen.find(target-nums[i]);if(j!=seen.end())return {j->second,i};seen[nums[i]]=i;}return {};} };\n");
                IdePracticeHistory history=IdePracticeHistory.read(root);
                assertEquals(3,history.solved);assertEquals(2,history.problems.get(0).attempts);
                assertEquals(Arrays.asList(2),history.problems.get(0).successAttempts);
                openNotebook(scenario,context);
                await(scenario,a->{Button b=a.findViewById(R.id.ide_practice_spin);return b!=null&&!b.isEnabled();},10000);
                scenario.recreate();
                await(scenario,a->a.findViewById(R.id.ide_practice_panel)!=null&&!field(a,"busy",Boolean.class),20000);
                scenario.onActivity(a->{
                    Button spin=a.findViewById(R.id.ide_practice_spin);assertFalse(spin.isEnabled());
                    Spinner filter=a.findViewById(R.id.ide_practice_filter);filter.setSelection(1);
                });
                await(scenario,a->((ListView)a.findViewById(R.id.ide_practice_rows)).getCount()==3,10000);
                screenshot(context,"ide-practice-solved.png");
                JSONObject metrics=new JSONObject().put("language",language).put("compileFailureExcluded",true).put("failedAttempts",1).put("attemptsUntilSuccess",2)
                    .put("solvedPoolExcluded",true).put("drawSelected",1).put("restoredAfterRecreate",true).put("allSolvedDrawDisabled",true);
                java.nio.file.Files.write(new File(context.getCacheDir(),"ide-practice-notebook-metrics.json").toPath(),metrics.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        } finally {
            restore(options,beforeOptions);restore(general,beforeGeneral);restore(recent,beforeRecent);restore(gradle,beforeGradle);IdePreference.setEnabled(context,enabled);
            if(project!=null&&project.isDirectory()&&!IdeJobStore.active(new IdeJobStore(context).read()))workspace.deleteProject(project);
        }
    }
    @Test(timeout=60000) public void brainAnimationIsOnDemandAndOpensAnUnsolvedProblem() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        Properties beforeJob=new IdeJobStore(context).read();assertFalse(IdeJobStore.active(beforeJob));
        SharedPreferences options=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0);
        SharedPreferences general=context.getSharedPreferences("termux_ide",0);
        SharedPreferences recent=context.getSharedPreferences("termux_ide_recent_projects",0);
        Map<String,?> savedOptions=new HashMap<>(options.getAll()),savedGeneral=new HashMap<>(general.getAll()),savedRecent=new HashMap<>(recent.getAll());
        boolean enabled=IdePreference.isEnabled(context);
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=null;
        try {
            IdePreference.setEnabled(context,true);IdeProjectStartup.save(context,false,false);
            IdeEditorSettings settings=new IdeEditorSettings();settings.automaticJavaDiagnostics=false;settings.automaticJavaCompletion=false;settings.automaticNativeCompletion=false;settings.save(context);
            project=IdeAlgorithmTemplate.create(workspace,"ui-practice-brain-"+UUID.randomUUID(),"algorithm-cpp",path->context.getAssets().open(path));
            final File root=project;seed(workspace,root,1,"cpp");
            try(IdeActivityScenario scenario=IdeActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                await(scenario,a->!field(a,"busy",Boolean.class),15000);
                scenario.onActivity(a->invoke(a,"openProject",new Class<?>[]{File.class},root));
                await(scenario,a->a.findViewById(R.id.ide_editor_toolbar)!=null&&!field(a,"busy",Boolean.class),15000);
                openNotebook(scenario,context);
                await(scenario,a->{Button b=a.findViewById(R.id.ide_practice_spin);return b!=null&&b.isEnabled();},10000);
                scenario.onActivity(a->{assertNull(a.findViewById(R.id.ide_practice_brain));assertNull(drawDialog(a));});
                screenshot(context,"ide-practice-compact.png");
                java.util.concurrent.atomic.AtomicReference<Throwable> frameError=new java.util.concurrent.atomic.AtomicReference<>();
                AtomicBoolean captured=new AtomicBoolean();
                scenario.onActivity(a->{
                    a.findViewById(R.id.ide_practice_spin).performClick();
                    // Capture on the UI thread: scenario/UiAutomation idle waits can skip straight to the final frame.
                    new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(()->{
                        try {
                            Dialog d=drawDialog(a);assertNotNull(d);View brain=d.findViewById(R.id.ide_practice_brain);
                            Field f=brain.getClass().getDeclaredField("phase");f.setAccessible(true);float phase=f.getFloat(brain);
                            assertTrue("Expected an in-flight brain animation, phase="+phase,phase>0&&phase<.85f);
                            assertEquals(View.GONE,d.findViewById(R.id.ide_practice_draw_start).getVisibility());
                            assertNotNull(brain.getTooltipText());
                            View decor=d.getWindow().getDecorView();
                            android.graphics.Bitmap frame=android.graphics.Bitmap.createBitmap(decor.getWidth(),decor.getHeight(),android.graphics.Bitmap.Config.ARGB_8888);
                            decor.draw(new android.graphics.Canvas(frame));
                            try(OutputStream out=new FileOutputStream(new File(context.getExternalFilesDir(null),"ide-practice-brain-burst-frame.png"))){frame.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);}finally{frame.recycle();}
                        } catch(Throwable error){frameError.set(error);} finally{captured.set(true);}
                    },900);
                });
                await(scenario,a->captured.get(),10000);
                if(frameError.get()!=null)throw new AssertionError("Animation frame capture failed",frameError.get());
                await(scenario,a->{Dialog d=drawDialog(a);return d!=null&&((Button)d.findViewById(R.id.ide_practice_draw_start)).isEnabled()
                    &&d.findViewById(R.id.ide_practice_draw_result).getAlpha()>.99f;},10000);
                int[] id={0};scenario.onActivity(a->{TextView result=drawDialog(a).findViewById(R.id.ide_practice_draw_result);id[0]=(Integer)result.getTag();assertNotEquals(1,id[0]);assertTrue(result.getText().toString().startsWith(id[0]+". "));});
                screenshot(context,"ide-practice-brain-result.png");
                assertEquals(1,IdePracticeHistory.read(root).attempts);
                int first=id[0];
                scenario.onActivity(a->{
                    Dialog d=drawDialog(a);assertTrue(d.findViewById(R.id.ide_practice_brain).performClick());
                    assertEquals(View.GONE,d.findViewById(R.id.ide_practice_draw_result).getVisibility());
                    assertFalse(d.findViewById(R.id.ide_practice_draw_start).isEnabled());
                });
                await(scenario,a->{Dialog d=drawDialog(a);return d!=null&&d.findViewById(R.id.ide_practice_draw_start).isEnabled()
                    &&d.findViewById(R.id.ide_practice_draw_result).getAlpha()>.99f;},10000);
                scenario.onActivity(a->{id[0]=(Integer)drawDialog(a).findViewById(R.id.ide_practice_draw_result).getTag();assertNotEquals(1,id[0]);assertNotEquals(first,id[0]);});
                scenario.onActivity(a->drawDialog(a).findViewById(R.id.ide_practice_draw_start).performClick());
                File source=new File(root,String.format(java.util.Locale.ROOT,"solutions/p%04d.cpp",id[0]));
                await(scenario,a->source.equals(field(a,"editing",File.class))&&!field(a,"busy",Boolean.class),10000);
                assertEquals(String.format(java.util.Locale.ROOT,"p%04d",id[0]),IdePractice.active(root));
                assertEquals(1,IdePracticeHistory.read(root).attempts);assertEquals(beforeJob,new IdeJobStore(context).read());
            }
        } finally {
            restore(options,savedOptions);restore(general,savedGeneral);restore(recent,savedRecent);IdePreference.setEnabled(context,enabled);
            if(project!=null&&project.isDirectory())workspace.deleteProject(project);
        }
    }
    private static Dialog drawDialog(IdeActivity activity) {
        try {Object panel=field(activity,"practicePanel",Object.class);if(panel==null)return null;
            Field f=panel.getClass().getDeclaredField("drawDialog");f.setAccessible(true);return (Dialog)f.get(panel);
        } catch(Exception error) {throw new AssertionError(error);}
    }
    private static void seed(IdeWorkspace workspace,File root,int id,String language)throws Exception {
        JSONObject value=new JSONObject().put("problem",id).put("language",language).put("timestamp",1).put("passed",8).put("total",8).put("status","accepted");
        workspace.write(new File(root,String.format(java.util.Locale.ROOT,".practice/results/p%04d.json",id)),value.toString());
    }
    private static void run(IdeActivityScenario scenario,Context context,String code)throws Exception {
        await(scenario,a->!field(a,"busy",Boolean.class)&&!field(a,"nativeBuildActive",Boolean.class)&&!panelRunning(a),10000);
        Properties before=new IdeJobStore(context).read();
        scenario.onActivity(a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));e.getText().replace(0,e.length(),code);invoke(a,"runLinux",new Class<?>[]{String.class,String.class},"run",null);});
        long deadline=SystemClock.uptimeMillis()+90000;
        while(SystemClock.uptimeMillis()<deadline){
            Properties now=new IdeJobStore(context).read();
            if(!Objects.equals(before.getProperty("id"),now.getProperty("id"))&&!IdeJobStore.active(now)){
                assertNotEquals(now.getProperty("message"),"cancelled",now.getProperty("state"));
                await(scenario,a->!field(a,"nativeBuildActive",Boolean.class),10000);return;
            }
            SystemClock.sleep(200);
        }
        fail("IDE run did not finish: "+new IdeJobStore(context).read());
    }
    private static void openNotebook(IdeActivityScenario scenario,Context context) {
        scenario.onActivity(a->{
            View panel=a.findViewById(R.id.ide_practice_panel);
            if(panel!=null&&panel.isShown()) {View refresh=described(panel,context.getString(R.string.ide_practice_refresh));assertNotNull(refresh);refresh.performClick();return;}
            View entry=described(a.findViewById(R.id.ide_workspace_toolbar),context.getString(R.string.ide_practice_notebook));assertNotNull(entry);entry.performClick();
        });
    }
    private static void screenshot(Context context,String name)throws Exception {
        android.graphics.Bitmap image=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
        assertNotNull(image);
        try(OutputStream out=new FileOutputStream(new File(context.getExternalFilesDir(null),name))){image.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);}finally{image.recycle();}
    }
    private interface Condition {boolean matches(IdeActivity a);}
    private static void await(IdeActivityScenario scenario,Condition condition,long timeout){
        long until=SystemClock.uptimeMillis()+timeout;while(SystemClock.uptimeMillis()<until){AtomicBoolean done=new AtomicBoolean();scenario.onActivity(a->done.set(condition.matches(a)));if(done.get())return;SystemClock.sleep(100);}fail("Notebook UI did not settle");
    }
    private static <T>T field(Object object,String name,Class<T> type){try{Field f=IdeActivity.class.getDeclaredField(name);f.setAccessible(true);return type.cast(f.get(object));}catch(Exception e){throw new AssertionError(e);}}
    private static boolean panelRunning(IdeActivity activity){try{Object panel=field(activity,"linuxRunPanel",Object.class);if(panel==null)return false;Method m=panel.getClass().getDeclaredMethod("isRunning");m.setAccessible(true);return(Boolean)m.invoke(panel);}catch(Exception e){throw new AssertionError(e);}}
    private static void invoke(IdeActivity a,String name,Class<?>[] types,Object...args){try{Method m=IdeActivity.class.getDeclaredMethod(name,types);m.setAccessible(true);m.invoke(a,args);}catch(Exception e){throw new AssertionError(e);}}
    private static IdeCodeEditor editor(View v){if(v instanceof IdeCodeEditor)return(IdeCodeEditor)v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){IdeCodeEditor e=editor(((ViewGroup)v).getChildAt(i));if(e!=null)return e;}return null;}
    private static View described(View v,String text){if(text.contentEquals(v.getContentDescription()==null?"":v.getContentDescription()))return v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){View found=described(((ViewGroup)v).getChildAt(i),text);if(found!=null)return found;}return null;}
    @SuppressWarnings("unchecked")private static void restore(SharedPreferences prefs,Map<String,?> values){SharedPreferences.Editor e=prefs.edit().clear();for(Map.Entry<String,?> x:values.entrySet()){Object v=x.getValue();String k=x.getKey();if(v instanceof String)e.putString(k,(String)v);else if(v instanceof Boolean)e.putBoolean(k,(Boolean)v);else if(v instanceof Integer)e.putInt(k,(Integer)v);else if(v instanceof Long)e.putLong(k,(Long)v);else if(v instanceof Float)e.putFloat(k,(Float)v);else if(v instanceof java.util.Set)e.putStringSet(k,(java.util.Set<String>)v);}e.commit();}
}
