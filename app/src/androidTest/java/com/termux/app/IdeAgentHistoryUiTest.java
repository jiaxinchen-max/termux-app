package com.termux.app;

import android.content.*;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.IdeWorkspaceActivity;
import com.termux.ui.ide.IdeWorkspace;
import com.termux.ui.ide.agent.*;
import com.termux.ui.platform.IdePreference;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeAgentHistoryUiTest {
    @org.junit.Rule public final IdeAgentUiStateRule uiState=new IdeAgentUiStateRule();
    @Test(timeout=90000) public void historyAndMemoryAreUsableWithoutAModelService()throws Exception {
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        SharedPreferences prefs=app.getSharedPreferences("termux_ide",0);Map<String,?> before=new HashMap<>(prefs.getAll());boolean enabled=IdePreference.isEnabled(app);
        IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("AgentHistory-"+UUID.randomUUID());assertTrue(project.mkdirs());
        workspace.markCreated(project);workspace.write(new File(project,"source.txt"),"preserve source");
        IdeAgentStore store=new IdeAgentStore(new File(app.getNoBackupFilesDir(),"ide-agent"),project);
        String alpha=store.current(false).id;store.snapshot(alpha,"HISTORY_ALPHA","idle","Alpha",true,null);
        String beta=store.current(true).id;store.snapshot(beta,"HISTORY_BETA","idle","Beta",true,null);store.memory(false,"existing project fact");
        try {
            IdePreference.setEnabled(app,true);prefs.edit().putString("workspace_shortcuts","FILES,AGENT").apply();
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
                AtomicBoolean opened=new AtomicBoolean();long deadline=SystemClock.uptimeMillis()+10000;
                while(!opened.get()&&SystemClock.uptimeMillis()<deadline){scenario.onActivity(a->{View v=description(a.getWindow().getDecorView(),"Agent");if(v!=null){v.performClick();opened.set(true);}});SystemClock.sleep(100);}assertTrue(opened.get());
                awaitTranscript(scenario,"HISTORY_BETA");
                scenario.onActivity(a->{
                    a.findViewById(R.id.ide_agent_history).performClick();View panel=a.findViewById(R.id.ide_agent_panel);AlertDialog dialog=auxiliary(panel);ListView list=dialog.getListView();
                    int selected=-1;for(int i=0;i<list.getAdapter().getCount();i++)if(list.getAdapter().getItem(i).toString().startsWith("Alpha\n"))selected=i;assertTrue(selected>=0);
                    list.performItemClick(list.getAdapter().getView(selected,null,list),selected,selected);
                });
                awaitTranscript(scenario,"HISTORY_ALPHA");
                scenario.onActivity(a->{View panel=a.findViewById(R.id.ide_agent_panel);AlertDialog dialog;
                    invoke(panel,"memory",new Class[]{boolean.class},false);dialog=auxiliary(panel);EditText memory=dialog.findViewById(R.id.ide_agent_memory_input);assertEquals("existing project fact",memory.getText().toString());
                    memory.setText("edited project fact");dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                });
                assertEquals("edited project fact",store.memory(false));scenario.recreate();
                awaitTranscript(scenario,"HISTORY_ALPHA");
                scenario.onActivity(a->{
                    View panel=a.findViewById(R.id.ide_agent_panel);invoke(panel,"delete",new Class[]{String.class},alpha);auxiliary(panel).getButton(AlertDialog.BUTTON_POSITIVE).performClick();});
                deadline=SystemClock.uptimeMillis()+15000;while(store.list().size()!=1&&SystemClock.uptimeMillis()<deadline)SystemClock.sleep(100);assertEquals(1,store.list().size());assertEquals(beta,store.list().get(0).id);
                assertTrue(new File(project,"source.txt").isFile());assertEquals("edited project fact",store.memory(false));
                AtomicBoolean historyReady=new AtomicBoolean();deadline=SystemClock.uptimeMillis()+5000;
                while(!historyReady.get()&&SystemClock.uptimeMillis()<deadline){scenario.onActivity(a->{
                    View panel=a.findViewById(R.id.ide_agent_panel);try{Field f=panel.getClass().getDeclaredField("deleting");f.setAccessible(true);if((boolean)f.get(panel))return;}catch(Exception e){throw new RuntimeException(e);}
                    a.findViewById(R.id.ide_agent_history).performClick();AlertDialog dialog=auxiliary(panel);assertNotNull(dialog.getListView());assertEquals(1,dialog.getListView().getAdapter().getCount());historyReady.set(true);
                });SystemClock.sleep(100);}assertTrue(historyReady.get());
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();SystemClock.sleep(400);
                android.graphics.Bitmap shot=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
                try(OutputStream out=new FileOutputStream(new File(app.getExternalFilesDir(null),"ide-agent-history.png"))){shot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out);}finally{shot.recycle();}
            }
        }finally{
            IdePreference.setEnabled(app,enabled);SharedPreferences.Editor edit=prefs.edit().clear();
            for(Map.Entry<String,?> e:before.entrySet()){Object v=e.getValue();String k=e.getKey();if(v instanceof String)edit.putString(k,(String)v);else if(v instanceof Boolean)edit.putBoolean(k,(Boolean)v);else if(v instanceof Integer)edit.putInt(k,(Integer)v);else if(v instanceof Long)edit.putLong(k,(Long)v);else if(v instanceof Float)edit.putFloat(k,(Float)v);else if(v instanceof Set)edit.putStringSet(k,(Set<String>)v);}edit.commit();
            workspace.deleteTree(project);IdeAgentMemoryDeviceTest.remove(store.projectDirectory.toPath());
        }
    }
    private static boolean containsMessage(View view,String expected){if(view instanceof TextView&&((TextView)view).getText().toString().contains(expected))return true;if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)if(containsMessage(group.getChildAt(i),expected))return true;}return false;}
    private static void awaitTranscript(ActivityScenario<IdeWorkspaceActivity> scenario,String expected){AtomicBoolean ready=new AtomicBoolean();long end=SystemClock.uptimeMillis()+5000;while(!ready.get()&&SystemClock.uptimeMillis()<end){scenario.onActivity(a->{ready.set(containsMessage(a.findViewById(R.id.ide_agent_transcript),expected));});if(!ready.get())SystemClock.sleep(50);}assertTrue("Missing rendered history "+expected,ready.get());}
    private static AlertDialog auxiliary(View panel){try{Field f=panel.getClass().getDeclaredField("auxiliary");f.setAccessible(true);return (AlertDialog)f.get(panel);}catch(Exception e){throw new RuntimeException(e);}}
    private static void invoke(View target,String name,Class[] types,Object... args){try{Method m=target.getClass().getDeclaredMethod(name,types);m.setAccessible(true);m.invoke(target,args);}catch(Exception e){throw new RuntimeException(e);}}
    private static View description(View view,String value){if(view.getContentDescription()!=null&&value.contentEquals(view.getContentDescription()))return view;if(view instanceof ViewGroup){ViewGroup g=(ViewGroup)view;for(int i=0;i<g.getChildCount();i++){View found=description(g.getChildAt(i),value);if(found!=null)return found;}}return null;}
}
