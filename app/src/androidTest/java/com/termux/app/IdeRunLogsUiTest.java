package com.termux.app;

import android.content.*;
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
public class IdeRunLogsUiTest {
    @Test @SdkSuppress(minSdkVersion=31)
    public void receivesTwoProcessesFromTheSelectedUidOnly() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String nonce = UUID.randomUUID().toString();
        String mainMarker = "runtime-warning " + nonce + "-main";
        String workerMarker = "runtime-warning " + nonce + "-worker";
        String excludedMarker = "outside-selected-uid " + nonce;
        try {
            IdeRunLogs.start(context, "com.termux.test");
            context.startActivity(new Intent().setComponent(new ComponentName("com.termux.test", IdeRunLogProbeActivity.class.getName()))
                .putExtra("nonce", nonce + "-main").putExtra("worker", nonce + "-worker")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            IdeRunLogs.request(context, "com.termux.test");
            long deadline = SystemClock.uptimeMillis() + 20000;
            while (SystemClock.uptimeMillis() < deadline) {
                android.util.Log.w("IdeRunLogProbe", excludedMarker);
                IdeRunLogs.Snapshot current = IdeRunLogs.snapshot(nonce, 0);
                if (current.text.contains(mainMarker) && current.text.contains(workerMarker)) {
                    assertEquals(1, current.connections);
                    assertFalse(current.text.contains(excludedMarker));
                    assertNotEquals(logPid(current.text, mainMarker), logPid(current.text, workerMarker));
                    return;
                }
                SystemClock.sleep(100);
            }
            IdeRunLogs.Snapshot current = IdeRunLogs.snapshot(nonce, 0);
            fail("Expected both target processes, readers=" + current.connections
                + ", main=" + current.text.contains(mainMarker) + ", worker=" + current.text.contains(workerMarker));
        } finally {
            IdeRunLogs.stop();
            launchProbe(context, nonce, true);
        }
    }

    private static int logPid(String logs, String marker) {
        return Arrays.stream(logs.split("\\n"))
            .filter(line -> line.contains(marker)).findFirst()
            .map(line -> Integer.parseInt(line.split("\\s+", 5)[2])).orElseThrow(AssertionError::new);
    }

