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
                onView(androidx.test.espresso.matcher.ViewMatchers.withId(R.id.ide_agent_picker_model)).inRoot(androidx.test.espresso.matcher.RootMatchers.isPlatformPopup()).perform(click());
                SystemClock.sleep(400);onView(withText("fixture-b")).perform(click());assertEquals("fixture-b",IdeAgentSettings.load(app).model);
                scenario.onActivity(a->a.findViewById(R.id.ide_agent_model).performClick());
                selectReasoning(5);assertEquals("high",IdeAgentSettings.load(app).reasoningLevel);
                android.graphics.Bitmap shot=InstrumentationRegistry.getInstrumentation().getUiAutomation().takeScreenshot();
                try(java.io.OutputStream output=new java.io.FileOutputStream(new File(app.getExternalFilesDir(null),"ide-agent-picker.png"))){shot.compress(android.graphics.Bitmap.CompressFormat.PNG,100,output);}finally{shot.recycle();}
                onView(androidx.test.espresso.matcher.ViewMatchers.withId(R.id.ide_agent_reasoning_reset)).inRoot(androidx.test.espresso.matcher.RootMatchers.isPlatformPopup()).perform(click());
                assertEquals("default",IdeAgentSettings.load(app).reasoningLevel);assertEquals("manual",IdeAgentSettings.load(app).mode);selectReasoning(5);assertEquals("high",IdeAgentSettings.load(app).reasoningLevel);
                onView(androidx.test.espresso.matcher.ViewMatchers.withId(R.id.ide_agent_picker_model)).inRoot(androidx.test.espresso.matcher.RootMatchers.isPlatformPopup()).perform(click());
                SystemClock.sleep(400);onView(withText(app.getString(R.string.ide_agent_manage_models))).perform(click());
                scenario.onActivity(a->{try{
                    Field f=com.termux.ui.activity.IdeActivity.class.getDeclaredField("settingsDialog");f.setAccessible(true);AlertDialog dialog=(AlertDialog)f.get(a);
                    assertEquals(5,((Spinner)dialog.findViewById(R.id.ide_agent_reasoning_input)).getSelectedItemPosition());
                    ((Spinner)dialog.findViewById(R.id.ide_agent_reasoning_format)).setSelection(1);
                    ((EditText)dialog.findViewById(R.id.ide_agent_models_input)).setText("fixture-a\nfixture-b\nfixture-c");dialog.getButton(AlertDialog.BUTTON_POSITIVE).post(()->dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick());
                }catch(Exception e){throw new RuntimeException(e);}});
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                assertTrue(IdeAgentSettings.load(app).models.contains("fixture-c"));
                assertEquals("qwen",IdeAgentSettings.load(app).reasoningFormat);assertEquals("high",IdeAgentSettings.load(app).reasoningLevel);
                scenario.onActivity(a->a.findViewById(R.id.ide_agent_tools).performClick());
                SystemClock.sleep(400);
                for(int i=0;i<IdeAgentSettings.TOOL_NAMES.size();i++)androidx.test.espresso.Espresso.onData(org.hamcrest.Matchers.anything()).inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog()).atPosition(i).perform(click());
                scenario.onActivity(a->{AlertDialog dialog=auxiliary(a.findViewById(R.id.ide_agent_panel));assertEquals(0,dialog.getListView().getCheckedItemCount());dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();});
                InstrumentationRegistry.getInstrumentation().waitForIdleSync();
                assertTrue(IdeAgentSettings.load(app).tools.toString(),IdeAgentSettings.load(app).tools.isEmpty());scenario.recreate();
                scenario.onActivity(a->{assertTrue(a.findViewById(R.id.ide_agent_model).getContentDescription().toString().contains("fixture-b"));
                    assertTrue(((TextView)a.findViewById(R.id.ide_agent_model)).getText().toString().contains(app.getResources().getStringArray(R.array.ide_agent_reasoning_switch_labels)[2]));
                    a.findViewById(R.id.ide_agent_tools).performClick();AlertDialog dialog=auxiliary(a.findViewById(R.id.ide_agent_panel));
                    assertEquals(0,dialog.getListView().getCheckedItemCount());dialog.dismiss();
                    View composer=a.findViewById(R.id.ide_agent_composer);View button=a.findViewById(R.id.ide_agent_send);
                    int[] c=new int[2],b=new int[2];composer.getLocationOnScreen(c);button.getLocationOnScreen(b);
                    assertTrue(b[0]>=c[0]);assertTrue(b[0]+button.getWidth()<=c[0]+composer.getWidth());
                    assertTrue(b[1]+button.getHeight()<=c[1]+composer.getHeight());
                });
                scenario.onActivity(a->a.findViewById(R.id.ide_agent_model).performClick());
                onView(androidx.test.espresso.matcher.ViewMatchers.withId(R.id.ide_agent_reasoning_slider)).inRoot(androidx.test.espresso.matcher.RootMatchers.isPlatformPopup()).check((view,error)->{
                    if(error!=null)throw error;com.google.android.material.slider.Slider slider=(com.google.android.material.slider.Slider)view;
                    assertEquals(2,slider.getValueTo(),0);assertEquals(2,slider.getValue(),0);
                    int[] at=new int[2];view.getLocationOnScreen(at);assertTrue(at[0]>=0);assertTrue(at[0]+view.getWidth()<=view.getRootView().getResources().getDisplayMetrics().widthPixels);
                });
                androidx.test.espresso.Espresso.pressBack();
                scenario.onActivity(a->a.findViewById(R.id.ide_agent_mode).performClick());
                onView(withText(app.getResources().getStringArray(R.array.ide_agent_mode_labels)[3])).inRoot(androidx.test.espresso.matcher.RootMatchers.isDialog()).perform(click());
                assertEquals("plan",IdeAgentSettings.load(app).mode);scenario.recreate();
                scenario.onActivity(a->assertTrue(((TextView)a.findViewById(R.id.ide_agent_mode)).getText().toString().contains(app.getResources().getStringArray(R.array.ide_agent_mode_short)[3])));
                // Legacy settings remain compatible when the optional arrays are absent.
                JSONObject json=new JSONObject(new String(Files.readAllBytes(config.toPath()),"UTF-8"));json.remove("models");json.remove("tools");json.remove("reasoningLevel");json.remove("reasoningFormat");json.remove("mode");Files.write(config.toPath(),json.toString().getBytes("UTF-8"));
                assertEquals(Collections.singletonList("fixture-b"),IdeAgentSettings.load(app).models);assertEquals(IdeAgentSettings.TOOL_NAMES,IdeAgentSettings.load(app).tools);assertEquals("default",IdeAgentSettings.load(app).reasoningLevel);assertEquals("manual",IdeAgentSettings.load(app).mode);
            }
        }finally{
            if(saved!=null)Files.write(config.toPath(),saved);else Files.deleteIfExists(config.toPath());
            IdePreference.setEnabled(app,enabled);SharedPreferences.Editor edit=prefs.edit().clear();
            for(Map.Entry<String,?> e:before.entrySet()){Object v=e.getValue();String k=e.getKey();if(v instanceof String)edit.putString(k,(String)v);else if(v instanceof Boolean)edit.putBoolean(k,(Boolean)v);else if(v instanceof Integer)edit.putInt(k,(Integer)v);else if(v instanceof Long)edit.putLong(k,(Long)v);else if(v instanceof Float)edit.putFloat(k,(Float)v);else if(v instanceof Set)edit.putStringSet(k,(Set<String>)v);}edit.commit();
            workspace.deleteTree(project);IdeAgentMemoryDeviceTest.remove(store.projectDirectory.toPath());
        }
    }
    private static void selectReasoning(int position){
        onView(androidx.test.espresso.matcher.ViewMatchers.withId(R.id.ide_agent_reasoning_slider)).inRoot(androidx.test.espresso.matcher.RootMatchers.isPlatformPopup())
            .perform(new androidx.test.espresso.action.GeneralClickAction(androidx.test.espresso.action.Tap.SINGLE,view->{
                com.google.android.material.slider.Slider slider=(com.google.android.material.slider.Slider)view;int[] at=new int[2];view.getLocationOnScreen(at);
                float ratio=position/slider.getValueTo();if(view.getLayoutDirection()==View.LAYOUT_DIRECTION_RTL)ratio=1-ratio;
                return new float[]{at[0]+slider.getTrackSidePadding()+ratio*slider.getTrackWidth(),at[1]+view.getHeight()/2f};
            },androidx.test.espresso.action.Press.FINGER));
    }
    private static AlertDialog auxiliary(View panel){try{Field f=panel.getClass().getDeclaredField("auxiliary");f.setAccessible(true);return (AlertDialog)f.get(panel);}catch(Exception e){throw new RuntimeException(e);}}
    private static View description(View view,String value){if(view.getContentDescription()!=null&&value.contentEquals(view.getContentDescription()))return view;if(view instanceof ViewGroup){ViewGroup g=(ViewGroup)view;for(int i=0;i<g.getChildCount();i++){View found=description(g.getChildAt(i),value);if(found!=null)return found;}}return null;}
}
