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
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.*;
import java.lang.reflect.*;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.junit.Assert.*;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.matcher.ViewMatchers.withText;
import static androidx.test.espresso.action.ViewActions.click;

@RunWith(AndroidJUnit4.class)
public class IdeAgentComposerUiTest {
    @org.junit.Rule public final IdeAgentUiStateRule uiState=new IdeAgentUiStateRule();
    @Test(timeout=90000) public void composerSelectsModelsAndToolsAndRestoresPreferences()throws Exception {
        Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
        File config=new File(app.getNoBackupFilesDir(),"ide-agent-settings.json");byte[] saved=config.exists()?Files.readAllBytes(config.toPath()):null;
        SharedPreferences prefs=app.getSharedPreferences("termux_ide",0);Map<String,?> before=new HashMap<>(prefs.getAll());boolean enabled=IdePreference.isEnabled(app);
        IdeWorkspace workspace=new IdeWorkspace(new File(app.getFilesDir(),"home/projects"));File project=workspace.project("AgentComposer-"+UUID.randomUUID());assertTrue(project.mkdirs());workspace.markCreated(project);
        IdeAgentStore store=new IdeAgentStore(new File(app.getNoBackupFilesDir(),"ide-agent"),project);
        try {
            // Local fixture only; never send a model request or replace the user's credentials permanently.
            new IdeAgentSettings("http://127.0.0.1:1/v1","fixture-a","fixture-key",1024).withChoices(Arrays.asList("fixture-a","fixture-b"),IdeAgentSettings.TOOL_NAMES).save(app);
            IdePreference.setEnabled(app,true);prefs.edit().putString("workspace_shortcuts","FILES,AGENT").apply();
            try(ActivityScenario<IdeWorkspaceActivity> scenario=ActivityScenario.launch(new Intent(app,IdeWorkspaceActivity.class).putExtra("ide.workspace.project",project.getName()))){
                AtomicBoolean opened=new AtomicBoolean();long deadline=SystemClock.uptimeMillis()+10000;
                while(!opened.get()&&SystemClock.uptimeMillis()<deadline){scenario.onActivity(a->{View v=description(a.getWindow().getDecorView(),"Agent");if(v!=null){v.performClick();opened.set(true);}});SystemClock.sleep(100);}assertTrue(opened.get());
                scenario.onActivity(a->{
                    View composer=a.findViewById(R.id.ide_agent_composer);assertNotNull(composer);assertTrue(composer.getHeight()>0);
                    EditText prompt=a.findViewById(R.id.ide_agent_prompt);int[] input=new int[2],tools=new int[2];prompt.getLocationOnScreen(input);a.findViewById(R.id.ide_agent_tools).getLocationOnScreen(tools);assertTrue(input[1]+prompt.getHeight()<=tools[1]);
                    a.findViewById(R.id.ide_agent_model).performClick();
                });
                SystemClock.sleep(400);onView(withText("fixture-b")).perform(click());assertEquals("fixture-b",IdeAgentSettings.load(app).model);
                scenario.onActivity(a->a.findViewById(R.id.ide_agent_model).performClick());
                SystemClock.sleep(400);onView(withText(app.getString(R.string.ide_agent_manage_models))).perform(click());
                scenario.onActivity(a->{try{
                    Field f=com.termux.ui.activity.IdeActivity.class.getDeclaredField("settingsDialog");f.setAccessible(true);AlertDialog dialog=(AlertDialog)f.get(a);
                    ((EditText)dialog.findViewById(R.id.ide_agent_models_input)).setText("fixture-a\nfixture-b\nfixture-c");dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                }catch(Exception e){throw new RuntimeException(e);}});
                assertTrue(IdeAgentSettings.load(app).models.contains("fixture-c"));
                scenario.onActivity(a->a.findViewById(R.id.ide_agent_tools).performClick());
                SystemClock.sleep(400);
                for(int i=0;i<IdeAgentSettings.TOOL_NAMES.size();i++)androidx.test.espresso.Espresso.onData(org.hamcrest.Matchers.anything()).atPosition(i).perform(click());
                scenario.onActivity(a->auxiliary(a.findViewById(R.id.ide_agent_panel)).getButton(AlertDialog.BUTTON_POSITIVE).performClick());
                assertTrue(IdeAgentSettings.load(app).tools.toString(),IdeAgentSettings.load(app).tools.isEmpty());scenario.recreate();
                scenario.onActivity(a->{assertTrue(((TextView)a.findViewById(R.id.ide_agent_model)).getText().toString().contains("fixture-b"));
                    a.findViewById(R.id.ide_agent_tools).performClick();AlertDialog dialog=auxiliary(a.findViewById(R.id.ide_agent_panel));
                    assertEquals(0,dialog.getListView().getCheckedItemCount());dialog.dismiss();
                    View composer=a.findViewById(R.id.ide_agent_composer);View button=a.findViewById(R.id.ide_agent_send);
                    int[] c=new int[2],b=new int[2];composer.getLocationOnScreen(c);button.getLocationOnScreen(b);
                    assertTrue(b[0]>=c[0]);assertTrue(b[0]+button.getWidth()<=c[0]+composer.getWidth());
                    assertTrue(b[1]+button.getHeight()<=c[1]+composer.getHeight());
                });
                // Legacy settings remain compatible when the optional arrays are absent.
                JSONObject json=new JSONObject(new String(Files.readAllBytes(config.toPath()),"UTF-8"));json.remove("models");json.remove("tools");Files.write(config.toPath(),json.toString().getBytes("UTF-8"));
                assertEquals(Collections.singletonList("fixture-b"),IdeAgentSettings.load(app).models);assertEquals(IdeAgentSettings.TOOL_NAMES,IdeAgentSettings.load(app).tools);
            }
        }finally{
            if(saved!=null)Files.write(config.toPath(),saved);else Files.deleteIfExists(config.toPath());
            IdePreference.setEnabled(app,enabled);SharedPreferences.Editor edit=prefs.edit().clear();
            for(Map.Entry<String,?> e:before.entrySet()){Object v=e.getValue();String k=e.getKey();if(v instanceof String)edit.putString(k,(String)v);else if(v instanceof Boolean)edit.putBoolean(k,(Boolean)v);else if(v instanceof Integer)edit.putInt(k,(Integer)v);else if(v instanceof Long)edit.putLong(k,(Long)v);else if(v instanceof Float)edit.putFloat(k,(Float)v);else if(v instanceof Set)edit.putStringSet(k,(Set<String>)v);}edit.commit();
            workspace.deleteTree(project);IdeAgentMemoryDeviceTest.remove(store.projectDirectory.toPath());
        }
    }
    private static AlertDialog auxiliary(View panel){try{Field f=panel.getClass().getDeclaredField("auxiliary");f.setAccessible(true);return (AlertDialog)f.get(panel);}catch(Exception e){throw new RuntimeException(e);}}
    private static View description(View view,String value){if(view.getContentDescription()!=null&&value.contentEquals(view.getContentDescription()))return view;if(view instanceof ViewGroup){ViewGroup g=(ViewGroup)view;for(int i=0;i<g.getChildCount();i++){View found=description(g.getChildAt(i),value);if(found!=null)return found;}}return null;}
}