    @Test(timeout=180000) public void actualCrossUidLogsFiltersStopReconnectionAndRecreation()throws Exception {
        android.app.Instrumentation instrumentation=InstrumentationRegistry.getInstrumentation();Context context=instrumentation.getTargetContext();
        boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        SharedPreferences prefs=context.getSharedPreferences("termux_ide",0),recent=context.getSharedPreferences("termux_ide_recent_projects",0);Map<String,?> previous=new HashMap<>(prefs.getAll()),previousRecent=new HashMap<>(recent.getAll());
        String nonce=UUID.randomUUID().toString();IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-run-logs-"+nonce),notes=new File(project,"Notes.txt");assertTrue(project.mkdir());workspace.write(notes,"disk\n");
        try {
            assertNotEquals(android.os.Process.myUid(),context.getPackageManager().getApplicationInfo("com.termux.test",0).uid);
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project)));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());await(scenario,a->clickLabel(a.findViewById(android.R.id.content),"Notes.txt"));await(scenario,IdeRunLogsUiTest::ready);
                scenario.onActivity(a->{editor(a).getText().replace(0,editor(a).length(),"draft 😀\n");editor(a).restoreSelection(1,4);});
                menu(scenario,context,R.string.ide_run_logs);await(scenario,a->find(R.id.ide_run_logs_text)!=null);
                onView(withId(R.id.ide_log_filter_toggle)).perform(click());
                await(scenario, a -> find(R.id.ide_run_logs_filter) != null);
                // Session target is an installed debug package, not a forged project model.
                IdeRunLogs.start(context,"com.termux.test");
                // The host's own UID cannot impersonate the chosen application's Binder caller.
                rejectSpoof(context);
                launchProbe(context,nonce,false);IdeRunLogs.request(context,"com.termux.test");
                await(scenario,a->IdeRunLogs.snapshot(nonce,0).text.contains("runtime-info "+nonce+" 😀")&&IdeRunLogs.snapshot(nonce,0).connections==1);
                context.startActivity(new Intent(context,IdeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
                await(scenario,a->find(R.id.ide_run_logs_text)!=null&&((TextView)find(R.id.ide_run_logs_text)).getText().toString().contains(nonce));
                scenario.onActivity(a->{((EditText)find(R.id.ide_run_logs_filter)).setText(nonce);((Spinner)find(R.id.ide_run_logs_priority)).setSelection(4);});
                await(scenario,a->{String text=((TextView)find(R.id.ide_run_logs_text)).getText().toString();return text.contains("runtime-warning")&&!text.contains("runtime-info");});
                scenario.recreate();await(scenario,a->find(R.id.ide_run_logs_text)!=null&&IdeRunLogs.snapshot(nonce,0).connections==1);
                screenshot(context);press(scenario,context,R.string.ide_run_logs_stop);await(scenario,a->!IdeRunLogs.snapshot("",0).active&&IdeRunLogs.snapshot("",0).connections==0);
                // Same target process can reconnect after Stop; no force-stop/reinstall.
                IdeRunLogs.start(context,"com.termux.test");IdeRunLogs.request(context,"com.termux.test");await(scenario,a->IdeRunLogs.snapshot(nonce,0).connections==1&&IdeRunLogs.snapshot(nonce,0).text.contains("runtime-warning"));
                press(scenario,context,R.string.ide_run_logs_stop);onView(withId(R.id.ide_log_clear)).perform(click());assertEquals("",IdeRunLogs.snapshot("",0).text);
                scenario.onActivity(a -> a.getOnBackPressedDispatcher().onBackPressed());
                scenario.onActivity(a->{assertEquals("draft 😀\n",editor(a).getText().toString());assertEquals(1,editor(a).getSelectionStart());assertEquals(4,editor(a).getCursor().getRight());});
                assertEquals("disk\n",read(notes));
            }
            JSONObject metrics=new JSONObject().put("real_separate_uid_client",true).put("real_logcat_unicode_priority_filter",true).put("spoofed_uid_rejected",true).put("stop_closes_readers",true).put("same_process_reconnect",true).put("ui_recreation_preserves_session_and_draft",true).put("source_disk_unchanged",true);
            try(OutputStream output=new FileOutputStream(new File(context.getCacheDir(),"ide-run-logs-metrics.json"))){output.write(metrics.toString(2).getBytes(StandardCharsets.UTF_8));}
        }finally{IdeRunLogs.stop();launchProbe(context,nonce,true);restore(prefs,previous);restore(recent,previousRecent);IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);}
    }
    private static void rejectSpoof(Context context)throws Exception {
        java.util.concurrent.CountDownLatch ready=new java.util.concurrent.CountDownLatch(1);AtomicReference<android.os.IBinder> binder=new AtomicReference<>();
        ServiceConnection connection=new ServiceConnection(){public void onServiceConnected(ComponentName name,android.os.IBinder value){binder.set(value);ready.countDown();}public void onServiceDisconnected(ComponentName name){}};
        assertTrue(context.bindService(new Intent().setComponent(new ComponentName("com.termux","com.termux.ui.ide.IdeLogReceiverService")),connection,Context.BIND_AUTO_CREATE));
        try{assertTrue(ready.await(10,java.util.concurrent.TimeUnit.SECONDS));android.os.Parcel request=android.os.Parcel.obtain(),reply=android.os.Parcel.obtain();try{request.writeInterfaceToken(IdeRunLogs.TOKEN);request.writeString("com.termux.test");request.writeInt(android.os.Process.myPid());request.writeStrongBinder(new android.os.Binder());try{binder.get().transact(android.os.IBinder.FIRST_CALL_TRANSACTION,request,reply,0);reply.readException();fail("Forged target UID accepted");}catch(SecurityException expected){}}finally{request.recycle();reply.recycle();}}finally{context.unbindService(connection);}
    }
    private static void launchProbe(Context context,String nonce,boolean finish){context.startActivity(new Intent().setComponent(new ComponentName("com.termux.test","com.termux.app.IdeRunLogProbeActivity")).putExtra("nonce",nonce).putExtra("finish",finish).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP));}
    private static View find(int id){for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews()){View v=root.findViewById(id);if(v!=null&&v.isShown())return v;}return null;}
    private static void press(ActivityScenario<IdeActivity> scenario,Context context,int label){await(scenario,a->{for(View root:android.view.inspector.WindowInspector.getGlobalWindowViews())if(root.findViewById(R.id.ide_run_logs_text)!=null)return clickLabel(root,context.getString(label));return false;});}
    private static void screenshot(Context context)throws IOException{SystemClock.sleep(200);android.graphics.Bitmap bitmap=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();assertNotNull(bitmap);try(OutputStream output=new FileOutputStream(new File(context.getCacheDir(),"ide-run-logs.png"))){assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,output));}finally{bitmap.recycle();}}
    private static void restore(SharedPreferences preferences,Map<String,?> previous){SharedPreferences.Editor edit=preferences.edit().clear();for(Map.Entry<String,?> item:previous.entrySet()){Object value=item.getValue();if(value instanceof Boolean)edit.putBoolean(item.getKey(),(Boolean)value);else if(value instanceof Integer)edit.putInt(item.getKey(),(Integer)value);else if(value instanceof String)edit.putString(item.getKey(),(String)value);else if(value instanceof Long)edit.putLong(item.getKey(),(Long)value);else if(value instanceof Float)edit.putFloat(item.getKey(),(Float)value);else if(value instanceof Set)edit.putStringSet(item.getKey(),(Set<String>)value);}assertTrue(edit.commit());}
    private static String read(File file)throws IOException{return new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);}
    private interface Condition{boolean matches(IdeActivity a);}
    private static void await(ActivityScenario<IdeActivity> scenario,Condition condition){long end=SystemClock.uptimeMillis()+30000;while(SystemClock.uptimeMillis()<end){AtomicBoolean done=new AtomicBoolean();scenario.onActivity(a->done.set(condition.matches(a)));if(done.get())return;SystemClock.sleep(100);}fail("Runtime logs UI did not settle");}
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
            return shortcut.get() || clickLabel(root, activity.getString(R.string.ide_more));
        });
        if (shortcut.get()) return;
        onData(new TypeSafeMatcher<Object>(){public boolean matchesSafely(Object value){return value instanceof MenuItem&&context.getString(title).contentEquals(((MenuItem)value).getTitle());}public void describeTo(Description d){d.appendText(context.getString(title));}}).inRoot(isPlatformPopup()).perform(new androidx.test.espresso.ViewAction(){public org.hamcrest.Matcher<View> getConstraints(){return isAssignableFrom(View.class);}public String getDescription(){return "center menu item";}public void perform(androidx.test.espresso.UiController controller,View view){android.view.ViewParent p=view.getParent();while(p instanceof View&&!(p instanceof ListView))p=p.getParent();assertTrue(p instanceof ListView);ListView list=(ListView)p;list.setSelectionFromTop(list.getPositionForView(view),Math.max(0,(list.getHeight()-view.getHeight())/2));controller.loopMainThreadForAtLeast(250);}},click());}
}
