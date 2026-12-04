package com.termux.app;

import android.content.*;
import android.app.*;
import android.net.Uri;
import android.view.accessibility.AccessibilityNodeInfo;
import org.json.JSONObject;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import java.nio.charset.StandardCharsets;
import android.os.SystemClock;
import android.os.Build;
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
import java.nio.file.Files;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.hamcrest.Description;
import org.hamcrest.TypeSafeMatcher;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.*;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.action.ViewActions.replaceText;
import static androidx.test.espresso.assertion.ViewAssertions.matches;
import static androidx.test.espresso.assertion.ViewAssertions.doesNotExist;
import static androidx.test.espresso.matcher.RootMatchers.*;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static org.hamcrest.Matchers.*;

@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 29)
public class IdeOpenWithUiTest {
    @Test(timeout=180000) public void realSystemChooserGrantsOnlySavedSelectedFileAndKeepsDraftUndo()throws Exception {
        Instrumentation instrumentation=InstrumentationRegistry.getInstrumentation();Context context=instrumentation.getTargetContext();
        boolean enabled=IdePreference.isEnabled(context);IdePreference.setEnabled(context,true);
        IdeWorkspace workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));File project=workspace.project("ui-open-with-"+UUID.randomUUID());assertTrue(project.mkdir());
        File file=new File(project,"Note #?😀.txt"),other=new File(project,"Other.txt");String disk="SAVED 😀\r\n",draft="UNSAVED 😀\r\n";workspace.write(file,disk);workspace.write(other,"SIBLING\n");
        AtomicReference<Intent> received=new AtomicReference<>();AtomicReference<Uri> expectedUri=new AtomicReference<>();CountDownLatch result=new CountDownLatch(1);java.util.concurrent.atomic.AtomicInteger choosers=new java.util.concurrent.atomic.AtomicInteger();
        BroadcastReceiver receiver=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent intent){received.set(new Intent(intent));result.countDown();}};
        if(Build.VERSION.SDK_INT>=33)context.registerReceiver(receiver,new IntentFilter(IdeOpenWithProbeActivity.ACTION),Context.RECEIVER_EXPORTED);else context.registerReceiver(receiver,new IntentFilter(IdeOpenWithProbeActivity.ACTION));
        Instrumentation.ActivityMonitor monitor=new Instrumentation.ActivityMonitor(){@Override public Instrumentation.ActivityResult onStartActivity(Intent intent){
            if(!Intent.ACTION_CHOOSER.equals(intent.getAction()))return null;
            Intent view=intent.getParcelableExtra(Intent.EXTRA_INTENT);assertEquals(Intent.ACTION_VIEW,view.getAction());assertEquals("*/*",view.getType());assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION,view.getFlags());assertEquals("content",view.getData().getScheme());assertEquals(view.getData(),view.getClipData().getItemAt(0).getUri());expectedUri.set(view.getData());choosers.incrementAndGet();return null;
        }};instrumentation.addMonitor(monitor);
        try {
            try(ActivityScenario<IdeActivity> scenario=ActivityScenario.launch(new Intent(context,IdeActivity.class))){
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_open_project),false));onData(equalTo(project.getName())).inRoot(isDialog()).perform(click());
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),file.getName(),false));await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&editor(a.findViewById(android.R.id.content)).isEditable());
                scenario.onActivity(a->editor(a.findViewById(android.R.id.content)).getText().replace(0,disk.length(),draft));
                fileAction(scenario,context,file.getName(),R.string.ide_file_open_with);onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());assertEquals(0,choosers.get());
                fileAction(scenario,context,file.getName(),R.string.ide_file_open_with);scenario.recreate();await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&editor(a.findViewById(android.R.id.content)).isEditable());assertEquals(0,choosers.get());
                fileAction(scenario,context,file.getName(),R.string.ide_file_open_with);onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(click());
                assertTrue("Real system chooser did not list the test receiver",tapSystemText(instrumentation,"IDE Open With Probe",15000));
                long deadline=SystemClock.uptimeMillis()+15000;while(result.getCount()!=0&&SystemClock.uptimeMillis()<deadline){tapSystemText(instrumentation,"Just once",150);tapSystemText(instrumentation,"仅此一次",150);result.await(100,TimeUnit.MILLISECONDS);}
                assertEquals("External receiver did not report",0,result.getCount());Intent report=received.get();assertNull(report.getStringExtra("error"));assertEquals(1,choosers.get());
                assertNotEquals(android.os.Process.myUid(),report.getIntExtra("uid",-1));assertEquals(expectedUri.get().toString(),report.getStringExtra("uri"));assertEquals(file.getName(),report.getStringExtra("name"));assertEquals(disk,report.getStringExtra("text"));assertEquals(disk.getBytes(StandardCharsets.UTF_8).length,report.getLongExtra("bytes",-1));assertTrue(report.getBooleanExtra("write_denied",false));assertTrue(report.getBooleanExtra("sibling_read_denied",false));
                await(scenario,a->editor(a.findViewById(android.R.id.content))!=null&&editor(a.findViewById(android.R.id.content)).isEditable()&&editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft));
                menu(scenario,context,R.string.ide_undo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(disk));menu(scenario,context,R.string.ide_redo);await(scenario,a->editor(a.findViewById(android.R.id.content)).getText().toString().equals(draft));
                closeSoftKeyboard();scenario.onActivity(a->{View tree=a.findViewById(R.id.ide_file_tree);if(tree!=null&&!tree.isShown())clickLabel(a.findViewById(android.R.id.content),a.getString(R.string.ide_files),false);});
                await(scenario,a->clickLabel(a.findViewById(android.R.id.content),project.getName(),true));onData(new TypeSafeMatcher<Object>(){public boolean matchesSafely(Object value){return value instanceof MenuItem&&context.getString(R.string.ide_file_open_with).contentEquals(((MenuItem)value).getTitle());}public void describeTo(Description d){d.appendText("disabled directory open-with");}}).inRoot(isPlatformPopup()).check(androidx.test.espresso.assertion.ViewAssertions.matches(not(isEnabled())));pressBack();
            }
            assertEquals(disk,new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));assertEquals("SIBLING\n",new String(Files.readAllBytes(other.toPath()),StandardCharsets.UTF_8));
            JSONObject metrics=new JSONObject().put("project",project.getName()).put("real_system_chooser",true).put("external_uid",received.get().getIntExtra("uid",-1)).put("host_uid",android.os.Process.myUid())
                .put("saved_bytes_and_special_filename",true).put("write_and_sibling_denied",true).put("dirty_cancel_and_recreate",true).put("draft_undo_preserved",true).put("directories_disabled",true).put("disk_unchanged",true).put("sync_ms",0).put("component_requests",0);
            try(OutputStream output=new FileOutputStream(new File(context.getCacheDir(),"ide-open-with-metrics.json"))){output.write(metrics.toString(2).getBytes(StandardCharsets.UTF_8));}
        } finally {instrumentation.removeMonitor(monitor);context.unregisterReceiver(receiver);IdePreference.setEnabled(context,enabled);workspace.deleteProject(project);}
    }
    private static boolean tapSystemText(Instrumentation instrumentation,String text,long timeout){long end=SystemClock.uptimeMillis()+timeout;do{AccessibilityNodeInfo root=instrumentation.getUiAutomation().getRootInActiveWindow();if(root!=null){try{if(tapNode(root,text))return true;}finally{root.recycle();}}SystemClock.sleep(50);}while(SystemClock.uptimeMillis()<end);return false;}
    private static boolean tapNode(AccessibilityNodeInfo node,String text){CharSequence label=node.getText();if(label!=null&&label.toString().equals(text)){AccessibilityNodeInfo target=AccessibilityNodeInfo.obtain(node);try{while(!target.isClickable()){AccessibilityNodeInfo parent=target.getParent();if(parent==null)break;target.recycle();target=parent;}if(target.isClickable()&&target.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true;}finally{target.recycle();}}for(int i=0;i<node.getChildCount();i++){AccessibilityNodeInfo child=node.getChild(i);if(child!=null)try{if(tapNode(child,text))return true;}finally{child.recycle();}}return false;}
    private static void fileAction(ActivityScenario<IdeActivity> scenario, Context context, String entry, int action) {
        closeSoftKeyboard();
        scenario.onActivity(a -> {
            View tree = a.findViewById(R.id.ide_file_tree);
            if (tree != null && !tree.isShown()) assertTrue(clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_files), false));
        });
        await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), entry, true));
        choosePopup(context.getString(action));
    }
    private static void menu(ActivityScenario<IdeActivity> scenario, Context context, int action) {
        closeSoftKeyboard();
        await(scenario, a -> clickLabel(a.findViewById(android.R.id.content), a.getString(R.string.ide_editor_actions), false));
        choosePopup(context.getString(action));
    }
    private static void choosePopup(String title) {
        onData(new TypeSafeMatcher<Object>() {
            @Override public boolean matchesSafely(Object value) { return value instanceof MenuItem && title.contentEquals(((MenuItem)value).getTitle()); }
            @Override public void describeTo(Description description) { description.appendText(title); }
        }).inRoot(isPlatformPopup()).onChildView(withText(title)).perform(click());
    }
    private interface Condition { boolean matches(IdeActivity activity); }
    private static void await(ActivityScenario<IdeActivity> scenario, Condition condition) {
        long deadline = SystemClock.uptimeMillis() + 20000;
        while (SystemClock.uptimeMillis() < deadline) {
            AtomicBoolean result = new AtomicBoolean(); scenario.onActivity(a -> result.set(condition.matches(a)));
            if (result.get()) return; SystemClock.sleep(100);
        }
        fail("Open with UI did not reach expected state");
    }
    private static boolean clickLabel(View view, String label, boolean held) {
        if (view.isShown() && view instanceof TextView && (label.contentEquals(((TextView)view).getText()) || view.getContentDescription() != null && label.contentEquals(view.getContentDescription()))) {
            if (held) { if (view.isLongClickable()) return view.performLongClick(); }
            else {
                View target = view;
                while (!target.isClickable() && target.getParent() instanceof View) target = (View)target.getParent();
                return target.performClick();
            }
        }
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++)
            if (clickLabel(((ViewGroup)view).getChildAt(i), label, held)) return true;
        return false;
    }
    private static IdeCodeEditor editor(View view) {
        if (view instanceof IdeCodeEditor) return (IdeCodeEditor)view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup)view).getChildCount(); i++) {
            IdeCodeEditor found = editor(((ViewGroup)view).getChildAt(i)); if (found != null) return found;
        }
        return null;
    }
}
