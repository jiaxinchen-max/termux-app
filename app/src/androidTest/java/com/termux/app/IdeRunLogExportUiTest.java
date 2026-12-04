package com.termux.app;

import android.content.*;
import android.net.Uri;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.ide.*;
import com.termux.ui.platform.IdePreference;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.hamcrest.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.equalTo;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion=29)
public class IdeRunLogExportUiTest {
    @Test(timeout=180000) public void filteredSnapshotUsesOriginalSessionAndSurvivesPickerRecreationCancelAndFailure()throws Exception {
        android.app.Instrumentation instrumentation=InstrumentationRegistry.getInstrumentation();Context context=instrumentation.getTargetContext();
        int originalRotation=((WindowManager)context.getSystemService(Context.WINDOW_SERVICE)).getDefaultDisplay().getRotation();
        int originalUserRotation=android.provider.Settings.System.getInt(context.getContentResolver(),android.provider.Settings.System.USER_ROTATION,originalRotation);
        int originalAutoRotate=android.provider.Settings.System.getInt(context.getContentResolver(),android.provider.Settings.System.ACCELEROMETER_ROTATION,0);
        boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences recent=context.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> previousRecent=new HashMap<>(recent.getAll());
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-runtime-export-"+UUID.randomUUID()),notes=new File(project,"Notes.txt");assertTrue(project.mkdir());workspace.write(notes,"disk\n");
        Uri first=Uri.parse("content://com.termux.test.ide-exports/"+UUID.randomUUID()+".txt"),rotated=Uri.parse("content://com.termux.test.ide-exports/"+UUID.randomUUID()+".txt");
        AtomicReference<File> snapshot=new AtomicReference<>();AtomicReference<IdeActivity> activity=new AtomicReference<>();AtomicInteger requests=new AtomicInteger();String pickerId=UUID.randomUUID().toString();
        AtomicReference<String> firstSession=new AtomicReference<>(),expected=new AtomicReference<>(),rotatedSession=new AtomicReference<>();
        android.app.Instrumentation.ActivityMonitor monitor=new android.app.Instrumentation.ActivityMonitor(){
            @Override public android.app.Instrumentation.ActivityResult onStartActivity(Intent intent){
                if(!Intent.ACTION_CREATE_DOCUMENT.equals(intent.getAction()))return null;
                assertEquals("text/plain",intent.getType());assertTrue(intent.hasCategory(Intent.CATEGORY_OPENABLE));
                String name=intent.getStringExtra(Intent.EXTRA_TITLE);assertTrue(name.startsWith("ide-runtime-"));
                snapshot.set(new File(context.getCacheDir(),"ide-run-log-exports/"+name.substring("ide-runtime-".length())));assertTrue(snapshot.get().isFile());
                int count=requests.incrementAndGet();
                if(count==1){
                    try{IdeRunLogs.start(context,"com.termux.test");append("11-29 12:00:01.000 123 456 W Other: UNRELATED-NEW-SESSION");}catch(Exception error){throw new AssertionError(error);}
                    setBusy(activity.get(),true);new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(()->setBusy(activity.get(),false),1000);
                    return new android.app.Instrumentation.ActivityResult(android.app.Activity.RESULT_OK,new Intent().setData(first));
                }
                if(count==2)return new android.app.Instrumentation.ActivityResult(android.app.Activity.RESULT_CANCELED,null);
                if(count==3){intent.setComponent(new ComponentName("com.termux.test","com.termux.app.IdeRunLogPickerProbeActivity")).putExtra("pickerId",pickerId);return null;}
                return new android.app.Instrumentation.ActivityResult(android.app.Activity.RESULT_OK,new Intent().setData(count==4?Uri.parse("content://com.termux.test.ide-exports/invalid-path"):Uri.fromFile(notes)));
            }
        };
        instrumentation.addMonitor(monitor);
        try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
            await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());await(scenario,a->clickLabel(a.findViewById(android.R.id.content),"Notes.txt"));await(scenario,IdeRunLogExportUiTest::ready);scenario.onActivity(activity::set);
            scenario.onActivity(a->{editor(a).getText().replace(0,editor(a).length(),"draft 😀\n");editor(a).restoreSelection(1,4);});
            IdeRunLogs.start(context,"com.termux.test");append("11-29 12:00:00.000 123 456 I Tag: KEEP-info-excluded");append("11-29 12:00:00.001 123 456 W Tag: KEEP-warning 😀");append("11-29 12:00:00.002 123 456 E Tag: other-excluded");
            firstSession.set(IdeRunLogs.snapshot("KEEP",3).sessionId);expected.set(IdeRunLogs.snapshot("KEEP",3).text);
            menu(scenario,context,R.string.ide_run_logs);onView(withId(R.id.ide_log_filter_toggle)).perform(click());await(scenario,a->find(R.id.ide_run_logs_filter)!=null);
            scenario.onActivity(a->{((EditText)find(R.id.ide_run_logs_filter)).setText("KEEP");((Spinner)find(R.id.ide_run_logs_priority)).setSelection(4);});
            press(scenario,context,R.string.ide_run_logs_export);String output=readExport(context,first,"KEEP-warning 😀\n");
            assertTrue(output,output.contains("session: "+firstSession.get()+"\n"));assertTrue(output.contains("minimum: W\nfilter: KEEP\n\n"));assertTrue(output.endsWith(expected.get()));assertFalse(output.contains("KEEP-info-excluded"));assertFalse(output.contains("other-excluded"));assertFalse(output.contains("UNRELATED-NEW-SESSION"));await(scenario,a->!snapshot.get().exists());
            append("11-29 12:00:02.000 123 456 W Tag: KEEP-after-session-switch");
            press(scenario,context,R.string.ide_run_logs_export);await(scenario,a->requests.get()==2&&!snapshot.get().exists());
            rotatedSession.set(IdeRunLogs.snapshot("KEEP",3).sessionId);
            press(scenario,context,R.string.ide_run_logs_export);await(scenario,a->requests.get()==3&&snapshot.get().exists());
            IdeActivity beforeRotation=activity.get();assertTrue(instrumentation.getUiAutomation().setRotation((originalRotation+1)%4));SystemClock.sleep(800);
            IdeRunLogs.clear();append("11-29 12:00:03.000 123 456 W Other: KEEP-later-must-not-enter-export");
            context.sendBroadcast(new Intent(IdeRunLogPickerProbeActivity.ACTION).setPackage("com.termux.test").putExtra("pickerId",pickerId).putExtra("destination",rotated));
            String restored=readExport(context,rotated,"KEEP-after-session-switch\n");assertTrue(restored.contains("session: "+rotatedSession.get()+"\n"));assertFalse(restored.contains("KEEP-later-must-not-enter-export"));await(scenario,a->a!=beforeRotation&&!snapshot.get().exists()&&find(R.id.ide_run_logs_filter)!=null);scenario.onActivity(activity::set);
            scenario.onActivity(a->{assertEquals("KEEP",((EditText)find(R.id.ide_run_logs_filter)).getText().toString());assertEquals(4,((Spinner)find(R.id.ide_run_logs_priority)).getSelectedItemPosition());});
            press(scenario,context,R.string.ide_run_logs_export);await(scenario,a->requests.get()==4&&!snapshot.get().exists());
            press(scenario,context,R.string.ide_run_logs_export);await(scenario,a->requests.get()==5&&!snapshot.get().exists());assertEquals("disk\n",read(notes));
            scenario.onActivity(a -> a.getOnBackPressedDispatcher().onBackPressed());
            scenario.onActivity(a->{assertEquals("draft 😀\n",editor(a).getText().toString());assertEquals(1,editor(a).getSelectionStart());assertEquals(4,editor(a).getCursor().getRight());});
            menu(scenario,context,R.string.ide_undo);await(scenario,a->ready(a)&&editor(a).getText().toString().equals("disk\n"));assertEquals("disk\n",read(notes));
            JSONObject metrics=new JSONObject().put("filter_and_original_session_snapshot",true).put("real_content_resolver_cross_uid_output",true).put("busy_result_queued",true).put("real_system_rotation_with_picker_standin",true).put("filters_preserved",true).put("cancel_and_write_failure_remove_snapshot",true).put("file_uri_rejected_without_overwrite",true).put("draft_selection_undo_and_disk_preserved",true).put("component_builds",0).put("original_user_rotation",originalUserRotation).put("original_auto_rotate",originalAutoRotate);
            try(OutputStream stream=new FileOutputStream(new File(context.getCacheDir(),"ide-run-log-export-metrics.json"))){stream.write(metrics.toString(2).getBytes(StandardCharsets.UTF_8));}
        }finally{
            instrumentation.removeMonitor(monitor);instrumentation.getUiAutomation().setRotation(originalUserRotation);if(originalAutoRotate!=0)instrumentation.getUiAutomation().setRotation(android.app.UiAutomation.ROTATION_UNFREEZE);IdeRunLogs.stop();IdeRunLogs.clear();context.sendBroadcast(new Intent(IdeRunLogPickerProbeActivity.ACTION).setPackage("com.termux.test").putExtra("pickerId",pickerId));
            context.getContentResolver().delete(first,null,null);context.getContentResolver().delete(rotated,null,null);if(snapshot.get()!=null)new IdeRunLogExport(context.getCacheDir()).remove(snapshot.get().getPath());restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);
        }
    }
    private static void append(String text){try{java.lang.reflect.Method method=IdeRunLogs.class.getDeclaredMethod("append",String.class);method.setAccessible(true);method.invoke(null,text);}catch(Exception error){throw new AssertionError(error);}}
    private static void setBusy(IdeActivity activity,boolean value){try{java.lang.reflect.Field field=IdeActivity.class.getDeclaredField("busy");field.setAccessible(true);field.setBoolean(activity,value);}catch(Exception error){throw new AssertionError(error);}}
    private static String readExport(Context context,Uri uri,String end)throws Exception{long deadline=SystemClock.uptimeMillis()+20000;while(SystemClock.uptimeMillis()<deadline){try(InputStream input=context.getContentResolver().openInputStream(uri);ByteArrayOutputStream output=new ByteArrayOutputStream()){byte[] buffer=new byte[4096];int n;while((n=input.read(buffer))!=-1)output.write(buffer,0,n);String text=new String(output.toByteArray(),StandardCharsets.UTF_8);if(text.endsWith(end))return text;}catch(IOException ignored){}SystemClock.sleep(100);}throw new AssertionError("Runtime export missing");}
    private static View find(int id){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){View view=root.findViewById(id);if(view!=null&&view.isShown())return view;}return null;}
    private static void press(ActivityScenario<IdeActivity> scenario,Context context,int title){await(scenario,a->{for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())if(root.findViewById(R.id.ide_run_logs_text)!=null)return clickLabel(root,context.getString(title));return false;});}
    private static void restore(SharedPreferences preferences,Map<String,?> previous){SharedPreferences.Editor edit=preferences.edit().clear();for(Map.Entry<String,?> item:previous.entrySet()){Object value=item.getValue();if(value instanceof Boolean)edit.putBoolean(item.getKey(),(Boolean)value);else if(value instanceof Integer)edit.putInt(item.getKey(),(Integer)value);else if(value instanceof String)edit.putString(item.getKey(),(String)value);else if(value instanceof Long)edit.putLong(item.getKey(),(Long)value);else if(value instanceof Float)edit.putFloat(item.getKey(),(Float)value);else if(value instanceof Set)edit.putStringSet(item.getKey(),(Set<String>)value);}assertTrue(edit.commit());}
    private static String read(File file)throws IOException{return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);}
    private interface Condition{boolean matches(IdeActivity a);}
    private static void await(ActivityScenario<IdeActivity> scenario,Condition condition){long end=SystemClock.uptimeMillis()+30000;while(SystemClock.uptimeMillis()<end){AtomicBoolean done=new AtomicBoolean();scenario.onActivity(a->done.set(condition.matches(a)));if(done.get())return;SystemClock.sleep(100);}fail("Runtime log export UI did not settle");}
    private static IdeCodeEditor editor(IdeActivity a){return editor(a.findViewById(android.R.id.content));}
    private static IdeCodeEditor editor(View v){if(v instanceof IdeCodeEditor)return(IdeCodeEditor)v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){IdeCodeEditor e=editor(((ViewGroup)v).getChildAt(i));if(e!=null)return e;}return null;}
    private static boolean ready(IdeActivity a){return editor(a)!=null&&editor(a).isEditable();}
    private static String previewText(){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){TextView view=root.findViewById(R.id.ide_import_action_after);if(view!=null&&view.isShown())return view.getText().toString();}return "";}
    private static boolean clickLabel(View v,String text){if(v.isShown()&&v instanceof TextView&&(text.contentEquals(((TextView)v).getText())||v.getContentDescription()!=null&&text.contentEquals(v.getContentDescription()))){View target=v;while(!target.isClickable()&&target.getParent() instanceof View)target=(View)target.getParent();return target.performClick();}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(clickLabel(((ViewGroup)v).getChildAt(i),text))return true;return false;}
    private static boolean clickDialog(String text){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())if(clickItem(root,text))return true;return false;}
    private static boolean clickItem(View v,String text){if(v instanceof ListView){ListView list=(ListView)v;for(int i=0;i<list.getCount();i++)if(String.valueOf(list.getItemAtPosition(i)).contains(text)){list.performItemClick(list.getChildAt(i-list.getFirstVisiblePosition()),i,list.getItemIdAtPosition(i));return true;}}if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(clickItem(((ViewGroup)v).getChildAt(i),text))return true;return false;}
    private static void menu(ActivityScenario<IdeActivity> scenario,Context context,int title){closeSoftKeyboard();
        AtomicBoolean shortcut = new AtomicBoolean();
        await(scenario, activity -> {
            View root = activity.findViewById(android.R.id.content);
            shortcut.set(title == R.string.ide_run_logs && clickLabel(root, context.getString(title)));
            return shortcut.get() || clickLabel(root, activity.getString(title == R.string.ide_run_logs ? R.string.ide_more : R.string.ide_editor_actions));
        });
        if (shortcut.get()) return;
        onData(new TypeSafeMatcher<Object>(){public boolean matchesSafely(Object value){return value instanceof MenuItem&&context.getString(title).contentEquals(((MenuItem)value).getTitle());}public void describeTo(Description d){d.appendText(context.getString(title));}}).inRoot(isPlatformPopup()).perform(new androidx.test.espresso.ViewAction(){public org.hamcrest.Matcher<View> getConstraints(){return isAssignableFrom(View.class);}public String getDescription(){return "center menu item";}public void perform(androidx.test.espresso.UiController controller,View view){android.view.ViewParent p=view.getParent();while(p instanceof View&&!(p instanceof ListView))p=p.getParent();assertTrue(p instanceof ListView);ListView list=(ListView)p;list.setSelectionFromTop(list.getPositionForView(view),Math.max(0,(list.getHeight()-view.getHeight())/2));controller.loopMainThreadForAtLeast(250);}},click());}
}
