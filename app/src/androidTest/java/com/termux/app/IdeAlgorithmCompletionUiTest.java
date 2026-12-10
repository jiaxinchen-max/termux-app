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
import io.github.rosemoe.sora.widget.component.EditorAutoCompletion;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Real recipe, editor events and engines; no Gradle sync, compiler invocation or prebuilt outputs. */
@RunWith(AndroidJUnit4.class) @SdkSuppress(minSdkVersion=26)
public class IdeAlgorithmCompletionUiTest {
    @Test(timeout=240000) public void allAlgorithmLanguagesCompleteBeforeTheirFirstBuild() throws Exception {
        Context context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences settings=context.getSharedPreferences(IdeEditorSettings.PREFERENCES,0);
        SharedPreferences recent=context.getSharedPreferences("termux_ide_recent_projects",0);
        SharedPreferences general=context.getSharedPreferences("termux_ide",0);
        Map<String,?> saved=settings.getAll(), recentSaved=recent.getAll(), generalSaved=general.getAll();
        boolean enabled=IdePreference.isEnabled(context);
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));
        Properties previousJob=new IdeJobStore(context).read(); assertFalse(IdeJobStore.active(previousJob));
        JSONObject metrics=new JSONObject();
        try {
            IdePreference.setEnabled(context,true); IdeProjectStartup.save(context,false,false);
            IdeEditorSettings options=new IdeEditorSettings(); options.completionDelayMillis=200;options.save(context);
            for(String language:InstrumentationRegistry.getArguments().getString("algorithmLanguages","java,cpp,c").split(",")) {
                File project=IdeAlgorithmTemplate.create(workspace,"ui-algorithm-completion-"+UUID.randomUUID(),
                    "algorithm-"+language,path->context.getAssets().open(path));
                try {
                    File file=IdePractice.start(workspace,project,new File(project,"problems/0001-two-sum.md"));
                    String draft=language.equals("java")
                        ? "package challenges.p0001; import java.util.*; class Solution { void probe(){ ArrayList<Integer> nums=new ArrayList<>(); nums.Tail; } }\n"
                        : language.equals("cpp") ? "#include \"types.hpp\"\nclass Solution {public: void probe(){vector<int> nums; nums.Tail;} };\n"
                        : "#include \"types.h\"\nvoid probe(struct ListNode* head){head->Tail;}\n";
                    workspace.write(file,draft);
                    IdeNativeLanguageClient.LanguageSession[] owner=new IdeNativeLanguageClient.LanguageSession[1];
                    try(IdeActivityScenario scenario=IdeActivityScenario.launch(new Intent(context,IdeActivity.class))) {
                        await(scenario,a->!field(a,"busy",Boolean.class),20000);
                        scenario.onActivity(a->invoke(a,"openProject",new Class<?>[]{File.class},project));
                        await(scenario,a->a.findViewById(R.id.ide_editor_toolbar)!=null,20000);
                        scenario.onActivity(a->invoke(a,"openFile",new Class<?>[]{File.class,String.class,String.class},file,null,null));
                        await(scenario,a->{IdeCodeEditor e=editor(a.findViewById(android.R.id.content));return e!=null&&e.isEditable()&&draft.equals(e.getText().toString());},20000);
                        String typed=language.equals("c")?"va":"si", answer=language.equals("c")?"val":"size()";
                        scenario.onActivity(a->{
                            IdeCodeEditor e=editor(a.findViewById(android.R.id.content));e.setSelection(draft.indexOf("Tail"));e.requestFocus();e.commitText(typed,false);
                        });
                        AtomicReference<String> failure=new AtomicReference<>();
                        await(scenario,a->{
                            Throwable error=field(a,"automaticCompletionError",Throwable.class);
                            if(error!=null)failure.set(android.util.Log.getStackTraceString(error));
                            return editor(a.findViewById(android.R.id.content)).isCompletionShowing();
                        },120000);
                        scenario.onActivity(a->{
                            IdeCodeEditor e=editor(a.findViewById(android.R.id.content));
                            assertTrue("Tab must accept the first candidate",e.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_TAB)));
                            e.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_TAB));
                            assertEquals(language+": "+failure.get(),draft.replace("Tail",answer),e.getText().toString());
                            View bar=a.findViewById(R.id.ide_editor_toolbar);
                            assertEquals(24f,bar.getHeight()/a.getResources().getDisplayMetrics().density,1f);
                            TextView tab=described(a.findViewById(R.id.ide_editor_tabs),file.getAbsolutePath());
                            assertNotNull(tab);assertEquals(7f,tab.getTextSize()/a.getResources().getDisplayMetrics().scaledDensity,.1f);
                            e.undo(); assertEquals(draft.replace("Tail",typed+"Tail"),e.getText().toString());
                        });
                        JSONObject checked=new JSONObject().put("popup",true).put("tabAccepted",true).put("beforeBuild",true);
                        scenario.onActivity(a->owner[0]=field(a,"languageSession",IdeNativeLanguageClient.LanguageSession.class));
                        if(!language.equals("java")) {
                            String prefix=typed;
                            for(String extra:language.equals("cpp")?new String[]{"z","e"}:new String[]{"l"}) {
                                prefix+=extra; final String expectedPrefix=prefix;
                                scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).commitText(extra,false));
                                await(scenario,a->editor(a.findViewById(android.R.id.content)).isCompletionShowing(),30000);
                                scenario.onActivity(a->{
                                    IdeCodeEditor e=editor(a.findViewById(android.R.id.content));
                                    e.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_TAB));
                                    e.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_TAB));
                                    assertEquals(draft.replace("Tail",answer),e.getText().toString());e.undo();
                                    assertEquals(draft.replace("Tail",expectedPrefix+"Tail"),e.getText().toString());
                                });
                            }
                            Object nativeSession=reflected(owner[0],"nativeCompletions");
                            long starts=((Number)reflected(nativeSession,"starts")).longValue();
                            long updates=((Number)reflected(nativeSession,"changes")).longValue();
                            long warm=((Number)reflected(nativeSession,"lastQueryMillis")).longValue();
                            assertEquals("Typing must reuse one native process",1,starts);
                            assertTrue("Edits must be sent incrementally",updates>=1);
                            assertTrue("Warm native completion is too slow: "+warm,warm<1500);
                            checked.put("nativeStarts",starts).put("incrementalUpdates",updates).put("warmQueryMillis",warm);
                        }
                        metrics.put(language,checked);
                        try(OutputStream output=new FileOutputStream(new File(context.getCacheDir(),"ide-algorithm-completion-metrics-"+InstrumentationRegistry.getArguments().getString("algorithmMetricsName","all")+".json"))) {
                            output.write(metrics.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        }
                    }
                    if(owner[0]!=null)owner[0].awaitClosed(System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(15));
                    metrics.getJSONObject(language).put("languageProcessesReaped",true);
                    assertFalse("Completion must not create build outputs",new File(project,"build").exists());
                } finally { workspace.deleteProject(project); }
            }
            assertEquals("Completion must not submit build jobs",previousJob,new IdeJobStore(context).read());
            try(OutputStream output=new FileOutputStream(new File(context.getCacheDir(),"ide-algorithm-completion-metrics-"+InstrumentationRegistry.getArguments().getString("algorithmMetricsName","all")+".json"))) {
                output.write(metrics.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
        } finally {restore(settings,saved);restore(recent,recentSaved);restore(general,generalSaved);IdePreference.setEnabled(context,enabled);}
    }
    private static Object reflected(Object target,String name) {
        try{Field f=target.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(target);}
        catch(ReflectiveOperationException failure){throw new AssertionError(failure);}
    }
    private static void invoke(IdeActivity activity,String method,Class<?>[] types,Object... args) {
        try {Method call=IdeActivity.class.getDeclaredMethod(method,types);call.setAccessible(true);call.invoke(activity,args);}
        catch(ReflectiveOperationException error){throw new AssertionError(error);}
    }
    private static <T> T field(IdeActivity activity,String name,Class<T> type) {
        try {Field field=IdeActivity.class.getDeclaredField(name);field.setAccessible(true);return type.cast(field.get(activity));}
        catch(ReflectiveOperationException error){throw new AssertionError(error);}
    }
    private interface Condition {boolean matches(IdeActivity activity);}
    private static void await(IdeActivityScenario scenario,Condition condition,long timeout) {
        long deadline=SystemClock.uptimeMillis()+timeout;AtomicReference<String> error=new AtomicReference<>();
        while(SystemClock.uptimeMillis()<deadline) {
            AtomicBoolean done=new AtomicBoolean();scenario.onActivity(a->{done.set(condition.matches(a));Throwable failure=field(a,"automaticCompletionError",Throwable.class);if(failure!=null)error.set(android.util.Log.getStackTraceString(failure));});
            if(done.get())return;
            if(error.get()!=null)fail("Algorithm completion failed: "+error.get());
            SystemClock.sleep(100);
        }
        fail("Algorithm editor did not settle: "+error.get());
    }
    private static IdeCodeEditor editor(View view) {
        if(view instanceof IdeCodeEditor)return (IdeCodeEditor)view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){IdeCodeEditor e=editor(((ViewGroup)view).getChildAt(i));if(e!=null)return e;}
        return null;
    }
    private static TextView described(View view,String path) {
        if(view instanceof TextView && path.contentEquals(view.getContentDescription()==null?"":view.getContentDescription()))return (TextView)view;
        if(view instanceof ViewGroup)for(int i=0;i<((ViewGroup)view).getChildCount();i++){TextView v=described(((ViewGroup)view).getChildAt(i),path);if(v!=null)return v;}
        return null;
    }
    @SuppressWarnings("unchecked") private static void restore(SharedPreferences prefs,Map<String,?> values) {
        SharedPreferences.Editor edit=prefs.edit().clear();for(Map.Entry<String,?> e:values.entrySet()) {
            Object value=e.getValue();String key=e.getKey();if(value instanceof String)edit.putString(key,(String)value);
            else if(value instanceof Boolean)edit.putBoolean(key,(Boolean)value);else if(value instanceof Integer)edit.putInt(key,(Integer)value);
            else if(value instanceof Long)edit.putLong(key,(Long)value);else if(value instanceof Float)edit.putFloat(key,(Float)value);
            else if(value instanceof Set)edit.putStringSet(key,new HashSet<>((Set<String>)value));
        }assertTrue(edit.commit());
    }
}
